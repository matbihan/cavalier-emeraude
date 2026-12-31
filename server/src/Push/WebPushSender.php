<?php

declare(strict_types=1);

namespace ChessArena\Push;

use ChessArena\Support\Clock;
use ChessArena\Support\Jwt;
use Closure;
use OpenSSLAsymmetricKey;

/**
 * Envoi aux appareils Android par Web Push (RFC 8030), chiffré pour l'appareil (RFC 8291) et signé par la clé
 * VAPID du serveur (RFC 8292). Le service de Google remet le message aux services Google Play du téléphone,
 * sans projet Firebase ni bibliothèque de Google dans l'application (UnifiedPush).
 * Fermé tant que la clé privée n'est pas fournie.
 */
final class WebPushSender implements PushSender
{
    private const ORIGIN = 'https://fcm.googleapis.com';
    private const MESSAGE_LIFETIME_SECONDS = 3600;
    /** Durée de la signature VAPID ; la RFC 8292 la limite à 24 heures. */
    private const SIGNATURE_LIFETIME_SECONDS = 43_200;

    private ?OpenSSLAsymmetricKey $key;
    private string $publicKey;

    /**
     * @param string $privateKey clé P-256 au format PEM
     * @param string $contact adresse « https: » ou « mailto: » du responsable, jointe à la signature ; facultative
     * @param (Closure(string, list<string>, string): array{0: int, 1: string})|null $http pour les tests
     */
    public function __construct(private string $privateKey, private string $contact, private Clock $clock, private ?Closure $http = null)
    {
        $this->key = $privateKey === '' ? null : (@openssl_pkey_get_private($privateKey) ?: null);
        $this->publicKey = $this->key === null ? '' : WebPushEncryption::rawPublicKey($this->key);
    }

    /** Lit le fichier de la clé privée ; fermé s'il est absent ou illisible. */
    public static function fromFile(string $file, string $contact, Clock $clock): self
    {
        return new self($file !== '' && is_readable($file) ? (string) file_get_contents($file) : '', $contact, $clock);
    }

    public function isAvailable(): bool
    {
        return $this->publicKey !== '' && ($this->http !== null || function_exists('curl_init'));
    }

    public function applicationKey(): ?string
    {
        return $this->isAvailable() ? Jwt::b64($this->publicKey) : null;
    }

    /**
     * L'adresse vient de l'application : seul le service de Google est accepté, sinon un client pourrait faire
     * appeler n'importe quelle adresse par le serveur.
     */
    public static function acceptsSubscription(string $endpoint, string $publicKey, string $authSecret): bool
    {
        return preg_match('#^' . preg_quote(self::ORIGIN, '#') . '/(?:fcm/send|wp)/[A-Za-z0-9_:-]{1,1000}$#D', $endpoint) === 1
            && WebPushEncryption::publicKey(WebPushEncryption::decode($publicKey)) !== null
            && strlen(WebPushEncryption::decode($authSecret)) === WebPushEncryption::AUTH_BYTES;
    }

    public function send(PushDevice $device, PushNotification $notification): string
    {
        if (!$this->isAvailable() || !self::acceptsSubscription($device->token, $device->publicKey, $device->authSecret)) {
            return self::FAILED;
        }
        $body = WebPushEncryption::encrypt(self::payload($notification), WebPushEncryption::decode($device->publicKey), WebPushEncryption::decode($device->authSecret));
        $signature = Jwt::sign('ES256', ['typ' => 'JWT'], [
            'aud' => self::ORIGIN, 'exp' => intdiv($this->clock->nowMs(), 1000) + self::SIGNATURE_LIFETIME_SECONDS,
        ] + ($this->contact === '' ? [] : ['sub' => $this->contact]), $this->privateKey);
        if ($body === '' || $signature === '') {
            return self::FAILED;
        }
        $headers = [
            'authorization: vapid t=' . $signature . ', k=' . Jwt::b64($this->publicKey), 'content-encoding: aes128gcm',
            'content-type: application/octet-stream', 'ttl: ' . self::MESSAGE_LIFETIME_SECONDS, 'urgency: high',
        ];
        [$status] = $this->http !== null ? ($this->http)($device->token, $headers, $body) : HttpClient::post($device->token, $headers, $body);

        return match (true) {
            $status >= 200 && $status < 300 => self::SENT,
            $status === 404 || $status === 410 => self::GONE,
            default => self::FAILED,
        };
    }

    /** Données seules : l'application construit la notification et peut la taire au premier plan. */
    public static function payload(PushNotification $notification): string
    {
        $text = $notification->titleKey !== null
            ? ['titleKey' => $notification->titleKey, 'bodyKey' => (string) $notification->bodyKey, 'bodyArgs' => (string) json_encode($notification->bodyArgs, JSON_UNESCAPED_UNICODE)]
            : ['title' => (string) $notification->title, 'body' => (string) $notification->body];

        return (string) json_encode($notification->data + $text, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    }
}
