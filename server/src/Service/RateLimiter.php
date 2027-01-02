<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;

/** Limite simple par fenêtre glissante, stockée en base (pas de Redis requis). */
final class RateLimiter
{
    public function __construct(private Database $db, private Clock $clock)
    {
    }

    /** Compte un appel, ou le refuse si la limite est atteinte. */
    public function hit(string $bucket, int $max, int $windowMs): void
    {
        $this->check($bucket, $max, $windowMs);
        $this->record($bucket);
    }

    /** Refuse si la limite est atteinte, sans compter cet appel. */
    public function check(string $bucket, int $max, int $windowMs): void
    {
        $now = $this->clock->nowMs();
        $this->db->run('DELETE FROM rate_events WHERE at < ?', [$now - 3_600_000]);
        $row = $this->db->one('SELECT COUNT(*) AS n FROM rate_events WHERE bucket = ? AND at > ?', [$bucket, $now - $windowMs]);
        if ((int) ($row['n'] ?? 0) >= $max) {
            throw new ApiError(429, 'too_many_requests', 'Trop de tentatives. Réessaie dans quelques minutes.');
        }
    }

    public function record(string $bucket): void
    {
        $this->db->run('INSERT INTO rate_events (bucket, at) VALUES (?, ?)', [$bucket, $this->clock->nowMs()]);
    }

    public function clear(string $bucket): void
    {
        $this->db->run('DELETE FROM rate_events WHERE bucket = ?', [$bucket]);
    }
}
