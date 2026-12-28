<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;

/**
 * Tournois toutes rondes (chacun rencontre chacun une fois), de 3 à 8 joueurs, parties amicales.
 * Il n'y a pas de tâche de fond : l'état avance quand un participant consulte le tournoi.
 */
final class TournamentService
{
    public const MIN_PLAYERS = 3;
    public const MAX_PLAYERS = 8;

    public function __construct(private Database $db, private Clock $clock, private GameService $games)
    {
    }

    /** @return array<string, mixed> */
    public function create(string $userId, string $name, int $initialMs, int $incrementMs, int $maxPlayers): array
    {
        $name = trim((string) preg_replace('/\s+/u', ' ', $name));
        if (mb_strlen($name) < 3 || mb_strlen($name) > 40 || preg_match('/[\x00-\x1F\x7F]/u', $name)) {
            throw new ApiError(422, 'invalid_name', 'Le nom du tournoi doit contenir 3 à 40 caractères.');
        }
        MatchmakingService::assertTimeControl($initialMs, $incrementMs);
        if ($maxPlayers < self::MIN_PLAYERS || $maxPlayers > self::MAX_PLAYERS) {
            throw new ApiError(422, 'invalid_size', 'Un tournoi réunit de 3 à 8 joueurs.');
        }
        if ($this->db->one("SELECT id FROM tournaments WHERE creator_id = ? AND status = 'open'", [$userId]) !== null) {
            throw new ApiError(409, 'tournament_exists', 'Tu as déjà un tournoi ouvert aux inscriptions.');
        }
        $id = Ids::random();
        $now = $this->clock->nowMs();
        $this->db->transaction(function () use ($id, $userId, $name, $initialMs, $incrementMs, $maxPlayers, $now): void {
            $this->db->run(
                "INSERT INTO tournaments (id, name, creator_id, initial_ms, increment_ms, max_players, status, created_at)
                 VALUES (?, ?, ?, ?, ?, ?, 'open', ?)",
                [$id, $name, $userId, $initialMs, $incrementMs, $maxPlayers, $now],
            );
            $this->db->run('INSERT INTO tournament_players (tournament_id, user_id, joined_at) VALUES (?, ?, ?)', [$id, $userId, $now]);
        });

        return $this->show($userId, $id);
    }

    /** @return array<string, mixed> tournois ouverts, puis ceux du joueur (en cours et récents) */
    public function index(string $userId): array
    {
        $open = $this->db->all("SELECT * FROM tournaments WHERE status = 'open' ORDER BY created_at DESC LIMIT 30");
        $mine = $this->db->all(
            "SELECT t.* FROM tournaments t JOIN tournament_players p ON p.tournament_id = t.id
             WHERE p.user_id = ? AND t.status <> 'open' ORDER BY t.created_at DESC LIMIT 20",
            [$userId],
        );
        foreach ($mine as $tournament) {
            if ($tournament['status'] === 'running') {
                $this->advance($tournament['id']);
            }
        }
        $summaries = fn (array $rows): array => array_map(
            fn (array $row): array => $this->summary($this->load($row['id']), $userId),
            $rows,
        );

        return ['open' => $summaries($open), 'mine' => $summaries($mine)];
    }

    /** @return array<string, mixed> */
    public function show(string $userId, string $id): array
    {
        $this->advance($id);
        $tournament = $this->load($id);
        $players = $this->players($id);
        $pairings = $this->db->all('SELECT * FROM tournament_pairings WHERE tournament_id = ? ORDER BY round_no, board_no', [$id]);

        $names = [];
        foreach ($players as $player) {
            $names[$player['user_id']] = ['id' => $player['user_id'], 'username' => $player['username'], 'avatar' => $player['avatar']];
        }
        $rounds = [];
        $myGameId = null;
        foreach ($pairings as $pairing) {
            $rounds[(int) $pairing['round_no']][] = [
                'board' => (int) $pairing['board_no'],
                'white' => $pairing['white_id'] === null ? null : $names[$pairing['white_id']] ?? null,
                'black' => $pairing['black_id'] === null ? null : $names[$pairing['black_id']] ?? null,
                'result' => $pairing['result'],
                'gameId' => $pairing['game_id'],
            ];
            if ($pairing['result'] === null && $pairing['game_id'] !== null
                && ($pairing['white_id'] === $userId || $pairing['black_id'] === $userId)) {
                $myGameId = $pairing['game_id'];
            }
        }
        $roundList = [];
        foreach ($rounds as $number => $list) {
            $roundList[] = ['round' => $number, 'pairings' => $list];
        }

        return ['tournament' => $this->summary($tournament, $userId) + [
            'standings' => self::standings($players, $pairings, $names),
            'schedule' => $roundList,
            'myGameId' => $myGameId,
        ]];
    }

    /** @return array<string, mixed> */
    public function join(string $userId, string $id): array
    {
        $this->db->transaction(function () use ($userId, $id): void {
            $tournament = $this->load($id, lock: true);
            if ($tournament['status'] !== 'open') {
                throw new ApiError(409, 'tournament_closed', 'Les inscriptions sont closes.');
            }
            $players = $this->players($id);
            if (in_array($userId, array_column($players, 'user_id'), true)) {
                return;
            }
            if (count($players) >= (int) $tournament['max_players']) {
                throw new ApiError(409, 'tournament_full', 'Le tournoi est complet.');
            }
            $this->db->run('INSERT INTO tournament_players (tournament_id, user_id, joined_at) VALUES (?, ?, ?)', [$id, $userId, $this->clock->nowMs()]);
        });

        return $this->show($userId, $id);
    }

    /** Quitte un tournoi avant son lancement ; si l'organisateur part, le tournoi est supprimé. */
    public function leave(string $userId, string $id): void
    {
        $this->db->transaction(function () use ($userId, $id): void {
            $tournament = $this->load($id, lock: true);
            if ($tournament['status'] !== 'open') {
                throw new ApiError(409, 'tournament_started', 'Le tournoi a commencé : on ne peut plus le quitter.');
            }
            if ($tournament['creator_id'] === $userId) {
                $this->db->run('DELETE FROM tournament_players WHERE tournament_id = ?', [$id]);
                $this->db->run('DELETE FROM tournaments WHERE id = ?', [$id]);

                return;
            }
            $this->db->run('DELETE FROM tournament_players WHERE tournament_id = ? AND user_id = ?', [$id, $userId]);
        });
    }

    /** @return array<string, mixed> */
    public function start(string $userId, string $id): array
    {
        $this->db->transaction(function () use ($userId, $id): void {
            $tournament = $this->load($id, lock: true);
            if ($tournament['creator_id'] !== $userId) {
                throw new ApiError(403, 'not_organizer', 'Seul l\'organisateur peut lancer le tournoi.');
            }
            if ($tournament['status'] !== 'open') {
                throw new ApiError(409, 'tournament_started', 'Le tournoi a déjà commencé.');
            }
            $players = array_column($this->players($id), 'user_id');
            $count = count($players);
            if ($count < self::MIN_PLAYERS) {
                throw new ApiError(409, 'not_enough_players', 'Il faut au moins 3 joueurs pour lancer le tournoi.');
            }
            shuffle($players);
            foreach ($players as $seed => $playerId) {
                $this->db->run('UPDATE tournament_players SET seed = ? WHERE tournament_id = ? AND user_id = ?', [$seed, $id, $playerId]);
            }
            $rounds = $count % 2 === 0 ? $count - 1 : $count;
            $this->db->run(
                "UPDATE tournaments SET status = 'running', round_no = 1, rounds = ?, started_at = ? WHERE id = ?",
                [$rounds, $this->clock->nowMs(), $id],
            );
            $this->createRound($this->load($id), 1);
        });

        return $this->show($userId, $id);
    }

    /** Retire un compte supprimé des tournois non commencés. */
    public function purgeUser(string $userId): void
    {
        foreach ($this->db->all(
            "SELECT t.id FROM tournaments t JOIN tournament_players p ON p.tournament_id = t.id WHERE p.user_id = ? AND t.status = 'open'",
            [$userId],
        ) as $row) {
            $this->leave($userId, $row['id']);
        }
    }

    /**
     * Appariements d'une ronde par la méthode du cercle (tables de Berger).
     *
     * @param list<string> $players joueurs dans l'ordre des têtes de série
     * @return list<array{0: ?string, 1: ?string}> couples [blancs, noirs] ; un côté nul = exempt
     */
    public static function roundPairs(array $players, int $round): array
    {
        $list = $players;
        if (count($list) % 2 === 1) {
            $list[] = null;
        }
        $n = count($list);
        $others = array_slice($list, 1);
        $shift = ($round - 1) % ($n - 1);
        $rotated = array_merge(array_slice($others, $n - 1 - $shift), array_slice($others, 0, $n - 1 - $shift));
        $circle = array_merge([$list[0]], $rotated);
        $pairs = [];
        for ($i = 0; $i < $n / 2; $i++) {
            $a = $circle[$i];
            $b = $circle[$n - 1 - $i];
            $firstWhite = $i === 0 ? $round % 2 === 1 : $i % 2 === 1;
            $pairs[] = $firstWhite ? [$a, $b] : [$b, $a];
        }

        return $pairs;
    }

    // --- Mécanique interne ---

    /** Enregistre les parties terminées, lance la ronde suivante ou clôt le tournoi. */
    private function advance(string $id): void
    {
        $this->db->transaction(function () use ($id): void {
            $tournament = $this->load($id, lock: true);
            while ($tournament['status'] === 'running') {
                $round = (int) $tournament['round_no'];
                $pending = 0;
                foreach ($this->db->all(
                    'SELECT * FROM tournament_pairings WHERE tournament_id = ? AND round_no = ? AND result IS NULL',
                    [$id, $round],
                ) as $pairing) {
                    $outcome = $this->games->outcome((string) $pairing['game_id']);
                    if ($outcome['status'] === 'active') {
                        $pending++;
                        continue;
                    }
                    $this->db->run(
                        'UPDATE tournament_pairings SET result = ? WHERE tournament_id = ? AND round_no = ? AND board_no = ?',
                        [$outcome['result'] ?? '0-0', $id, $round, $pairing['board_no']],
                    );
                }
                if ($pending > 0) {
                    return;
                }
                if ($round >= (int) $tournament['rounds']) {
                    $this->db->run("UPDATE tournaments SET status = 'finished', finished_at = ? WHERE id = ?", [$this->clock->nowMs(), $id]);

                    return;
                }
                $this->db->run('UPDATE tournaments SET round_no = ? WHERE id = ?', [$round + 1, $id]);
                $tournament = $this->load($id);
                $this->createRound($tournament, $round + 1);
            }
        });
    }

    /** @param array<string, mixed> $tournament */
    private function createRound(array $tournament, int $round): void
    {
        $players = array_column($this->players($tournament['id']), 'user_id');
        foreach (self::roundPairs($players, $round) as $board => [$white, $black]) {
            $gameId = null;
            $result = null;
            if ($white === null || $black === null) {
                $result = 'bye';
            } else {
                // Un joueur déjà pris par une autre partie perd par forfait.
                $whiteBusy = $this->games->activeGameId($white) !== null;
                $blackBusy = $this->games->activeGameId($black) !== null;
                if ($whiteBusy || $blackBusy) {
                    $result = $whiteBusy && $blackBusy ? '0-0' : ($whiteBusy ? '0-1' : '1-0');
                } else {
                    $gameId = $this->games->create($white, $black, (int) $tournament['initial_ms'], (int) $tournament['increment_ms'], false);
                }
            }
            $this->db->run(
                'INSERT INTO tournament_pairings (tournament_id, round_no, board_no, white_id, black_id, game_id, result) VALUES (?, ?, ?, ?, ?, ?, ?)',
                [$tournament['id'], $round, $board + 1, $white, $black, $gameId, $result],
            );
        }
    }

    /**
     * Classement : points, puis Sonneborn-Berger, puis ordre du tirage.
     *
     * @param list<array<string, mixed>> $players
     * @param list<array<string, mixed>> $pairings
     * @param array<string, array<string, mixed>> $names
     * @return list<array<string, mixed>>
     */
    private static function standings(array $players, array $pairings, array $names): array
    {
        $points = $played = [];
        foreach ($players as $player) {
            $points[$player['user_id']] = 0.0;
            $played[$player['user_id']] = 0;
        }
        $score = static fn (?string $result): ?array => match ($result) {
            '1-0' => [1.0, 0.0],
            '0-1' => [0.0, 1.0],
            '1/2-1/2' => [0.5, 0.5],
            '0-0' => [0.0, 0.0],
            default => null,
        };
        foreach ($pairings as $pairing) {
            if ($pairing['result'] === 'bye') {
                $points[$pairing['white_id'] ?? $pairing['black_id']] += 1.0;
                continue;
            }
            $pair = $score($pairing['result']);
            if ($pair === null) {
                continue;
            }
            $points[$pairing['white_id']] += $pair[0];
            $points[$pairing['black_id']] += $pair[1];
            $played[$pairing['white_id']]++;
            $played[$pairing['black_id']]++;
        }
        $tieBreak = array_fill_keys(array_keys($points), 0.0);
        foreach ($pairings as $pairing) {
            $pair = $score($pairing['result']);
            if ($pair === null) {
                continue;
            }
            $tieBreak[$pairing['white_id']] += $pair[0] * $points[$pairing['black_id']];
            $tieBreak[$pairing['black_id']] += $pair[1] * $points[$pairing['white_id']];
        }
        $rows = [];
        foreach ($players as $player) {
            $id = $player['user_id'];
            $rows[] = ['user' => $names[$id], 'points' => $points[$id], 'played' => $played[$id], 'tieBreak' => $tieBreak[$id], 'seed' => (int) $player['seed']];
        }
        usort($rows, static fn (array $a, array $b): int => [$b['points'], $b['tieBreak'], $a['seed']] <=> [$a['points'], $a['tieBreak'], $b['seed']]);
        $rank = 0;
        $previous = null;
        foreach ($rows as $i => &$row) {
            $key = [$row['points'], $row['tieBreak']];
            if ($key !== $previous) {
                $rank = $i + 1;
                $previous = $key;
            }
            $row['rank'] = $rank;
            unset($row['seed']);
        }

        return $rows;
    }

    /** @return list<array<string, mixed>> */
    private function players(string $id): array
    {
        return $this->db->all(
            'SELECT p.user_id, p.seed, u.username, u.avatar FROM tournament_players p JOIN users u ON u.id = p.user_id
             WHERE p.tournament_id = ? ORDER BY p.seed, p.joined_at, p.user_id',
            [$id],
        );
    }

    /** @return array<string, mixed> */
    private function load(string $id, bool $lock = false): array
    {
        $tournament = $this->db->one('SELECT * FROM tournaments WHERE id = ?' . ($lock ? $this->db->forUpdate() : ''), [$id]);
        if ($tournament === null) {
            throw new ApiError(404, 'tournament_not_found', 'Tournoi introuvable.');
        }

        return $tournament;
    }

    /**
     * @param array<string, mixed> $tournament
     * @return array<string, mixed>
     */
    private function summary(array $tournament, string $viewerId): array
    {
        $players = $this->players($tournament['id']);
        $creator = $this->db->one('SELECT username FROM users WHERE id = ?', [$tournament['creator_id']]);

        return [
            'id' => $tournament['id'],
            'name' => $tournament['name'],
            'organizer' => ['id' => $tournament['creator_id'], 'username' => $creator['username'] ?? '?'],
            'initialMs' => (int) $tournament['initial_ms'],
            'incrementMs' => (int) $tournament['increment_ms'],
            'maxPlayers' => (int) $tournament['max_players'],
            'playerCount' => count($players),
            'status' => $tournament['status'],
            'round' => (int) $tournament['round_no'],
            'rounds' => (int) $tournament['rounds'],
            'joined' => in_array($viewerId, array_column($players, 'user_id'), true),
            'isOrganizer' => $tournament['creator_id'] === $viewerId,
            'createdAt' => (int) $tournament['created_at'],
        ];
    }
}
