<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;
use PDOException;

/**
 * Blocage entre joueurs et signalements.
 * Un blocage vaut dans les deux sens : ni recherche, ni demande d'ami, ni appariement, ni invitation.
 * Les signalements sont seulement enregistrés : leur traitement est manuel (bin/reports.php).
 */
final class ModerationService
{
    public const REASONS = ['cheating', 'insults', 'username', 'other'];
    public const MAX_BLOCKS = 200;
    public const DETAILS_MAX_LENGTH = 500;
    /** Nombre de messages reçus du joueur signalé joints à un signalement pour propos déplacés. */
    public const EVIDENCE_MESSAGES = 20;

    public function __construct(private Database $db, private Clock $clock, private RateLimiter $limiter)
    {
    }

    public function block(string $userId, string $targetId): void
    {
        $this->assertTarget($userId, $targetId);
        $count = $this->db->one('SELECT COUNT(*) AS n FROM blocks WHERE blocker_id = ?', [$userId]);
        if ((int) ($count['n'] ?? 0) >= self::MAX_BLOCKS) {
            throw new ApiError(409, 'too_many_blocks', 'Liste de joueurs bloqués pleine.');
        }
        try {
            $this->db->run('INSERT INTO blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)', [$userId, $targetId, $this->clock->nowMs()]);
        } catch (PDOException $error) {
            if (!Database::isUniqueViolation($error)) {
                throw $error;
            }
        }
    }

    public function unblock(string $userId, string $targetId): void
    {
        $this->db->run('DELETE FROM blocks WHERE blocker_id = ? AND blocked_id = ?', [$userId, $targetId]);
    }

    /** @return list<array<string, mixed>> joueurs que `$userId` a bloqués, du plus récent au plus ancien */
    public function blocked(string $userId): array
    {
        return $this->db->all(
            'SELECT u.id, u.username, u.avatar FROM blocks b JOIN users u ON u.id = b.blocked_id
             WHERE b.blocker_id = ? ORDER BY b.created_at DESC',
            [$userId],
        );
    }

    public function hasBlocked(string $userId, string $otherId): bool
    {
        return $this->db->one('SELECT 1 AS x FROM blocks WHERE blocker_id = ? AND blocked_id = ?', [$userId, $otherId]) !== null;
    }

    /** Vrai si l'un des deux joueurs a bloqué l'autre. */
    public function separated(string $a, string $b): bool
    {
        return $this->hasBlocked($a, $b) || $this->hasBlocked($b, $a);
    }

    /** Enregistre un signalement ; pour des propos déplacés, les derniers messages reçus du joueur sont joints. */
    public function report(string $userId, string $targetId, string $reason, string $details, ?string $gameId): void
    {
        $this->assertTarget($userId, $targetId);
        if (!in_array($reason, self::REASONS, true)) {
            throw new ApiError(422, 'invalid_reason', 'Motif de signalement inconnu.');
        }
        $details = trim((string) preg_replace('/[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]/u', '', $details));
        if (mb_strlen($details) > self::DETAILS_MAX_LENGTH) {
            throw new ApiError(422, 'invalid_details', 'La précision ne peut pas dépasser ' . self::DETAILS_MAX_LENGTH . ' caractères.');
        }
        if ($gameId !== null && $this->db->one(
            'SELECT id FROM games WHERE id = ? AND ((white_id = ? AND black_id = ?) OR (white_id = ? AND black_id = ?))',
            [$gameId, $userId, $targetId, $targetId, $userId],
        ) === null) {
            throw new ApiError(422, 'invalid_game', 'Cette partie ne vous a pas opposés.');
        }
        $this->limiter->hit("report:$userId", 5, 3_600_000);

        $evidence = null;
        if ($reason === 'insults') {
            $rows = $this->db->all(
                'SELECT body, created_at FROM messages WHERE sender_id = ? AND recipient_id = ? ORDER BY created_at DESC LIMIT ' . self::EVIDENCE_MESSAGES,
                [$targetId, $userId],
            );
            if ($rows !== []) {
                $evidence = json_encode(array_reverse($rows), JSON_UNESCAPED_UNICODE);
            }
        }
        $this->db->run(
            "INSERT INTO reports (id, reporter_id, reported_id, reason, details, evidence, game_id, status, created_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, 'open', ?)",
            [Ids::random(), $userId, $targetId, $reason, $details, $evidence, $gameId, $this->clock->nowMs()],
        );
    }

    /** Efface blocages et signalements d'un compte supprimé (ceux qu'il a faits comme ceux qui le visent). */
    public function purgeUser(string $userId): void
    {
        $this->db->run('DELETE FROM blocks WHERE blocker_id = ? OR blocked_id = ?', [$userId, $userId]);
        $this->db->run('DELETE FROM reports WHERE reporter_id = ? OR reported_id = ?', [$userId, $userId]);
    }

    private function assertTarget(string $userId, string $targetId): void
    {
        if ($targetId === $userId) {
            throw new ApiError(422, 'self_target', 'Cette action ne peut pas te viser toi-même.');
        }
        if ($this->db->one('SELECT id FROM users WHERE id = ? AND deleted_at IS NULL', [$targetId]) === null) {
            throw new ApiError(404, 'user_not_found', 'Joueur introuvable.');
        }
    }
}
