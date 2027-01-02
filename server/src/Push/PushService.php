<?php

declare(strict_types=1);

namespace ChessArena\Push;

use ChessArena\Service\SessionService;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use Throwable;

/**
 * Appareils enregistrés et notifications distantes.
 *
 * Les services métier déposent une notification avec {@see queue()} pendant la requête ; rien ne part
 * avant {@see deliver()}, appelé une fois la réponse rendue : une requête annulée n'envoie donc rien,
 * et un service de notification lent ne retarde pas le joueur.
 */
final class PushService
{
    /** Familles que le joueur peut couper, et types de notification qu'elles couvrent. */
    public const FAMILIES = [
        'message' => ['message'],
        'friend' => ['friend_request', 'friend_accept'],
        'challenge' => ['challenge', 'challenge_accept', 'correspondence', 'correspondence_accept'],
        'your_turn' => ['your_turn'],
    ];
    public const MAX_DEVICES_PER_USER = 10;
    public const MAX_TOKEN_LENGTH = 4096;
    public const MESSAGE_PREVIEW_LENGTH = 140;
    /** « À toi de jouer » n'est envoyé qu'à un joueur resté sans requête pendant ce délai. */
    public const AWAY_MS = 60_000;

    /**
     * Google répond « abonnement expiré » pendant les premières secondes d'un abonnement neuf (constaté le
     * 31/12/2026) : un appareil enregistré depuis moins longtemps n'est pas oublié sur ce seul refus.
     */
    public const SETTLING_MS = 600_000;

    /** @var list<array{recipient: string, sender: string, kind: string, data: array<string, string>, args: list<string>, text: ?string, awayMs: int}> */
    private array $pending = [];

    /** @param array<string, PushSender> $senders par plate-forme (« ios », « android ») */
    public function __construct(private Database $db, private Clock $clock, private array $senders)
    {
    }

    /** @return array{ios: bool, android: bool, webPushKey: ?string} plates-formes ouvertes, et clé publique à présenter pour s'abonner sur Android */
    public function availability(): array
    {
        return [
            'ios' => isset($this->senders['ios']) && $this->senders['ios']->isAvailable(),
            'android' => isset($this->senders['android']) && $this->senders['android']->isAvailable(),
            'webPushKey' => isset($this->senders['android']) ? $this->senders['android']->applicationKey() : null,
        ];
    }

    /**
     * @param mixed $families liste des familles activées
     * @param mixed $keys clés Web Push de l'appareil Android : « p256dh » et « auth »
     * @param string $sessionHash empreinte de la session en cours : l'appareil est oublié quand elle se ferme
     */
    public function register(string $userId, string $token, string $platform, string $environment, mixed $families, mixed $keys, string $sessionHash): void
    {
        $token = trim($token);
        if ($token === '' || strlen($token) > self::MAX_TOKEN_LENGTH || !in_array($platform, ['ios', 'android'], true) || !is_array($families)) {
            throw new ApiError(422, 'invalid_device', 'Appareil invalide.');
        }
        foreach ($families as $family) {
            if (!is_string($family) || !isset(self::FAMILIES[$family])) {
                throw new ApiError(422, 'invalid_device', 'Type de notification inconnu.');
            }
        }
        $publicKey = $authSecret = '';
        if ($platform === 'android') {
            $publicKey = is_array($keys) && is_string($keys['p256dh'] ?? null) ? $keys['p256dh'] : '';
            $authSecret = is_array($keys) && is_string($keys['auth'] ?? null) ? $keys['auth'] : '';
            if (!WebPushSender::acceptsSubscription($token, $publicKey, $authSecret)) {
                throw new ApiError(422, 'invalid_device', 'Appareil invalide.');
            }
        }
        $enabled = implode(',', array_values(array_intersect(array_keys(self::FAMILIES), $families)));
        $environment = $platform === 'ios' && $environment === 'sandbox' ? 'sandbox' : 'production';
        $hash = hash('sha256', $token);
        $this->db->transaction(function () use ($userId, $token, $platform, $environment, $publicKey, $authSecret, $enabled, $hash, $sessionHash): void {
            // Le même téléphone peut changer de compte : le jeton suit le dernier compte connecté.
            $this->db->run('DELETE FROM push_devices WHERE token_hash = ?', [$hash]);
            $this->db->run(
                'INSERT INTO push_devices (token_hash, token, user_id, platform, environment, public_key, auth_secret, families, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)',
                [$hash, $token, $userId, $platform, $environment, $publicKey, $authSecret, $enabled, $this->clock->nowMs()],
            );
            $this->db->run('DELETE FROM push_device_sessions WHERE token_hash = ?', [$hash]);
            $this->db->run('INSERT INTO push_device_sessions (token_hash, session_hash) VALUES (?, ?)', [$hash, $sessionHash]);
            $stale = array_slice($this->db->all('SELECT token_hash FROM push_devices WHERE user_id = ? ORDER BY updated_at DESC, token_hash', [$userId]), self::MAX_DEVICES_PER_USER);
            foreach ($stale as $row) {
                $this->db->run('DELETE FROM push_devices WHERE token_hash = ?', [$row['token_hash']]);
            }
        });
    }

    public function unregister(string $userId, string $token): void
    {
        $this->db->run('DELETE FROM push_devices WHERE token_hash = ? AND user_id = ?', [hash('sha256', trim($token)), $userId]);
    }

    public function purgeUser(string $userId): void
    {
        $this->db->run('DELETE FROM push_devices WHERE user_id = ?', [$userId]);
    }

    /**
     * Dépose une notification pour $recipientId, déclenchée par $senderId.
     *
     * @param array<string, string> $data identifiants joints (« gameId », « challengeId »)
     * @param list<string> $args arguments du texte après le pseudo de l'expéditeur
     * @param ?string $text texte littéral (message d'un ami)
     * @param ?int $awayMs pour « à toi de jouer », délai sans requête à la place de {@see AWAY_MS}
     */
    public function queue(string $recipientId, string $senderId, string $kind, array $data = [], array $args = [], ?string $text = null, ?int $awayMs = null): void
    {
        if ($recipientId !== $senderId && self::familyOf($kind) !== null) {
            $this->pending[] = ['recipient' => $recipientId, 'sender' => $senderId, 'kind' => $kind, 'data' => $data, 'args' => $args, 'text' => $text, 'awayMs' => $awayMs ?? self::AWAY_MS];
        }
    }

    /** Oublie ce qui a été déposé : la requête a échoué et ses écritures sont annulées. */
    public function discard(): void
    {
        $this->pending = [];
    }

    public function hasPending(): bool
    {
        return $this->pending !== [];
    }

    /** Envoie ce qui a été déposé. Ne lève jamais : un échec d'envoi ne concerne pas la requête en cours. */
    public function deliver(): int
    {
        $sent = 0;
        $pending = $this->pending;
        $this->pending = [];
        foreach ($pending as $item) {
            try {
                $sent += $this->deliverOne($item);
            } catch (Throwable $error) {
                error_log('[ChessArena] notification : ' . $error->getMessage());
            }
        }

        return $sent;
    }

    /** @param array{recipient: string, sender: string, kind: string, data: array<string, string>, args: list<string>, text: ?string, awayMs: int} $item */
    private function deliverOne(array $item): int
    {
        $family = (string) self::familyOf($item['kind']);
        $devices = array_values(array_filter(
            // Un appareil sans session connue a été enregistré avant que le lien soit tenu : il reste prévenu.
            $this->db->all(
                'SELECT d.token_hash, d.token, d.platform, d.environment, d.public_key, d.auth_secret, d.families, d.updated_at FROM push_devices d
                 LEFT JOIN push_device_sessions s ON s.token_hash = d.token_hash LEFT JOIN tokens t ON t.token_hash = s.session_hash
                 WHERE d.user_id = ? AND (s.token_hash IS NULL OR t.last_used_at >= ?)',
                [$item['recipient'], $this->clock->nowMs() - SessionService::IDLE_LIFETIME_MS],
            ),
            fn (array $device): bool => in_array($family, explode(',', (string) $device['families']), true)
                && isset($this->senders[$device['platform']]) && $this->senders[$device['platform']]->isAvailable(),
        ));
        if ($devices === []) {
            return 0;
        }
        if ($item['kind'] === 'your_turn') {
            $seen = $this->db->one('SELECT seen_at FROM presence WHERE user_id = ?', [$item['recipient']]);
            if ($seen !== null && $this->clock->nowMs() - (int) $seen['seen_at'] < $item['awayMs']) {
                return 0;
            }
        }
        $sender = $this->db->one('SELECT username FROM users WHERE id = ?', [$item['sender']]);
        if ($sender === null) {
            return 0;
        }
        $notification = self::compose($item, (string) $sender['username']);
        $sent = 0;
        foreach ($devices as $device) {
            $result = $this->senders[$device['platform']]->send(
                new PushDevice((string) $device['token'], (string) $device['environment'], (string) $device['public_key'], (string) $device['auth_secret']),
                $notification,
            );
            if ($result === PushSender::GONE && $this->clock->nowMs() - (int) $device['updated_at'] >= self::SETTLING_MS) {
                $this->db->run('DELETE FROM push_devices WHERE token_hash = ?', [$device['token_hash']]);
            }
            $sent += $result === PushSender::SENT ? 1 : 0;
        }

        return $sent;
    }

    /** @param array{recipient: string, sender: string, kind: string, data: array<string, string>, args: list<string>, text: ?string, awayMs: int} $item */
    private static function compose(array $item, string $username): PushNotification
    {
        $data = ['kind' => $item['kind'], 'userId' => $item['sender']] + $item['data'];
        if ($item['kind'] === 'message') {
            $text = (string) $item['text'];

            return new PushNotification('message', $data, title: $username, body: mb_strlen($text) > self::MESSAGE_PREVIEW_LENGTH
                ? mb_substr($text, 0, self::MESSAGE_PREVIEW_LENGTH - 1) . '…' : $text);
        }

        return new PushNotification(
            $item['kind'], $data,
            titleKey: 'push_' . $item['kind'] . '_title', bodyKey: 'push_' . $item['kind'] . '_body', bodyArgs: [$username, ...$item['args']],
        );
    }

    private static function familyOf(string $kind): ?string
    {
        foreach (self::FAMILIES as $family => $kinds) {
            if (in_array($kind, $kinds, true)) {
                return $family;
            }
        }

        return null;
    }
}
