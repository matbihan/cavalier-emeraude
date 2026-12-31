<?php

declare(strict_types=1);

namespace ChessArena\Support;

/** Signature de jetons JWT pour Apple et Web Push (ES256) ; RS256 est aussi accepté. */
final class Jwt
{
    /**
     * @param array<string, mixed> $header en-tête sans « alg », ajouté ici
     * @param array<string, mixed> $claims
     * @param string $privateKey clé privée au format PEM
     * @return string jeton signé, ou chaîne vide si la clé est refusée
     */
    public static function sign(string $algorithm, array $header, array $claims, string $privateKey): string
    {
        $signed = self::b64((string) json_encode(['alg' => $algorithm] + $header)) . '.' . self::b64((string) json_encode($claims));
        $signature = '';
        if ($privateKey === '' || !@openssl_sign($signed, $signature, $privateKey, OPENSSL_ALGO_SHA256)) {
            return '';
        }

        return $signed . '.' . self::b64($algorithm === 'ES256' ? self::rawEcdsa($signature) : $signature);
    }

    /** Signature ECDSA : d'ASN.1 (SEQUENCE de deux INTEGER) vers R‖S sur 64 octets, comme l'attend un JWT. */
    private static function rawEcdsa(string $der): string
    {
        $offset = 2 + ((ord($der[1]) & 0x80) !== 0 ? ord($der[1]) & 0x7f : 0);
        $parts = [];
        for ($i = 0; $i < 2; $i++) {
            $length = ord($der[$offset + 1]);
            $parts[] = str_pad(ltrim(substr($der, $offset + 2, $length), "\x00"), 32, "\x00", STR_PAD_LEFT);
            $offset += 2 + $length;
        }

        return $parts[0] . $parts[1];
    }

    public static function b64(string $bytes): string
    {
        return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
    }
}
