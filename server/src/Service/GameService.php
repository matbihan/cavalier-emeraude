<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Chess\Position;
use ChessArena\Push\PushService;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;

/**
 * Parties en ligne. Le serveur fait autorité : il valide chaque coup, tient la pendule
 * et décide de la fin de partie. Chaque changement d'état incrémente `version`.
 */
final class GameService
{
    /** Délai accordé à chaque joueur pour jouer son premier coup avant annulation. */
    public const START_TIMEOUT_MS = 60_000;
    /** Un joueur est considéré connecté s'il a interrogé la partie récemment. */
    public const PRESENCE_MS = 30_000;
    public const DAY_MS = 86_400_000;
    /**
     * Catégorie des parties par correspondance. `initial_ms` y vaut le délai accordé pour chaque coup, premier compris,
     * et repart entier à chaque trait. Elles ne sont pas classées et ne comptent pas comme « partie en cours ».
     */
    public const CORRESPONDENCE = 'correspondence';
    public const MAX_CORRESPONDENCE = 20;
    /** Parties terminées encore listées : les dix dernières du mois. */
    private const RECENT_MS = 30 * self::DAY_MS;
    private const RECENT_COUNT = 10;
    /** Un joueur qui a l'application ouverte l'interroge au moins toutes les vingt secondes. */
    private const CORRESPONDENCE_AWAY_MS = 25_000;

    public function __construct(private Database $db, private Clock $clock, private RatingService $ratings, private ?PushService $push = null)
    {
    }

    /** Crée une partie. À appeler dans une transaction ; refuse si l'un des joueurs joue déjà. */
    public function create(string $whiteId, string $blackId, int $initialMs, int $incrementMs, bool $rated): string
    {
        return $this->db->transaction(function () use ($whiteId, $blackId, $initialMs, $incrementMs, $rated): string {
            $ids = [$whiteId, $blackId];
            sort($ids);
            // Verrouille les deux comptes dans un ordre fixe : pas de double partie en cas d'appels simultanés.
            foreach ($ids as $id) {
                $this->db->one('SELECT id FROM users WHERE id = ?' . $this->db->forUpdate(), [$id]);
            }
            foreach ([$whiteId, $blackId] as $id) {
                $active = $this->activeGameId($id);
                if ($active !== null) {
                    throw new ApiError(409, 'already_playing', 'Une partie est déjà en cours.', ['gameId' => $active]);
                }
            }

            return $this->insert($whiteId, $blackId, $initialMs, $incrementMs, RatingService::category($initialMs, $incrementMs), $rated);
        });
    }

    /** Crée une partie par correspondance ; plusieurs peuvent être menées de front. */
    public function createCorrespondence(string $whiteId, string $blackId, int $daysPerMove, string $viewerId): string
    {
        return $this->db->transaction(function () use ($whiteId, $blackId, $daysPerMove, $viewerId): string {
            $ids = [$whiteId, $blackId];
            sort($ids);
            foreach ($ids as $id) {
                $this->db->one('SELECT id FROM users WHERE id = ?' . $this->db->forUpdate(), [$id]);
            }
            foreach ($ids as $id) {
                $this->assertCorrespondenceRoom($id, $viewerId);
            }

            return $this->insert($whiteId, $blackId, $daysPerMove * self::DAY_MS, 0, self::CORRESPONDENCE, false);
        });
    }

    /** Refuse au-delà du nombre de parties par correspondance qu'un joueur peut mener de front. */
    public function assertCorrespondenceRoom(string $userId, string $viewerId): void
    {
        if (count($this->activeCorrespondence($userId)) >= self::MAX_CORRESPONDENCE) {
            throw new ApiError(409, 'too_many_games', $userId === $viewerId
                ? 'Tu as déjà ' . self::MAX_CORRESPONDENCE . ' parties par correspondance en cours.'
                : 'Ton ami a déjà ' . self::MAX_CORRESPONDENCE . ' parties par correspondance en cours.');
        }
    }

    /**
     * Parties par correspondance du joueur : celles en cours, puis les dernières terminées.
     *
     * @return list<array<string, mixed>>
     */
    public function correspondence(string $userId): array
    {
        $active = $this->activeCorrespondence($userId);
        $now = $this->clock->nowMs();
        $recent = $this->db->all(
            "SELECT * FROM games WHERE status <> 'active' AND (white_id = ? OR black_id = ?) AND category = ? AND finished_at > ?
             ORDER BY finished_at DESC, id LIMIT " . self::RECENT_COUNT,
            [$userId, $userId, self::CORRESPONDENCE, $now - self::RECENT_MS],
        );

        return array_map(fn (array $game): array => $this->present($game, $userId, $now), [...$active, ...$recent]);
    }

    /** Nombre de parties par correspondance où c'est au joueur de jouer. */
    public function correspondenceTurns(string $userId): int
    {
        return count(array_filter(
            $this->activeCorrespondence($userId),
            fn (array $game): bool => (count(self::moveList($game)) % 2 === 0 ? 'w' : 'b') === $this->colorOf($game, $userId),
        ));
    }

    public function resignCorrespondence(string $userId): void
    {
        foreach ($this->activeCorrespondence($userId) as $game) {
            $this->resign($game['id'], $userId);
        }
    }

    /** @return list<array<string, mixed>> parties en cours, celles dont le délai est dépassé étant closes au passage */
    private function activeCorrespondence(string $userId): array
    {
        $now = $this->clock->nowMs();
        $active = [];
        foreach ($this->db->all(
            "SELECT * FROM games WHERE status = 'active' AND (white_id = ? OR black_id = ?) AND category = ? ORDER BY last_move_at, id",
            [$userId, $userId, self::CORRESPONDENCE],
        ) as $game) {
            if ($this->needsSettling($game, $now)) {
                $this->mutate($game['id'], $userId, static fn () => null);
            } else {
                $active[] = $game;
            }
        }

        return $active;
    }

    private function insert(string $whiteId, string $blackId, int $initialMs, int $incrementMs, string $category, bool $rated): string
    {
        $now = $this->clock->nowMs();
        $id = Ids::random();
        $this->db->run(
            'INSERT INTO games (id, white_id, black_id, initial_ms, increment_ms, category, rated, status, moves, fen,
                white_ms, black_ms, last_move_at, white_rating, black_rating, white_seen_at, black_seen_at, version, created_at)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)',
            [
                $id, $whiteId, $blackId, $initialMs, $incrementMs, $category, $rated ? 1 : 0, 'active', '', Position::START,
                $initialMs, $initialMs, $now,
                (int) round($this->ratings->get($whiteId, $category)['rating']),
                (int) round($this->ratings->get($blackId, $category)['rating']),
                $now, $now, $now,
            ],
        );

        return $id;
    }

    /** Partie en direct du joueur ; les parties par correspondance n'en sont pas. */
    public function activeGameId(string $userId): ?string
    {
        $rows = $this->db->all(
            "SELECT * FROM games WHERE status = 'active' AND (white_id = ? OR black_id = ?) AND category <> ?",
            [$userId, $userId, self::CORRESPONDENCE],
        );
        foreach ($rows as $game) {
            // Une partie dont la pendule est tombée n'est plus « en cours » : on la clôt au passage.
            if ($this->needsSettling($game, $this->clock->nowMs())) {
                $this->mutate($game['id'], $userId, static fn () => null);
                continue;
            }

            return $game['id'];
        }

        return null;
    }

    /**
     * État de la partie. Si `since` vaut la version courante, attend un changement
     * au plus `waitSeconds` secondes (interrogation longue).
     *
     * @return array<string, mixed>
     */
    public function state(string $gameId, string $viewerId, ?int $since = null, int $waitSeconds = 0): array
    {
        $deadline = $this->clock->nowMs() + $waitSeconds * 1000;
        $lastSeen = 0;
        while (true) {
            $game = $this->load($gameId);
            $color = $this->colorOf($game, $viewerId);
            if ($color === null) {
                throw new ApiError(403, 'not_a_player', 'Tu ne participes pas à cette partie.');
            }
            $now = $this->clock->nowMs();
            if ($this->needsSettling($game, $now)) {
                return $this->mutate($gameId, $viewerId, static fn () => null);
            }
            if ($now - $lastSeen > 5000) {
                $column = $color === 'w' ? 'white_seen_at' : 'black_seen_at';
                $this->db->run("UPDATE games SET $column = ? WHERE id = ?", [$now, $gameId]);
                $game[$column] = $now;
                $lastSeen = $now;
            }
            if ($since === null || (int) $game['version'] !== $since || $now >= $deadline) {
                return $this->present($game, $viewerId, $now);
            }
            usleep(250_000);
        }
    }

    /** @return array<string, mixed> */
    public function move(string $gameId, string $userId, string $uci, ?int $ply): array
    {
        if (!preg_match('/^[a-h][1-8][a-h][1-8][qrbn]?$/', $uci)) {
            throw new ApiError(422, 'illegal_move', 'Coup invalide.');
        }

        $played = false;
        $state = $this->mutate($gameId, $userId, function (array &$game, string $color, int $now) use ($uci, $ply, &$played): void {
            $moves = self::moveList($game);
            $count = count($moves);
            // Un coup renvoyé après une coupure réseau ne doit pas être joué deux fois.
            if ($ply !== null && $ply < $count) {
                if ($moves[$ply] === $uci && ($ply % 2 === 0 ? 'w' : 'b') === $color) {
                    return;
                }
                throw new ApiError(409, 'stale_move', 'La position a changé.');
            }
            $this->assertActive($game);
            if (($count % 2 === 0 ? 'w' : 'b') !== $color) {
                throw new ApiError(409, 'not_your_turn', "Ce n'est pas ton tour.");
            }
            $position = Position::fromFen($game['fen']);
            if (!in_array($uci, $position->legalMoves(), true)) {
                throw new ApiError(422, 'illegal_move', 'Coup illégal.');
            }

            // La pendule ne tourne qu'une fois le premier coup de chaque camp joué.
            if ($count >= 2 && !self::isCorrespondence($game)) {
                $column = $color === 'w' ? 'white_ms' : 'black_ms';
                $game[$column] = (int) $game[$column] - ($now - (int) $game['last_move_at']) + (int) $game['increment_ms'];
            }
            $game['last_move_at'] = $now;
            $next = $position->applyUci($uci);
            $moves[] = $uci;
            $game['moves'] = implode(' ', $moves);
            $game['fen'] = $next->toFen();
            if ($game['draw_offer_by'] !== null && $game['draw_offer_by'] !== $color) {
                $game['draw_offer_by'] = null;
            }

            $mover = $color === 'w' ? '1-0' : '0-1';
            if ($next->legalMoves() === []) {
                $next->inCheck()
                    ? $this->finish($game, $mover, 'checkmate', $now)
                    : $this->finish($game, '1/2-1/2', 'stalemate', $now);
            } elseif ($next->insufficientMaterial()) {
                $this->finish($game, '1/2-1/2', 'insufficient_material', $now);
            } elseif ($next->halfmove >= 100) {
                $this->finish($game, '1/2-1/2', 'fifty_moves', $now);
            } elseif (self::repetitions($moves) >= 3) {
                $this->finish($game, '1/2-1/2', 'repetition', $now);
            }
            $played = true;
        });
        if ($played && $state['status'] === 'active') {
            $opponent = $state['white']['id'] === $userId ? $state['black']['id'] : $state['white']['id'];
            $this->push?->queue($opponent, $userId, 'your_turn', ['gameId' => $gameId], awayMs: $state['daysPerMove'] === null ? null : self::CORRESPONDENCE_AWAY_MS);
        }

        return $state;
    }

    /** @return array<string, mixed> */
    public function resign(string $gameId, string $userId): array
    {
        return $this->mutate($gameId, $userId, function (array &$game, string $color, int $now): void {
            $this->assertActive($game);
            if (count(self::moveList($game)) < 2 && $this->tournamentId($game['id']) === null) {
                $this->finish($game, null, 'aborted', $now);

                return;
            }
            $this->finish($game, $color === 'w' ? '0-1' : '1-0', 'resignation', $now);
        });
    }

    /** @return array<string, mixed> */
    public function offerDraw(string $gameId, string $userId): array
    {
        return $this->mutate($gameId, $userId, function (array &$game, string $color, int $now): void {
            $this->assertActive($game);
            if (count(self::moveList($game)) < 2) {
                throw new ApiError(409, 'too_early', 'La partie vient de commencer.');
            }
            if ($game['draw_offer_by'] !== null && $game['draw_offer_by'] !== $color) {
                $this->finish($game, '1/2-1/2', 'agreement', $now);

                return;
            }
            $game['draw_offer_by'] = $color;
        });
    }

    /** @return array<string, mixed> */
    public function answerDraw(string $gameId, string $userId, bool $accept): array
    {
        return $this->mutate($gameId, $userId, function (array &$game, string $color, int $now) use ($accept): void {
            $this->assertActive($game);
            if ($game['draw_offer_by'] === null || $game['draw_offer_by'] === $color) {
                throw new ApiError(409, 'no_draw_offer', 'Aucune proposition de nulle à traiter.');
            }
            if ($accept) {
                $this->finish($game, '1/2-1/2', 'agreement', $now);
            } else {
                $game['draw_offer_by'] = null;
            }
        });
    }

    /**
     * Revanche : la première demande est une proposition, la seconde (de l'adversaire) crée la partie,
     * couleurs inversées, mêmes cadence et type.
     *
     * @return array<string, mixed>
     */
    public function rematch(string $gameId, string $userId): array
    {
        return $this->mutate($gameId, $userId, function (array &$game, string $color) : void {
            if ($game['status'] === 'active') {
                throw new ApiError(409, 'game_not_over', "La partie n'est pas terminée.");
            }
            if ($this->tournamentId($game['id']) !== null) {
                throw new ApiError(409, 'tournament_game', 'Pas de revanche en tournoi.');
            }
            if (self::isCorrespondence($game)) {
                throw new ApiError(409, 'correspondence_game', 'Propose une nouvelle partie par correspondance à ton ami.');
            }
            if ($game['next_game_id'] !== null || $game['rematch_offer_by'] === $color) {
                return;
            }
            if ($game['rematch_offer_by'] === null) {
                $game['rematch_offer_by'] = $color;

                return;
            }
            $game['next_game_id'] = $this->create(
                $game['black_id'], $game['white_id'], (int) $game['initial_ms'], (int) $game['increment_ms'], (bool) $game['rated'],
            );
            $game['rematch_offer_by'] = null;
        });
    }

    /** @return list<array<string, mixed>> parties terminées du joueur, les plus récentes d'abord */
    public function history(string $userId, int $limit = 30): array
    {
        $rows = $this->db->all(
            "SELECT * FROM games WHERE status = 'finished' AND (white_id = ? OR black_id = ?)
             ORDER BY finished_at DESC LIMIT " . max(1, min(100, $limit)),
            [$userId, $userId],
        );
        $now = $this->clock->nowMs();

        return array_map(fn (array $game): array => $this->present($game, $userId, $now), $rows);
    }

    /**
     * Issue d'une partie pour le tournoi, pendule réglée au passage.
     *
     * @return array{status: string, result: ?string}
     */
    public function outcome(string $gameId): array
    {
        $game = $this->load($gameId);
        if ($this->needsSettling($game, $this->clock->nowMs())) {
            $this->mutate($gameId, $game['white_id'], static fn () => null);
            $game = $this->load($gameId);
        }

        return ['status' => $game['status'], 'result' => $game['result']];
    }

    public function tournamentId(string $gameId): ?string
    {
        $row = $this->db->one('SELECT tournament_id FROM tournament_pairings WHERE game_id = ?', [$gameId]);

        return $row['tournament_id'] ?? null;
    }

    // --- Mécanique interne ---

    /**
     * Charge la partie sous verrou, règle la pendule, applique le changement et enregistre.
     *
     * @param callable(array<string, mixed>&, string, int): void $change
     * @return array<string, mixed>
     */
    private function mutate(string $gameId, string $userId, callable $change): array
    {
        return $this->db->transaction(function () use ($gameId, $userId, $change): array {
            $game = $this->load($gameId, lock: true);
            $color = $this->colorOf($game, $userId);
            if ($color === null) {
                throw new ApiError(403, 'not_a_player', 'Tu ne participes pas à cette partie.');
            }
            $now = $this->clock->nowMs();
            $before = $game;
            $this->settle($game, $now);
            // Si un délai vient de clore la partie, on enregistre cette fin sans appliquer la demande.
            if ($game === $before) {
                $change($game, $color, $now);
            }
            if ($game !== $before) {
                $game['version'] = (int) $game['version'] + 1;
                $this->save($game);
            }

            return $this->present($game, $userId, $now);
        });
    }

    /** @param array<string, mixed> $game */
    private function needsSettling(array $game, int $now): bool
    {
        if ($game['status'] !== 'active') {
            return false;
        }
        $elapsed = $now - (int) $game['last_move_at'];
        if (self::isCorrespondence($game)) {
            return $elapsed >= (int) $game['initial_ms'];
        }
        $count = count(self::moveList($game));
        if ($count < 2) {
            return $elapsed > self::START_TIMEOUT_MS;
        }

        return (int) $game[$count % 2 === 0 ? 'white_ms' : 'black_ms'] - $elapsed <= 0;
    }

    /**
     * Clôt la partie si un délai est dépassé : premier coup non joué, ou chute du drapeau.
     *
     * @param array<string, mixed> $game
     */
    private function settle(array &$game, int $now): void
    {
        if (!$this->needsSettling($game, $now)) {
            return;
        }
        $count = count(self::moveList($game));
        if ($count < 2) {
            if ($this->tournamentId($game['id']) === null) {
                $this->finish($game, null, 'aborted', $now);
            } else {
                // En tournoi une partie n'est jamais annulée : le joueur absent perd par forfait.
                $this->finish($game, $count === 0 ? '0-1' : '1-0', 'forfeit', $now);
            }

            return;
        }
        $loser = $count % 2 === 0 ? 'w' : 'b';
        $winner = $loser === 'w' ? 'b' : 'w';
        $game[$loser === 'w' ? 'white_ms' : 'black_ms'] = 0;
        // Pas de gain au temps sans matériel pour mater (approximation documentée).
        if (Position::fromFen($game['fen'])->canMate($winner)) {
            $this->finish($game, $winner === 'w' ? '1-0' : '0-1', 'timeout', $now);
        } else {
            $this->finish($game, '1/2-1/2', 'timeout_insufficient_material', $now);
        }
    }

    /** @param array<string, mixed> $game */
    private function finish(array &$game, ?string $result, string $reason, int $now): void
    {
        $game['status'] = $result === null ? 'aborted' : 'finished';
        $game['result'] = $result;
        $game['reason'] = $reason;
        $game['finished_at'] = $now;
        $game['draw_offer_by'] = null;
        if ($result !== null && (int) $game['rated'] === 1) {
            [$game['white_rating_after'], $game['black_rating_after']] =
                $this->ratings->applyResult($game['white_id'], $game['black_id'], $game['category'], $result);
        }
    }

    /** @param array<string, mixed> $game */
    private static function isCorrespondence(array $game): bool
    {
        return $game['category'] === self::CORRESPONDENCE;
    }

    /** @param array<string, mixed> $game */
    private function assertActive(array $game): void
    {
        if ($game['status'] !== 'active') {
            throw new ApiError(409, 'game_over', 'La partie est terminée.');
        }
    }

    /** @return array<string, mixed> */
    private function load(string $gameId, bool $lock = false): array
    {
        $game = $this->db->one('SELECT * FROM games WHERE id = ?' . ($lock ? $this->db->forUpdate() : ''), [$gameId]);
        if ($game === null) {
            throw new ApiError(404, 'game_not_found', 'Partie introuvable.');
        }

        return $game;
    }

    /** @param array<string, mixed> $game */
    private function save(array $game): void
    {
        $columns = ['status', 'result', 'reason', 'moves', 'fen', 'white_ms', 'black_ms', 'last_move_at', 'draw_offer_by',
            'rematch_offer_by', 'next_game_id', 'white_rating_after', 'black_rating_after', 'version', 'finished_at'];
        $this->db->run(
            'UPDATE games SET ' . implode(', ', array_map(static fn (string $c): string => "$c = ?", $columns)) . ' WHERE id = ?',
            [...array_map(static fn (string $c): mixed => $game[$c], $columns), $game['id']],
        );
    }

    /** @param array<string, mixed> $game */
    private function colorOf(array $game, string $userId): ?string
    {
        return match ($userId) {
            $game['white_id'] => 'w',
            $game['black_id'] => 'b',
            default => null,
        };
    }

    /**
     * @param array<string, mixed> $game
     * @return list<string>
     */
    private static function moveList(array $game): array
    {
        return $game['moves'] === '' ? [] : explode(' ', $game['moves']);
    }

    /**
     * Nombre d'apparitions de la position finale dans la partie.
     *
     * @param list<string> $moves
     */
    private static function repetitions(array $moves): int
    {
        $position = Position::start();
        $counts = [$position->repetitionKey() => 1];
        foreach ($moves as $move) {
            $position = $position->applyUci($move);
            $key = $position->repetitionKey();
            $counts[$key] = ($counts[$key] ?? 0) + 1;
        }

        return $counts[$position->repetitionKey()];
    }

    /**
     * @param array<string, mixed> $game
     * @return array<string, mixed>
     */
    private function present(array $game, string $viewerId, int $now): array
    {
        $moves = self::moveList($game);
        $count = count($moves);
        $whiteMs = (int) $game['white_ms'];
        $blackMs = (int) $game['black_ms'];
        $running = null;
        $correspondence = self::isCorrespondence($game);
        if ($game['status'] === 'active' && ($count >= 2 || $correspondence)) {
            $running = $count % 2 === 0 ? 'w' : 'b';
            $elapsed = $now - (int) $game['last_move_at'];
            if ($running === 'w') {
                $whiteMs = max(0, $whiteMs - $elapsed);
            } else {
                $blackMs = max(0, $blackMs - $elapsed);
            }
        }
        $you = $this->colorOf($game, $viewerId);
        $opponentSeen = (int) $game[$you === 'w' ? 'black_seen_at' : 'white_seen_at'];

        return [
            'id' => $game['id'],
            'white' => $this->player($game['white_id'], (int) $game['white_rating'], $game['white_rating_after']),
            'black' => $this->player($game['black_id'], (int) $game['black_rating'], $game['black_rating_after']),
            'you' => $you,
            'initialMs' => (int) $game['initial_ms'],
            'incrementMs' => (int) $game['increment_ms'],
            'daysPerMove' => $correspondence ? intdiv((int) $game['initial_ms'], self::DAY_MS) : null,
            'category' => $game['category'],
            'rated' => (int) $game['rated'] === 1,
            'status' => $game['status'],
            'result' => $game['result'],
            'reason' => $game['reason'],
            'moves' => $moves,
            'fen' => $game['fen'],
            'whiteMs' => $whiteMs,
            'blackMs' => $blackMs,
            'running' => $running,
            'startDeadlineMs' => $game['status'] === 'active' && $count < 2 && !$correspondence
                ? max(0, self::START_TIMEOUT_MS - ($now - (int) $game['last_move_at'])) : null,
            'drawOfferBy' => $game['draw_offer_by'],
            'rematchOfferBy' => $game['rematch_offer_by'],
            'nextGameId' => $game['next_game_id'],
            'tournamentId' => $this->tournamentId($game['id']),
            'opponentOnline' => $now - $opponentSeen < self::PRESENCE_MS,
            'version' => (int) $game['version'],
            'createdAt' => (int) $game['created_at'],
            'finishedAt' => $game['finished_at'] === null ? null : (int) $game['finished_at'],
        ];
    }

    /** @return array<string, mixed> */
    private function player(string $userId, int $rating, mixed $ratingAfter): array
    {
        $user = $this->db->one('SELECT username, avatar FROM users WHERE id = ?', [$userId]);

        return [
            'id' => $userId,
            'username' => $user['username'] ?? '?',
            'avatar' => $user['avatar'] ?? 'person.fill',
            'rating' => $rating,
            'ratingAfter' => $ratingAfter === null ? null : (int) $ratingAfter,
        ];
    }
}
