<?php

declare(strict_types=1);

namespace ChessArena\Auth;

use ChessArena\Support\Clock;
use Closure;

/**
 * Jetons « Se connecter avec Apple » côté serveur : échange le code d'autorisation contre un jeton
 * de renouvellement, et le révoque à la suppression du compte (exigé par Apple pour l'App Store).
 * Fermé tant que l'identifiant d'équipe, l'identifiant de clé et la clé privée ne sont pas fournis.
 */
final class AppleTokenClient
{
    private const TOKEN_URL = 'https://appleid.apple.com/auth/token';
    private const REVOKE_URL = 'https://appleid.apple.com/auth/revoke';

    /**
     * @param string $clientId identifiant de bundle de l'application
     * @param string $privateKey clé privée « Sign in with Apple » au format PEM (fichier .p8)
     * @param (Closure(string, array<string, string>): array{0: int, 1: string})|null $http envoi d'un formulaire, pour les tests
     */
    public function __construct(
        private string $clientId,
        private string $teamId,
        private string $keyId,
        private string $privateKey,
        private Clock $clock,
        private ?Closure $http = null,
    ) {
    }

    public static function closed(Clock $clock): self
    {
        return new self('', '', '', '', $clock);
    }

    public function isAvailable(): bool
    {
        return $this->clientId !== '' && $this->teamId !== '' && $this->keyId !== '' && $this->privateKey !== '';
    }

    /** Jeton de renouvellement obtenu contre le code d'autorisation, ou null si Apple refuse. */
    public function exchange(string $authorizationCode): ?string
    {
        if (!$this->isAvailable() || $authorizationCode === '') {
            return null;
        }
        [$status, $body] = $this->post(self::TOKEN_URL, [
            'client_id' => $this->clientId, 'client_secret' => $this->clientSecret(),
            'code' => $authorizationCode, 'grant_type' => 'authorization_code',
        ]);
        $token = $status === 200 ? (json_decode($body, true)['refresh_token'] ?? null) : null;

        return is_string($token) && $token !== '' && strlen($token) <= 2000 ? $token : null;
    }

    /** Révoque le jeton de renouvellement ; vrai si Apple l'a accepté. */
    public function revoke(string $refreshToken): bool
    {
        if (!$this->isAvailable() || $refreshToken === '') {
            return false;
        }
        [$status] = $this->post(self::REVOKE_URL, [
            'client_id' => $this->clientId, 'client_secret' => $this->clientSecret(),
            'token' => $refreshToken, 'token_type_hint' => 'refresh_token',
        ]);

        return $status === 200;
    }

    /** Secret client : JWT signé en ES256 avec la clé de l'équipe, valable cinq minutes. */
    public function clientSecret(): string
    {
        $now = intdiv($this->clock->nowMs(), 1000);
        $signed = self::b64((string) json_encode(['alg' => 'ES256', 'kid' => $this->keyId])) . '.' . self::b64((string) json_encode([
            'iss' => $this->teamId, 'iat' => $now, 'exp' => $now + 300,
            'aud' => 'https://appleid.apple.com', 'sub' => $this->clientId,
        ]));
        $der = '';
        if (!@openssl_sign($signed, $der, $this->privateKey, OPENSSL_ALGO_SHA256)) {
            return '';
        }

        return $signed . '.' . self::b64(self::rawSignature($der));
    }

    /** Signature ECDSA : d'ASN.1 (SEQUENCE de deux INTEGER) vers R‖S sur 64 octets, comme l'attend un JWT. */
    private static function rawSignature(string $der): string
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

    /**
     * @param array<string, string> $fields
     * @return array{0: int, 1: string}
     */
    private function post(string $url, array $fields): array
    {
        if ($this->http !== null) {
            return ($this->http)($url, $fields);
        }
        if (!function_exists('curl_init')) {
            return [0, ''];
        }
        $handle = curl_init($url);
        curl_setopt_array($handle, [
            CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => 8, CURLOPT_USERAGENT => 'ChessArena-server/1',
            CURLOPT_POST => true, CURLOPT_POSTFIELDS => http_build_query($fields),
        ]);
        $body = curl_exec($handle);

        return [(int) curl_getinfo($handle, CURLINFO_RESPONSE_CODE), is_string($body) ? $body : ''];
    }

    private static function b64(string $bytes): string
    {
        return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
    }
}
