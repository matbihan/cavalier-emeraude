<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use PDOException;

/**
 * Progression du joueur (problèmes, leçons, missions, succès, historique), commune à ses appareils.
 * Le contrat et les règles de fusion sont décrits dans docs/SYNCHRONISATION.md.
 *
 * La fusion est faite ici, sous verrou, et elle est idempotente : renvoyer deux fois la même chose ne change rien.
 * Les ensembles s'unissent, les compteurs sont tenus par appareil, une partie supprimée le reste.
 */
final class ProgressService
{
    /** Parties envoyées ou reçues par échange. */
    public const PAGE = 50;
    public const MAX_GAMES = 5000;
    private const MAX_DELETIONS = 500;
    private const MAX_IDS = 5000;
    private const MAX_DEVICES = 200;
    private const MISSIONS = ['playGame', 'winGame', 'solvePuzzles', 'firstTryPuzzles', 'completeLesson', 'analyseGame'];
    private const WIN_REASONS = ['checkmate', 'resignation', 'timeout'];
    private const DRAW_REASONS = ['stalemate', 'insufficientMaterial', 'fivefoldRepetition', 'seventyFiveMoves', 'threefoldRepetition', 'fiftyMoves', 'agreement', 'timeoutVersusInsufficientMaterial'];
    private const ASSISTS = ['hints', 'undo', 'threats', 'explanations'];
    private const ID = '/^[A-Za-z0-9_.:-]{1,64}$/';
    private const KEY = '/^(online-[a-z0-9]{1,32}|[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12})$/';
    /** 1er janvier 2026, jour zéro des missions (UTC). */
    private const DAY_ZERO_MS = 1_767_225_600_000;

    public function __construct(private Database $db, private Clock $clock)
    {
    }

    /**
     * Fusionne ce qu'envoie un appareil et lui rend ce qui lui manque.
     *
     * @param array<string, mixed> $body
     * @return array<string, mixed>
     */
    public function sync(string $userId, array $body): array
    {
        $device = is_string($body['device'] ?? null) ? $body['device'] : '';
        if (preg_match('/^[A-Za-z0-9-]{8,40}$/', $device) !== 1) {
            throw new ApiError(422, 'invalid_device', 'Appareil inconnu.');
        }
        $day = $this->int($body['day'] ?? null, -2000, 40_000) ?? throw new ApiError(422, 'invalid_day', 'Jour invalide.');
        $since = max(0, $this->int($body['since'] ?? null, 0, PHP_INT_MAX) ?? 0);
        $games = $this->list($body['games'] ?? null, self::PAGE, 'games');
        $deleted = $this->list($body['deleted'] ?? null, self::MAX_DELETIONS, 'deleted');
        $this->ensureRow($userId);

        return $this->db->transaction(function () use ($userId, $body, $device, $day, $since, $games, $deleted): array {
            $row = $this->db->one('SELECT revision, data FROM progress WHERE user_id = ?' . $this->db->forUpdate(), [$userId]);
            $revision = (int) $row['revision'];
            $before = (string) $row['data'];
            $data = $this->merge((array) json_decode($before, true), $body, $device, $day);
            $accepted = [];
            $rejected = [];

            // Les suppressions passent d'abord : une partie supprimée ne revient pas, même renvoyée par un autre appareil.
            foreach ($deleted as $key) {
                if (is_string($key) && preg_match(self::KEY, $key) === 1) {
                    $changed = $this->db->run(
                        'UPDATE progress_games SET deleted = 1, data = NULL, revision = ? WHERE user_id = ? AND game_key = ? AND deleted = 0',
                        [$revision + 1, $userId, $key],
                    )->rowCount();
                    $revision += $changed;
                }
            }
            $count = (int) $this->db->one('SELECT COUNT(*) AS n FROM progress_games WHERE user_id = ?', [$userId])['n'];
            foreach ($games as $raw) {
                $key = is_array($raw) && is_string($raw['key'] ?? null) ? $raw['key'] : '';
                if (preg_match(self::KEY, $key) !== 1) {
                    continue;
                }
                $known = $this->db->one('SELECT deleted FROM progress_games WHERE user_id = ? AND game_key = ?', [$userId, $key]);
                if ($known !== null) {
                    // Déjà connue ou supprimée : une partie terminée ne change plus.
                    if ((int) $known['deleted'] === 0) {
                        $accepted[$key] = true;
                    }
                    continue;
                }
                $game = $this->game($raw);
                if ($game === null || $count >= self::MAX_GAMES) {
                    $rejected[] = $key;
                    continue;
                }
                $this->db->run(
                    'INSERT INTO progress_games (user_id, game_key, revision, deleted, data) VALUES (?, ?, ?, 0, ?)',
                    [$userId, $key, ++$revision, self::encode($game)],
                );
                $accepted[$key] = true;
                $count++;
            }

            $after = self::encode($data);
            if ($after !== $before || $revision !== (int) $row['revision']) {
                $this->db->run('UPDATE progress SET revision = ?, data = ?, updated_at = ? WHERE user_id = ?', [$revision, $after, $this->clock->nowMs(), $userId]);
            }

            return $this->answer($userId, $data, $device, $day, $since, $revision, $accepted) + ['rejected' => $rejected];
        });
    }

    public function purgeUser(string $userId): void
    {
        $this->db->run('DELETE FROM progress_games WHERE user_id = ?', [$userId]);
        $this->db->run('DELETE FROM progress WHERE user_id = ?', [$userId]);
    }

    /**
     * @param array<string, mixed> $data
     * @param array<string, true> $accepted parties que l'appareil vient d'envoyer, inutiles à lui rendre
     * @return array<string, mixed>
     */
    private function answer(string $userId, array $data, string $device, int $day, int $since, int $revision, array $accepted): array
    {
        // Curseur inconnu (base restaurée) : tout est rendu depuis le début.
        $since = $since > $revision ? 0 : $since;
        $rows = $this->db->all(
            'SELECT game_key, revision, deleted, data FROM progress_games WHERE user_id = ? AND revision > ? ORDER BY revision LIMIT ' . (self::PAGE + 1),
            [$userId, $since],
        );
        $more = count($rows) > self::PAGE;
        $rows = array_slice($rows, 0, self::PAGE);
        $games = [];
        $deleted = [];
        foreach ($rows as $row) {
            if ((int) $row['deleted'] === 1) {
                $deleted[] = $row['game_key'];
            } elseif (!isset($accepted[$row['game_key']])) {
                $games[] = json_decode((string) $row['data'], true);
            }
        }

        $others = [];
        foreach ($data['days'][$day] ?? [] as $id => $counters) {
            foreach ((string) $id === $device ? [] : $counters as $kind => $value) {
                $others[$kind] = ($others[$kind] ?? 0) + $value;
            }
        }
        $analyses = $data['analyses'];
        unset($analyses[$device]);

        return [
            'revision' => $more ? (int) end($rows)['revision'] : $revision,
            'more' => $more,
            'training' => [
                'solved' => $data['solved'], 'solvedFirstTry' => $data['solvedFirstTry'], 'completedLessons' => $data['completedLessons'],
                'level' => $data['level'], 'streak' => $data['streak'], 'levelAt' => $data['levelAt'],
            ],
            'engagement' => [
                'perfectDays' => $data['perfectDays'], 'tournaments' => $data['tournaments'], 'unlocked' => (object) $data['unlocked'],
                // Compteurs des autres appareils : celui qui interroge garde les siens et les y ajoute.
                'otherAnalyses' => array_sum($analyses), 'otherCounters' => (object) $others,
            ],
            'games' => $games,
            'deleted' => $deleted,
        ];
    }

    /**
     * @param array<string, mixed> $data
     * @param array<string, mixed> $body
     * @return array<string, mixed>
     */
    private function merge(array $data, array $body, string $device, int $day): array
    {
        $data += ['solved' => [], 'solvedFirstTry' => [], 'completedLessons' => [], 'level' => 1, 'streak' => 0, 'levelAt' => 0,
            'perfectDays' => [], 'tournaments' => [], 'unlocked' => [], 'analyses' => [], 'days' => []];
        $training = is_array($body['training'] ?? null) ? $body['training'] : [];
        $engagement = is_array($body['engagement'] ?? null) ? $body['engagement'] : [];

        foreach (['solved', 'solvedFirstTry', 'completedLessons'] as $field) {
            $data[$field] = self::union($data[$field], $training[$field] ?? null);
        }
        $data['tournaments'] = self::union($data['tournaments'], $engagement['tournaments'] ?? null);

        // Niveau adaptatif : le plus récent l'emporte ; à date égale (ou inconnue), le plus élevé.
        $level = $this->int($training['level'] ?? null, 1, 5);
        if ($level !== null) {
            $at = min($this->int($training['levelAt'] ?? null, 0, PHP_INT_MAX) ?? 0, $this->clock->nowMs());
            $streak = $this->int($training['streak'] ?? null, -10, 10) ?? 0;
            if ([$at, $level, $streak] > [$data['levelAt'], $data['level'], $data['streak']]) {
                [$data['levelAt'], $data['level'], $data['streak']] = [$at, $level, $streak];
            }
        }

        $days = array_filter((array) ($engagement['perfectDays'] ?? []), static fn (mixed $value): bool => is_int($value) && abs($value) <= 40_000);
        $data['perfectDays'] = array_values(array_unique([...$data['perfectDays'], ...$days]));
        sort($data['perfectDays']);

        foreach ((array) ($engagement['unlocked'] ?? []) as $id => $when) {
            if (is_int($when) && abs($when) <= 40_000 && preg_match(self::ID, (string) $id) === 1 && (isset($data['unlocked'][$id]) || count($data['unlocked']) < 200)) {
                $data['unlocked'][$id] = min($when, $data['unlocked'][$id] ?? $when);
            }
        }
        ksort($data['unlocked']);

        // Un compteur ne fait que croître sur un même appareil : le plus grand est le plus récent.
        $analyses = $this->int($engagement['analyses'] ?? null, 0, 1_000_000) ?? 0;
        if ($analyses > 0 && (isset($data['analyses'][$device]) || count($data['analyses']) < self::MAX_DEVICES)) {
            $data['analyses'][$device] = max($analyses, $data['analyses'][$device] ?? 0);
        }
        // Seuls les jours en cours quelque part dans le monde sont gardés.
        $today = intdiv($this->clock->nowMs() - self::DAY_ZERO_MS, 86_400_000);
        $counters = is_array($engagement['counters'] ?? null) ? $engagement['counters'] : [];
        foreach (self::MISSIONS as $kind) {
            $value = $this->int($counters[$kind] ?? null, 1, 10_000);
            if ($value !== null && (isset($data['days'][$day][$device]) || count($data['days'][$day] ?? []) < self::MAX_DEVICES)) {
                $data['days'][$day][$device][$kind] = max($value, $data['days'][$day][$device][$kind] ?? 0);
            }
        }
        $data['days'] = array_filter($data['days'], static fn (int $key): bool => abs($key - $today) <= 2, ARRAY_FILTER_USE_KEY);

        return $data;
    }

    /**
     * Partie terminée, réduite aux champs du contrat ; `null` si elle est invalide.
     *
     * @param array<string, mixed> $raw
     * @return array<string, mixed>|null
     */
    private function game(array $raw): ?array
    {
        $mode = $raw['mode'] ?? null;
        $outcome = is_array($raw['outcome'] ?? null) ? $raw['outcome'] : [];
        $winner = $outcome['winner'] ?? null;
        $reason = $outcome['reason'] ?? null;
        $started = $this->int($raw['startedAt'] ?? null, 0, PHP_INT_MAX);
        $plies = $this->int($raw['plies'] ?? null, 0, 20_000);
        $game = [
            'key' => $raw['key'], 'id' => $raw['id'] ?? null, 'startedAt' => $started,
            'endedAt' => $this->int($raw['endedAt'] ?? null, 0, PHP_INT_MAX),
            'mode' => $mode, 'color' => $raw['color'] ?? null,
            'white' => $raw['white'] ?? null, 'black' => $raw['black'] ?? null,
            'pgn' => $raw['pgn'] ?? null, 'plies' => $plies,
            'outcome' => ['reason' => $reason] + ($winner === null ? [] : ['winner' => $winner]),
        ];
        $valid = $started !== null && $plies !== null
            && is_string($game['id']) && preg_match('/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/', $game['id']) === 1
            && in_array($game['color'], ['white', 'black'], true)
            && is_string($game['white']) && mb_strlen($game['white']) <= 80
            && is_string($game['black']) && mb_strlen($game['black']) <= 80
            && is_string($game['pgn']) && strlen($game['pgn']) <= 60_000
            && ($winner === null ? in_array($reason, self::DRAW_REASONS, true) : in_array($winner, ['white', 'black'], true) && in_array($reason, self::WIN_REASONS, true));
        if (!$valid) {
            return null;
        }

        switch ($mode) {
            case 'ai':
                $game['opponent'] = $this->int($raw['opponent'] ?? null, 1, 100);
                if ($game['opponent'] === null) {
                    return null;
                }
                break;
            case 'online':
                $game['gameId'] = $raw['gameId'] ?? null;
                if (!is_string($game['gameId']) || $game['key'] !== 'online-' . $game['gameId']) {
                    return null;
                }
                break;
            case 'local':
                break;
            default:
                return null;
        }
        if (is_array($raw['clock'] ?? null)) {
            $initial = $this->int($raw['clock']['initial'] ?? null, 0, 86_400);
            $increment = $this->int($raw['clock']['increment'] ?? null, 0, 3600);
            if ($initial === null || $increment === null) {
                return null;
            }
            $game['clock'] = ['initial' => $initial, 'increment' => $increment];
        }
        if (is_array($raw['moveTimes'] ?? null) && count($raw['moveTimes']) === $plies) {
            $times = array_filter($raw['moveTimes'], static fn (mixed $value): bool => (is_int($value) || is_float($value)) && $value >= 0 && $value < 1e7);
            if (count($times) === $plies) {
                $game['moveTimes'] = array_map(static fn (int|float $value): float => round($value, 2), array_values($times));
            }
        }
        if (is_array($raw['assists'] ?? null)) {
            foreach (self::ASSISTS as $assist) {
                $game['assists'][$assist] = ($raw['assists'][$assist] ?? null) === true;
            }
        }

        return $game;
    }

    private function ensureRow(string $userId): void
    {
        if ($this->db->one('SELECT user_id FROM progress WHERE user_id = ?', [$userId]) !== null) {
            return;
        }
        try {
            $this->db->run("INSERT INTO progress (user_id, revision, data, updated_at) VALUES (?, 0, '{}', ?)", [$userId, $this->clock->nowMs()]);
        } catch (PDOException $error) {
            // Deux appareils se synchronisent pour la première fois au même instant : la ligne existe déjà.
            if (!Database::isUniqueViolation($error)) {
                throw $error;
            }
        }
    }

    private function int(mixed $value, int $min, int $max): ?int
    {
        return is_int($value) && $value >= $min && $value <= $max ? $value : null;
    }

    /** @return list<mixed> */
    private function list(mixed $value, int $max, string $field): array
    {
        $list = is_array($value) ? array_values($value) : [];
        if (count($list) > $max) {
            throw new ApiError(422, 'too_many_items', "Trop d'éléments : $field.");
        }

        return $list;
    }

    /**
     * @param list<string> $known
     * @return list<string>
     */
    private static function union(array $known, mixed $added): array
    {
        $added = array_filter(is_array($added) ? $added : [], static fn (mixed $id): bool => is_string($id) && preg_match(self::ID, $id) === 1);
        $union = array_values(array_unique([...$known, ...$added]));
        if (count($union) > self::MAX_IDS) {
            return $known;
        }
        sort($union, SORT_STRING);

        return $union;
    }

    /** @param array<string, mixed> $value */
    private static function encode(array $value): string
    {
        return json_encode($value, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_THROW_ON_ERROR);
    }
}
