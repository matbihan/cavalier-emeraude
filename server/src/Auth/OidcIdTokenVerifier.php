<?php

declare(strict_types=1);

namespace ChessArena\Auth;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use Closure;

/**
 * Vérifie un jeton d'identité OpenID Connect (JWT signé en RS256) de Google ou d'Apple, sans
 * bibliothèque externe : signature contre les clés publiques du fournisseur, émetteur,
 * destinataire, expiration, adresse vérifiée par le fournisseur et nonce de la demande.
 */
final class OidcIdTokenVerifier implements IdTokenVerifier
{
    public const GOOGLE_KEYS_URL = 'https://www.googleapis.com/oauth2/v3/certs';
    public const APPLE_KEYS_URL = 'https://appleid.apple.com/auth/keys';
    private const CLOCK_SKEW_SECONDS = 60;

    /**
     * @param string $provider nom technique (« google », « apple »), repris dans les codes d'erreur
     * @param string $label nom affiché dans les messages
     * @param list<string> $issuers émetteurs acceptés (revendication « iss »)
     * @param list<string> $clientIds destinataires acceptés (revendication « aud ») ; vide : fournisseur fermé
     * @param Closure(bool): array<string, array{n: string, e: string}> $keys clés publiques par identifiant ;
     *        l'argument vrai demande de contourner le cache
     */
    public function __construct(
        private string $provider,
        private string $label,
        private array $issuers,
        private array $clientIds,
        private Closure $keys,
        private Clock $clock,
    ) {
    }

    /**
     * @param list<string> $clientIds identifiants clients OAuth de l'application
     * @param Closure(bool): array<string, array{n: string, e: string}> $keys
     */
    public static function google(array $clientIds, Closure $keys, Clock $clock): self
    {
        return new self('google', 'Google', ['https://accounts.google.com', 'accounts.google.com'], $clientIds, $keys, $clock);
    }

    /**
     * @param list<string> $bundleIds identifiants de bundle de l'application iOS
     * @param Closure(bool): array<string, array{n: string, e: string}> $keys
     */
    public static function apple(array $bundleIds, Closure $keys, Clock $clock): self
    {
        return new self('apple', 'Apple', ['https://appleid.apple.com'], $bundleIds, $keys, $clock);
    }

    public function isAvailable(): bool
    {
        return $this->clientIds !== [];
    }

    public function verify(string $idToken, string $nonce): array
    {
        if (!$this->isAvailable()) {
            throw new ApiError(503, $this->provider . '_unavailable', "La connexion avec {$this->label} n'est pas disponible sur ce serveur.");
        }
        $parts = explode('.', $idToken);
        if (count($parts) !== 3 || strlen($idToken) > 4096) {
            throw $this->refused();
        }
        $header = self::json($parts[0]);
        $claims = self::json($parts[1]);
        $signature = self::decode($parts[2]);
        if ($header === null || $claims === null || $signature === null || ($header['alg'] ?? '') !== 'RS256' || !is_string($header['kid'] ?? null)) {
            throw $this->refused();
        }

        $key = $this->key($header['kid']);
        if ($key === null || openssl_verify($parts[0] . '.' . $parts[1], $signature, $key, OPENSSL_ALGO_SHA256) !== 1) {
            throw $this->refused();
        }

        $now = intdiv($this->clock->nowMs(), 1000);
        $valid = in_array($claims['iss'] ?? null, $this->issuers, true)
            && in_array($claims['aud'] ?? null, $this->clientIds, true)
            && is_int($claims['exp'] ?? null) && $claims['exp'] + self::CLOCK_SKEW_SECONDS >= $now
            && (!isset($claims['iat']) || (is_int($claims['iat']) && $claims['iat'] - self::CLOCK_SKEW_SECONDS <= $now))
            && is_string($claims['sub'] ?? null) && $claims['sub'] !== '' && strlen($claims['sub']) <= 64
            && $nonce !== '' && is_string($claims['nonce'] ?? null) && hash_equals($claims['nonce'], $nonce);
        if (!$valid) {
            throw $this->refused();
        }
        $email = strtolower(trim((string) ($claims['email'] ?? '')));
        $verified = $claims['email_verified'] ?? false;
        if (filter_var($email, FILTER_VALIDATE_EMAIL) === false || strlen($email) > 190 || !($verified === true || $verified === 'true')) {
            throw new ApiError(401, $this->provider . '_email_unverified', "{$this->label} n'a pas transmis d'adresse e-mail vérifiée pour ce compte.");
        }

        return ['subject' => $claims['sub'], 'email' => $email, 'name' => is_string($claims['name'] ?? null) ? $claims['name'] : ''];
    }

    /** Clé publique au format PEM ; les clés du fournisseur tournent, d'où un second essai hors cache. */
    private function key(string $kid): ?string
    {
        foreach ([false, true] as $refresh) {
            $jwk = ($this->keys)($refresh)[$kid] ?? null;
            if (is_array($jwk)) {
                $n = self::decode((string) ($jwk['n'] ?? ''));
                $e = self::decode((string) ($jwk['e'] ?? ''));

                return $n === null || $e === null || $n === '' || $e === '' ? null : self::pem($n, $e);
            }
        }

        return null;
    }

    /**
     * Lecteur des clés publiques d'un fournisseur avec cache sur disque (6 h).
     * Le fichier décide de qui peut se connecter : il doit rester dans un dossier que nul autre compte n'écrit.
     *
     * @param (Closure(string): ?string)|null $fetch lecture d'une adresse, pour les tests
     * @return Closure(bool): array<string, array{n: string, e: string}>
     */
    public static function remoteKeys(string $url, string $cacheFile, Clock $clock, ?Closure $fetch = null): Closure
    {
        $fetch ??= self::fetch(...);

        return static function (bool $refresh) use ($url, $cacheFile, $clock, $fetch): array {
            $now = intdiv($clock->nowMs(), 1000);
            $cached = is_file($cacheFile) ? json_decode((string) file_get_contents($cacheFile), true) : null;
            if (!$refresh && is_array($cached) && ($cached['at'] ?? 0) + 21_600 > $now) {
                return $cached['keys'];
            }
            // Hors cache : au plus un appel au fournisseur par minute, même sous une pluie de jetons inconnus.
            if ($refresh && is_array($cached) && ($cached['at'] ?? 0) + 60 > $now) {
                return $cached['keys'];
            }
            $raw = $fetch($url);
            $keys = [];
            foreach ((json_decode((string) $raw, true)['keys'] ?? []) as $jwk) {
                if (($jwk['kty'] ?? '') === 'RSA' && isset($jwk['kid'], $jwk['n'], $jwk['e'])) {
                    $keys[$jwk['kid']] = ['n' => $jwk['n'], 'e' => $jwk['e']];
                }
            }
            if ($keys === []) {
                return is_array($cached) ? $cached['keys'] : [];
            }
            is_dir(dirname($cacheFile)) || @mkdir(dirname($cacheFile), 0o700, true);
            @file_put_contents($cacheFile, json_encode(['at' => $now, 'keys' => $keys]), LOCK_EX);

            return $keys;
        };
    }

    private static function fetch(string $url): ?string
    {
        if (function_exists('curl_init')) {
            $handle = curl_init($url);
            curl_setopt_array($handle, [CURLOPT_RETURNTRANSFER => true, CURLOPT_TIMEOUT => 5, CURLOPT_USERAGENT => 'ChessArena-server/1']);
            $body = curl_exec($handle);

            return is_string($body) && curl_getinfo($handle, CURLINFO_RESPONSE_CODE) === 200 ? $body : null;
        }
        $body = @file_get_contents($url, false, stream_context_create(['http' => ['timeout' => 5, 'user_agent' => 'ChessArena-server/1']]));

        return $body === false ? null : $body;
    }

    /** Clé publique RSA (module, exposant) encodée en SubjectPublicKeyInfo. */
    public static function pem(string $modulus, string $exponent): string
    {
        $rsa = self::der(0x30, self::der(0x02, self::unsigned($modulus)) . self::der(0x02, self::unsigned($exponent)));
        $algorithm = self::der(0x30, "\x06\x09\x2a\x86\x48\x86\xf7\x0d\x01\x01\x01\x05\x00");
        $spki = self::der(0x30, $algorithm . self::der(0x03, "\x00" . $rsa));

        return "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode($spki), 64, "\n") . "-----END PUBLIC KEY-----\n";
    }

    private static function unsigned(string $bytes): string
    {
        $bytes = ltrim($bytes, "\x00");

        return $bytes === '' || (ord($bytes[0]) & 0x80) !== 0 ? "\x00" . $bytes : $bytes;
    }

    private static function der(int $tag, string $content): string
    {
        $length = strlen($content);
        $prefix = $length < 0x80 ? chr($length) : (static function (int $n): string {
            $bytes = ltrim(pack('N', $n), "\x00");

            return chr(0x80 | strlen($bytes)) . $bytes;
        })($length);

        return chr($tag) . $prefix . $content;
    }

    /** @return array<string, mixed>|null */
    private static function json(string $segment): ?array
    {
        $raw = self::decode($segment);
        $value = $raw === null ? null : json_decode($raw, true);

        return is_array($value) ? $value : null;
    }

    private static function decode(string $segment): ?string
    {
        $raw = base64_decode(strtr($segment, '-_', '+/'), true);

        return $raw === false ? null : $raw;
    }

    private function refused(): ApiError
    {
        return new ApiError(401, $this->provider . '_token_invalid', "Connexion avec {$this->label} refusée. Réessaie.");
    }
}
