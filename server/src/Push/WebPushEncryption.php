<?php

declare(strict_types=1);

namespace ChessArena\Push;

use OpenSSLAsymmetricKey;

/** Chiffrement d'un message Web Push (RFC 8291, contenu « aes128gcm » de la RFC 8188) avec openssl seul. */
final class WebPushEncryption
{
    public const PUBLIC_KEY_BYTES = 65;
    public const AUTH_BYTES = 16;
    private const RECORD_SIZE = 4096;
    /** En-tête ASN.1 d'une clé publique P-256 non compressée (SubjectPublicKeyInfo). */
    private const SPKI_PREFIX = '3059301306072a8648ce3d020106082a8648ce3d030107034200';

    /**
     * @param string $receiverKey clé publique de l'appareil, 65 octets non compressés
     * @param string $auth secret de l'appareil, 16 octets
     * @param ?OpenSSLAsymmetricKey $senderKey clé éphémère imposée, pour les tests
     * @param ?string $salt sel imposé, pour les tests
     * @return string corps de la requête, ou chaîne vide si la clé de l'appareil est refusée
     */
    public static function encrypt(string $plaintext, string $receiverKey, string $auth, ?OpenSSLAsymmetricKey $senderKey = null, ?string $salt = null): string
    {
        $senderKey ??= openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1']) ?: null;
        $receiver = self::publicKey($receiverKey);
        if ($senderKey === null || $receiver === null || strlen($auth) !== self::AUTH_BYTES) {
            return '';
        }
        $shared = @openssl_pkey_derive($receiver, $senderKey);
        if (!is_string($shared)) {
            return '';
        }
        $senderPublic = self::rawPublicKey($senderKey);
        $salt ??= random_bytes(16);
        $input = hash_hkdf('sha256', str_pad($shared, 32, "\x00", STR_PAD_LEFT), 32, "WebPush: info\x00" . $receiverKey . $senderPublic, $auth);
        $key = hash_hkdf('sha256', $input, 16, "Content-Encoding: aes128gcm\x00", $salt);
        $nonce = hash_hkdf('sha256', $input, 12, "Content-Encoding: nonce\x00", $salt);
        $tag = '';
        // 0x02 : marque du dernier (et unique) enregistrement.
        $encrypted = openssl_encrypt($plaintext . "\x02", 'aes-128-gcm', $key, OPENSSL_RAW_DATA, $nonce, $tag);

        return $encrypted === false ? '' : $salt . pack('N', self::RECORD_SIZE) . chr(strlen($senderPublic)) . $senderPublic . $encrypted . $tag;
    }

    /** Point P-256 non compressé d'une clé (65 octets), ou chaîne vide si ce n'est pas une clé P-256. */
    public static function rawPublicKey(OpenSSLAsymmetricKey $key): string
    {
        $ec = (openssl_pkey_get_details($key) ?: [])['ec'] ?? null;
        if (!is_array($ec) || ($ec['curve_name'] ?? '') !== 'prime256v1') {
            return '';
        }

        return "\x04" . str_pad($ec['x'], 32, "\x00", STR_PAD_LEFT) . str_pad($ec['y'], 32, "\x00", STR_PAD_LEFT);
    }

    /** Clé publique reçue d'un appareil ; `null` si ce n'est pas un point de la courbe P-256. */
    public static function publicKey(string $raw): ?OpenSSLAsymmetricKey
    {
        if (strlen($raw) !== self::PUBLIC_KEY_BYTES || $raw[0] !== "\x04") {
            return null;
        }
        $pem = "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode((string) hex2bin(self::SPKI_PREFIX) . $raw), 64, "\n") . "-----END PUBLIC KEY-----\n";

        return @openssl_pkey_get_public($pem) ?: null;
    }

    /** Octets d'une valeur base64url sans remplissage, ou chaîne vide si elle est mal formée. */
    public static function decode(string $text): string
    {
        return (string) base64_decode(strtr($text, '-_', '+/'), true);
    }
}
