<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Rating\Glicko2;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;

/** Classements Glicko-2 par cadence. Chaque partie classée forme une période de classement. */
final class RatingService
{
    public const CATEGORIES = ['bullet', 'blitz', 'rapid', 'classical'];
    /** Au-delà de cette déviation, le classement est affiché comme provisoire. */
    public const PROVISIONAL_DEVIATION = 110.0;
    private const MIN_DEVIATION = 45.0;

    public function __construct(private Database $db, private Clock $clock)
    {
    }

    /** Durée estimée d'une partie de 40 coups, comme le font les serveurs de jeu. */
    public static function category(int $initialMs, int $incrementMs): string
    {
        $seconds = intdiv($initialMs, 1000) + 40 * intdiv($incrementMs, 1000);

        return match (true) {
            $seconds < 180 => 'bullet',
            $seconds < 600 => 'blitz',
            $seconds < 3600 => 'rapid',
            default => 'classical',
        };
    }

    /** @return array{rating: float, deviation: float, volatility: float, games: int, wins: int, draws: int, losses: int} */
    public function get(string $userId, string $category): array
    {
        $row = $this->db->one('SELECT * FROM ratings WHERE user_id = ? AND category = ?', [$userId, $category]);

        return [
            'rating' => (float) ($row['rating'] ?? Glicko2::DEFAULT_RATING),
            'deviation' => (float) ($row['deviation'] ?? Glicko2::DEFAULT_DEVIATION),
            'volatility' => (float) ($row['volatility'] ?? Glicko2::DEFAULT_VOLATILITY),
            'games' => (int) ($row['games'] ?? 0),
            'wins' => (int) ($row['wins'] ?? 0),
            'draws' => (int) ($row['draws'] ?? 0),
            'losses' => (int) ($row['losses'] ?? 0),
        ];
    }

    /** @return array<string, array<string, mixed>> classements par cadence, prêts pour l'API */
    public function summary(string $userId): array
    {
        $out = [];
        foreach (self::CATEGORIES as $category) {
            $r = $this->get($userId, $category);
            $out[$category] = [
                'rating' => (int) round($r['rating']),
                'deviation' => (int) round($r['deviation']),
                'provisional' => $r['deviation'] > self::PROVISIONAL_DEVIATION,
                'games' => $r['games'],
                'wins' => $r['wins'],
                'draws' => $r['draws'],
                'losses' => $r['losses'],
            ];
        }

        return $out;
    }

    /**
     * Applique le résultat d'une partie classée aux deux joueurs.
     *
     * @return array{0: int, 1: int} nouveaux classements arrondis [blancs, noirs]
     */
    public function applyResult(string $whiteId, string $blackId, string $category, string $result): array
    {
        $whiteScore = match ($result) {
            '1-0' => 1.0,
            '0-1' => 0.0,
            default => 0.5,
        };
        $white = $this->get($whiteId, $category);
        $black = $this->get($blackId, $category);

        $newWhite = Glicko2::update($white['rating'], $white['deviation'], $white['volatility'],
            [[$black['rating'], $black['deviation'], $whiteScore]]);
        $newBlack = Glicko2::update($black['rating'], $black['deviation'], $black['volatility'],
            [[$white['rating'], $white['deviation'], 1.0 - $whiteScore]]);

        $this->store($whiteId, $category, $white, $newWhite, $whiteScore);
        $this->store($blackId, $category, $black, $newBlack, 1.0 - $whiteScore);

        return [(int) round($newWhite[0]), (int) round($newBlack[0])];
    }

    /**
     * @param array<string, mixed> $previous
     * @param array{0: float, 1: float, 2: float} $next
     */
    private function store(string $userId, string $category, array $previous, array $next, float $score): void
    {
        $this->db->run('DELETE FROM ratings WHERE user_id = ? AND category = ?', [$userId, $category]);
        $this->db->run(
            'INSERT INTO ratings (user_id, category, rating, deviation, volatility, games, wins, draws, losses, updated_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
            [
                $userId, $category, $next[0], max(self::MIN_DEVIATION, $next[1]), $next[2],
                $previous['games'] + 1,
                $previous['wins'] + ($score === 1.0 ? 1 : 0),
                $previous['draws'] + ($score === 0.5 ? 1 : 0),
                $previous['losses'] + ($score === 0.0 ? 1 : 0),
                $this->clock->nowMs(),
            ],
        );
    }

    /**
     * Classement après chaque partie classée, du plus ancien au plus récent (les 300 dernières).
     *
     * @return array<string, mixed>
     */
    public function history(string $userId, string $category): array
    {
        // Tiré des parties elles-mêmes : chaque partie classée terminée garde le classement obtenu.
        $rows = $this->db->all(
            "SELECT white_id, white_rating_after, black_rating_after, finished_at FROM games
             WHERE rated = 1 AND category = ? AND (white_id = ? OR black_id = ?)
               AND white_rating_after IS NOT NULL AND black_rating_after IS NOT NULL
             ORDER BY finished_at DESC, id DESC LIMIT 300",
            [$category, $userId, $userId],
        );
        $total = $this->get($userId, $category)['games'];
        $points = [];
        foreach ($rows as $i => $row) {
            $points[] = [
                'games' => max(1, $total - $i),
                'rating' => (int) ($row['white_id'] === $userId ? $row['white_rating_after'] : $row['black_rating_after']),
                'at' => (int) $row['finished_at'],
            ];
        }
        $points = array_reverse($points);

        return ['category' => $category, 'initialRating' => (int) round(Glicko2::DEFAULT_RATING), 'points' => $points];
    }

    /** @return array<string, mixed> */
    public function leaderboard(string $category, ?string $viewerId, int $limit = 50): array
    {
        $rows = $this->db->all(
            'SELECT r.user_id, r.rating, r.deviation, r.games, u.username, u.avatar
             FROM ratings r JOIN users u ON u.id = r.user_id
             WHERE r.category = ? AND u.deleted_at IS NULL
             ORDER BY r.rating DESC, r.games DESC LIMIT ' . max(1, min(100, $limit)),
            [$category],
        );
        $entries = [];
        foreach ($rows as $i => $row) {
            $entries[] = $this->entry($row, $i + 1);
        }

        $me = null;
        if ($viewerId !== null) {
            $mine = $this->db->one(
                'SELECT r.user_id, r.rating, r.deviation, r.games, u.username, u.avatar
                 FROM ratings r JOIN users u ON u.id = r.user_id WHERE r.category = ? AND r.user_id = ?',
                [$category, $viewerId],
            );
            if ($mine !== null) {
                $above = $this->db->one(
                    'SELECT COUNT(*) AS n FROM ratings r JOIN users u ON u.id = r.user_id
                     WHERE r.category = ? AND u.deleted_at IS NULL AND r.rating > ?',
                    [$category, $mine['rating']],
                );
                $me = $this->entry($mine, (int) $above['n'] + 1);
            }
        }

        return ['category' => $category, 'entries' => $entries, 'me' => $me];
    }

    /**
     * @param array<string, mixed> $row
     * @return array<string, mixed>
     */
    private function entry(array $row, int $rank): array
    {
        return [
            'rank' => $rank,
            'userId' => $row['user_id'],
            'username' => $row['username'],
            'avatar' => $row['avatar'],
            'rating' => (int) round((float) $row['rating']),
            'provisional' => (float) $row['deviation'] > self::PROVISIONAL_DEVIATION,
            'games' => (int) $row['games'],
        ];
    }
}
