<?php

declare(strict_types=1);

namespace ChessArena\Push;

use ChessArena\Support\Clock;
use ChessArena\Support\Jwt;
use Closure;

/**
 * Envoi par Firebase Cloud Messaging (API HTTP v1), authentifié par un compte de service.
 * Fermé tant que le fichier du compte de service n'est pas fourni.
 */
final class FcmSender implements PushSender
{
    private const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
    private const DEFAULT_TOKEN_URL = 'https://oauth2.googleapis.com/token';

    /**
     * @param array<string, mixed> $serviceAccount contenu du fichier JSON du compte de service
     * @param (Closure(string, list<string>, string): array{0: int, 1: string})|null $http pour les tests
     */
    public function __construct(private array $serviceAccount, private Clock $clock, private CredentialCache $cache, private ?Closure $http = null)
    {
    }

    public static function closed(Clock $clock): self
    {
        return new self([], $clock, new CredentialCache(null, $clock));
    }

    /** Lit le fichier du compte de service ; fermé s'il est absent ou illisible. */
    public static function fromFile(string $file, Clock $clock, CredentialCache $cache): self
    {
        $account = $file !== '' && is_readable($file) ? json_decode((string) file_get_contents($file), true) : null;

        return new self(is_array($account) ? $account : [], $clock, $cache);
    }

    public function isAvailable(): bool
    {
        foreach (['project_id', 'client_email', 'private_key'] as $field) {
            if (!is_string($this->serviceAccount[$field] ?? null) || $this->serviceAccount[$field] === '') {
                return false;
            }
        }

        return preg_match('/^[a-z0-9-]{4,40}$/', $this->serviceAccount['project_id']) === 1;
    }

    public function send(string $token, string $environment, PushNotification $notification): string
    {
        if (!$this->isAvailable() || $token === '') {
            return self::FAILED;
        }
        $access = $this->cache->remember('fcm-' . substr(hash('sha256', $this->serviceAccount['client_email']), 0, 12), 3000, fn (): string => $this->accessToken());
        if ($access === '') {
            return self::FAILED;
        }
        [$status, $body] = $this->post(
            'https://fcm.googleapis.com/v1/projects/' . $this->serviceAccount['project_id'] . '/messages:send',
            ['authorization: Bearer ' . $access, 'content-type: application/json'],
            self::payload($token, $notification),
        );
        if ($status === 200) {
            return self::SENT;
        }
        $error = json_decode($body, true)['error'] ?? [];
        $code = is_array($error) ? (string) ($error['details'][0]['errorCode'] ?? $error['status'] ?? '') : '';

        return $status === 404 || $code === 'UNREGISTERED' ? self::GONE : self::FAILED;
    }

    /** Message de données seul : l'application construit la notification et peut la taire au premier plan. */
    public static function payload(string $token, PushNotification $notification): string
    {
        $text = $notification->titleKey !== null
            ? ['titleKey' => $notification->titleKey, 'bodyKey' => (string) $notification->bodyKey, 'bodyArgs' => (string) json_encode($notification->bodyArgs, JSON_UNESCAPED_UNICODE)]
            : ['title' => (string) $notification->title, 'body' => (string) $notification->body];

        return (string) json_encode(
            ['message' => ['token' => $token, 'data' => $notification->data + $text, 'android' => ['priority' => 'high']]],
            JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES,
        );
    }

    /** Jeton d'accès OAuth 2 obtenu contre une assertion signée par le compte de service. */
    private function accessToken(): string
    {
        $now = intdiv($this->clock->nowMs(), 1000);
        $tokenUrl = is_string($this->serviceAccount['token_uri'] ?? null) && str_starts_with($this->serviceAccount['token_uri'], 'https://')
            ? $this->serviceAccount['token_uri'] : self::DEFAULT_TOKEN_URL;
        $assertion = Jwt::sign('RS256', ['typ' => 'JWT'], [
            'iss' => $this->serviceAccount['client_email'], 'scope' => self::SCOPE, 'aud' => $tokenUrl, 'iat' => $now, 'exp' => $now + 3600,
        ], $this->serviceAccount['private_key']);
        if ($assertion === '') {
            return '';
        }
        [$status, $body] = $this->post($tokenUrl, ['content-type: application/x-www-form-urlencoded'], http_build_query([
            'grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer', 'assertion' => $assertion,
        ]));
        $token = $status === 200 ? (json_decode($body, true)['access_token'] ?? null) : null;

        return is_string($token) ? $token : '';
    }

    /**
     * @param list<string> $headers
     * @return array{0: int, 1: string}
     */
    private function post(string $url, array $headers, string $body): array
    {
        return $this->http !== null ? ($this->http)($url, $headers, $body) : HttpClient::post($url, $headers, $body);
    }
}
