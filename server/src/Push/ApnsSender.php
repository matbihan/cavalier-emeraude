<?php

declare(strict_types=1);

namespace ChessArena\Push;

use ChessArena\Support\Clock;
use ChessArena\Support\Jwt;
use Closure;

/**
 * Envoi par le service de notifications d'Apple (APNs, HTTP/2, authentification par jeton).
 * Fermé tant que l'identifiant d'équipe, l'identifiant de clé, la clé privée et l'identifiant de bundle manquent.
 */
final class ApnsSender implements PushSender
{
    private const HOSTS = ['production' => 'https://api.push.apple.com', 'sandbox' => 'https://api.sandbox.push.apple.com'];
    /** Apple accepte un jeton d'une heure et refuse ceux renouvelés plus d'une fois toutes les 20 minutes. */
    private const TOKEN_LIFETIME_SECONDS = 1800;

    /**
     * @param string $privateKey clé APNs au format PEM (fichier .p8)
     * @param (Closure(string, list<string>, string): array{0: int, 1: string})|null $http pour les tests
     */
    public function __construct(
        private string $bundleId,
        private string $teamId,
        private string $keyId,
        private string $privateKey,
        private Clock $clock,
        private CredentialCache $cache,
        private ?Closure $http = null,
    ) {
    }

    public function isAvailable(): bool
    {
        return $this->bundleId !== '' && $this->teamId !== '' && $this->keyId !== '' && $this->privateKey !== ''
            && ($this->http !== null || HttpClient::supportsHttp2());
    }

    public function applicationKey(): ?string
    {
        return null;
    }

    public function send(PushDevice $device, PushNotification $notification): string
    {
        $token = $device->token;
        // Un jeton APNs est une suite hexadécimale : tout autre contenu ne doit pas finir dans une URL.
        if (!$this->isAvailable() || preg_match('/^[0-9a-f]{32,200}$/i', $token) !== 1) {
            return self::FAILED;
        }
        $bearer = $this->cache->remember('apns-' . substr(hash('sha256', $this->teamId . $this->keyId), 0, 12), self::TOKEN_LIFETIME_SECONDS, fn (): string => Jwt::sign(
            'ES256', ['kid' => $this->keyId], ['iss' => $this->teamId, 'iat' => intdiv($this->clock->nowMs(), 1000)], $this->privateKey,
        ));
        if ($bearer === '') {
            return self::FAILED;
        }
        $url = (self::HOSTS[$device->environment] ?? self::HOSTS['production']) . '/3/device/' . strtolower($token);
        $headers = [
            'authorization: bearer ' . $bearer, 'apns-topic: ' . $this->bundleId, 'apns-push-type: alert',
            'apns-priority: 10', 'apns-expiration: ' . (intdiv($this->clock->nowMs(), 1000) + 3600), 'content-type: application/json',
        ];
        [$status, $body] = $this->http !== null
            ? ($this->http)($url, $headers, self::payload($notification))
            : HttpClient::post($url, $headers, self::payload($notification), http2: true);
        if ($status === 200) {
            return self::SENT;
        }
        $reason = json_decode($body, true)['reason'] ?? '';

        return $status === 410 || in_array($reason, ['BadDeviceToken', 'Unregistered', 'DeviceTokenNotForTopic'], true) ? self::GONE : self::FAILED;
    }

    public static function payload(PushNotification $notification): string
    {
        $alert = $notification->titleKey !== null
            ? ['title-loc-key' => $notification->titleKey, 'loc-key' => $notification->bodyKey, 'loc-args' => $notification->bodyArgs]
            : ['title' => $notification->title, 'body' => $notification->body];

        return (string) json_encode(
            ['aps' => ['alert' => $alert, 'sound' => 'default', 'thread-id' => $notification->kind]] + $notification->data,
            JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES,
        );
    }
}
