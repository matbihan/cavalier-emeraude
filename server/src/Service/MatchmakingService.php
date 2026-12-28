<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;

/**
 * Appariement par file d'attente en base. Le client interroge sa recherche ;
 * chaque interrogation prolonge sa présence et retente un appariement.
 */
final class MatchmakingService
{
    /** Une recherche qui n'est plus interrogée depuis ce délai est ignorée. */
    public const STALE_MS = 8_000;
    private const BASE_WINDOW = 100;
    private const WINDOW_PER_SECOND = 40;

    public function __construct(
        private Database $db,
        private Clock $clock,
        private RatingService $ratings,
        private GameService $games,
        private ModerationService $moderation,
    ) {
    }

    /** @return array{status: string, gameId: ?string} */
    public function seek(string $userId, int $initialMs, int $incrementMs): array
    {
        self::assertTimeControl($initialMs, $incrementMs);
        $active = $this->games->activeGameId($userId);
        if ($active !== null) {
            throw new ApiError(409, 'already_playing', 'Une partie est déjà en cours.', ['gameId' => $active]);
        }
        $category = RatingService::category($initialMs, $incrementMs);
        $now = $this->clock->nowMs();
        $this->db->transaction(function () use ($userId, $initialMs, $incrementMs, $category, $now): void {
            $this->db->run('DELETE FROM seeks WHERE user_id = ?', [$userId]);
            $this->db->run(
                'INSERT INTO seeks (user_id, initial_ms, increment_ms, rating, created_at, seen_at) VALUES (?, ?, ?, ?, ?, ?)',
                [$userId, $initialMs, $incrementMs, (int) round($this->ratings->get($userId, $category)['rating']), $now, $now],
            );
        });

        return $this->poll($userId);
    }

    /** @return array{status: string, gameId: ?string} */
    public function poll(string $userId): array
    {
        return $this->db->transaction(function () use ($userId): array {
            $mine = $this->db->one('SELECT * FROM seeks WHERE user_id = ?' . $this->db->forUpdate(), [$userId]);
            if ($mine === null) {
                return ['status' => 'none', 'gameId' => null];
            }
            if ($mine['game_id'] !== null) {
                $this->db->run('DELETE FROM seeks WHERE user_id = ?', [$userId]);

                return ['status' => 'matched', 'gameId' => $mine['game_id']];
            }
            $now = $this->clock->nowMs();
            $this->db->run('UPDATE seeks SET seen_at = ? WHERE user_id = ?', [$now, $userId]);

            $candidates = $this->db->all(
                'SELECT * FROM seeks WHERE initial_ms = ? AND increment_ms = ? AND user_id <> ? AND game_id IS NULL AND seen_at > ?
                 ORDER BY ABS(rating - ?) ASC, created_at ASC LIMIT 5' . $this->db->forUpdate(),
                [$mine['initial_ms'], $mine['increment_ms'], $userId, $now - self::STALE_MS, $mine['rating']],
            );
            foreach ($candidates as $other) {
                // L'écart de classement accepté s'élargit avec l'attente du plus patient des deux.
                $waited = intdiv($now - min((int) $mine['created_at'], (int) $other['created_at']), 1000);
                if (abs((int) $other['rating'] - (int) $mine['rating']) > self::BASE_WINDOW + self::WINDOW_PER_SECOND * $waited) {
                    continue;
                }
                if ($this->moderation->separated($userId, $other['user_id'])) {
                    continue;
                }
                $pair = random_int(0, 1) === 0 ? [$userId, $other['user_id']] : [$other['user_id'], $userId];
                try {
                    $gameId = $this->games->create($pair[0], $pair[1], (int) $mine['initial_ms'], (int) $mine['increment_ms'], true);
                } catch (ApiError) {
                    continue;
                }
                $this->db->run('UPDATE seeks SET game_id = ? WHERE user_id = ?', [$gameId, $other['user_id']]);
                $this->db->run('DELETE FROM seeks WHERE user_id = ?', [$userId]);

                return ['status' => 'matched', 'gameId' => $gameId];
            }

            return ['status' => 'waiting', 'gameId' => null];
        });
    }

    public function cancel(string $userId): void
    {
        $this->db->run('DELETE FROM seeks WHERE user_id = ? AND game_id IS NULL', [$userId]);
    }

    public static function assertTimeControl(int $initialMs, int $incrementMs): void
    {
        if ($initialMs < 30_000 || $initialMs > 10_800_000 || $incrementMs < 0 || $incrementMs > 180_000
            || $initialMs % 1000 !== 0 || $incrementMs % 1000 !== 0) {
            throw new ApiError(422, 'invalid_time_control', 'Cadence invalide.');
        }
    }
}
