<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;

/**
 * Sessions ouvertes : jetons d'accès, dont seule l'empreinte est gardée. Une session inutilisée se ferme d'elle-même.
 * Un appareil enregistré pour les notifications suit la session qui l'a enregistré : fermée, il n'est plus prévenu.
 */
final class SessionService
{
    /** Durée sans aucune requête au bout de laquelle une session est fermée. */
    public const IDLE_LIFETIME_MS = 180 * 86_400_000;
    private const TOUCH_INTERVAL_MS = 3_600_000;

    public function __construct(private Database $db, private Clock $clock)
    {
    }

    public static function hash(string $token): string
    {
        return hash('sha256', $token);
    }

    public function open(string $userId): string
    {
        $token = bin2hex(random_bytes(32));
        $now = $this->clock->nowMs();
        $this->db->run('DELETE FROM tokens WHERE last_used_at < ?', [$now - self::IDLE_LIFETIME_MS]);
        $this->forgetOrphanDevices();
        $this->db->run('INSERT INTO tokens (token_hash, user_id, created_at, last_used_at) VALUES (?, ?, ?, ?)', [self::hash($token), $userId, $now, $now]);

        return $token;
    }

    /** Retourne l'identifiant de l'utilisateur porteur du jeton. */
    public function authenticate(?string $token): string
    {
        if ($token === null || $token === '') {
            throw new ApiError(401, 'unauthenticated', 'Connexion requise.');
        }
        $now = $this->clock->nowMs();
        $hash = self::hash($token);
        $row = $this->db->one(
            'SELECT t.user_id, t.last_used_at FROM tokens t JOIN users u ON u.id = t.user_id
             WHERE t.token_hash = ? AND t.last_used_at >= ? AND u.deleted_at IS NULL',
            [$hash, $now - self::IDLE_LIFETIME_MS],
        );
        if ($row === null) {
            throw new ApiError(401, 'unauthenticated', 'Session expirée. Reconnecte-toi.');
        }
        if ($now - (int) $row['last_used_at'] > self::TOUCH_INTERVAL_MS) {
            $this->db->run('UPDATE tokens SET last_used_at = ? WHERE token_hash = ?', [$now, $hash]);
        }

        return $row['user_id'];
    }

    public function close(string $token): void
    {
        $this->db->transaction(function () use ($token): void {
            $this->db->run('DELETE FROM tokens WHERE token_hash = ?', [self::hash($token)]);
            $this->forgetOrphanDevices();
        });
    }

    /** Ferme toutes les sessions du joueur, sauf celle de `$keptToken` s'il est fourni. */
    public function closeAll(string $userId, ?string $keptToken = null): void
    {
        $this->db->transaction(function () use ($userId, $keptToken): void {
            $this->db->run('DELETE FROM tokens WHERE user_id = ? AND token_hash <> ?', [$userId, $keptToken === null ? '' : self::hash($keptToken)]);
            $this->forgetOrphanDevices();
            // Appareils enregistrés avant que leur session soit notée : dans le doute, ils ne sont plus prévenus.
            $this->db->run('DELETE FROM push_devices WHERE user_id = ? AND token_hash NOT IN (SELECT token_hash FROM push_device_sessions)', [$userId]);
        });
    }

    private function forgetOrphanDevices(): void
    {
        $this->db->run('DELETE FROM push_devices WHERE token_hash IN (SELECT token_hash FROM push_device_sessions WHERE session_hash NOT IN (SELECT token_hash FROM tokens))');
        $this->db->run('DELETE FROM push_device_sessions WHERE token_hash NOT IN (SELECT token_hash FROM push_devices)');
    }
}
