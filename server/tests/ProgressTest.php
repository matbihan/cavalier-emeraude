<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Service\ProgressService;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** Progression commune à plusieurs appareils : fusion, conflits, suppressions, données refusées. */
final class ProgressTest extends TestCase
{
    private const PHONE = 'appareil-telephone';
    private const TABLET = 'appareil-tablette';

    private Kernel $kernel;
    private Database $db;
    private FakeClock $clock;
    private string $token;
    private int $day;

    protected function setUp(): void
    {
        $dsn = getenv('TEST_DATABASE_DSN') ?: 'sqlite::memory:';
        $this->db = new Database($dsn, getenv('TEST_DATABASE_USER') ?: null, getenv('TEST_DATABASE_PASSWORD') ?: null);
        if (!str_starts_with($dsn, 'sqlite:')) {
            foreach ($this->db->all('SHOW TABLES') as $row) {
                $this->db->run('DROP TABLE `' . reset($row) . '`');
            }
        }
        $this->db->migrate(dirname(__DIR__) . '/schema.sql');
        $this->db->migrate(dirname(__DIR__) . '/schema.sql');
        $this->clock = new FakeClock();
        $this->day = intdiv($this->clock->nowMs() - 1_767_225_600_000, 86_400_000);
        $this->kernel = new Kernel($this->db, $this->clock, 0, true);
        $this->token = $this->signUp('alice');
    }

    /** Réponse telle que l'application la lit : passée par du JSON. */
    private function call(string $method, string $path, array $body = [], ?string $token = null, int $expect = 200): array
    {
        [$status, $payload] = $this->kernel->handle($method, '/api/v1' . $path, [], $body, $token, '127.0.0.1');
        self::assertSame($expect, $status, json_encode($payload, JSON_UNESCAPED_UNICODE));

        return json_decode(json_encode($payload), true);
    }

    private function signUp(string $name): string
    {
        return $this->call('POST', '/auth/register', ['email' => "$name@example.test", 'username' => $name, 'password' => "secret-$name-123"])['token'];
    }

    private function sync(string $device, array $body = [], int $since = 0, ?string $token = null, int $expect = 200): array
    {
        return $this->call('POST', '/me/progress', $body + ['device' => $device, 'day' => $this->day, 'since' => $since], $token ?? $this->token, $expect);
    }

    private static function game(int $n, array $changes = []): array
    {
        $id = sprintf('00000000-0000-4000-8000-%012x', $n);

        return $changes + [
            'key' => $id, 'id' => $id, 'startedAt' => 1000 * $n, 'endedAt' => 1000 * $n + 500, 'mode' => 'ai', 'opponent' => 3,
            'color' => 'white', 'white' => 'Élodie', 'black' => 'Séraphine', 'pgn' => '1. e4 e5 2. Qh5', 'plies' => 3,
            'outcome' => ['winner' => 'white', 'reason' => 'checkmate'],
        ];
    }

    private static function keys(array $answer): array
    {
        return array_column($answer['games'], 'key');
    }

    public function testServerAnnouncesTheFeatureAndRequiresAnAccount(): void
    {
        self::assertTrue($this->call('GET', '/health')['progress']);
        $this->call('POST', '/me/progress', ['device' => self::PHONE, 'day' => 1], null, 401);
        $this->sync('court', expect: 422);
        $this->call('POST', '/me/progress', ['device' => self::PHONE], $this->token, 422);
    }

    public function testSetsAreUnitedAndSyncIsIdempotent(): void
    {
        $phone = ['training' => ['solved' => ['a', 'b'], 'solvedFirstTry' => ['a'], 'completedLessons' => ['fork']],
            'engagement' => ['perfectDays' => [3], 'tournaments' => ['t1'], 'unlocked' => ['first-game' => 5]]];
        $this->sync(self::PHONE, $phone);
        $answer = $this->sync(self::TABLET, ['training' => ['solved' => ['c'], 'completedLessons' => ['pin']],
            'engagement' => ['perfectDays' => [1, 3], 'unlocked' => ['first-game' => 2, 'first-win' => 9]]]);
        self::assertSame(['a', 'b', 'c'], $answer['training']['solved']);
        self::assertSame(['a'], $answer['training']['solvedFirstTry']);
        self::assertSame(['fork', 'pin'], $answer['training']['completedLessons']);
        self::assertSame([1, 3], $answer['engagement']['perfectDays']);
        self::assertSame(['t1'], $answer['engagement']['tournaments']);
        // La date la plus ancienne est celle où le succès a vraiment été obtenu.
        self::assertSame(['first-game' => 2, 'first-win' => 9], $answer['engagement']['unlocked']);

        $first = $this->sync(self::PHONE, $phone);
        self::assertSame($first, $this->sync(self::PHONE, $phone));
    }

    public function testCountersOfTwoDevicesAddUpWithoutCountingTwice(): void
    {
        $phone = ['engagement' => ['analyses' => 2, 'counters' => ['solvePuzzles' => 2, 'inconnu' => 5]]];
        $this->sync(self::PHONE, $phone);
        $this->sync(self::PHONE, $phone);
        $tablet = $this->sync(self::TABLET, ['engagement' => ['analyses' => 3, 'counters' => ['solvePuzzles' => 1, 'playGame' => 1]]]);
        self::assertSame(2, $tablet['engagement']['otherAnalyses']);
        self::assertSame(['solvePuzzles' => 2], $tablet['engagement']['otherCounters']);
        $answer = $this->sync(self::PHONE, $phone);
        self::assertSame(3, $answer['engagement']['otherAnalyses']);
        self::assertSame(['playGame' => 1, 'solvePuzzles' => 1], $answer['engagement']['otherCounters']);

        // Le lendemain, les compteurs du jour repartent de zéro ; les analyses restent.
        $this->day++;
        $answer = $this->sync(self::PHONE, ['engagement' => ['analyses' => 2]]);
        self::assertSame([], $answer['engagement']['otherCounters']);
        self::assertSame(3, $answer['engagement']['otherAnalyses']);
    }

    public function testOldAndFantasyDaysAreNotKept(): void
    {
        $this->day += 400;
        $this->sync(self::PHONE, ['engagement' => ['counters' => ['playGame' => 4]]]);
        self::assertSame([], $this->sync(self::TABLET)['engagement']['otherCounters']);
    }

    public function testMostRecentLevelWins(): void
    {
        $now = $this->clock->nowMs();
        $this->sync(self::PHONE, ['training' => ['level' => 4, 'streak' => 1, 'levelAt' => $now - 5000]]);
        // Plus ancien, ou jamais daté : sans effet.
        self::assertSame(4, $this->sync(self::TABLET, ['training' => ['level' => 5, 'streak' => 0, 'levelAt' => $now - 9000]])['training']['level']);
        self::assertSame(4, $this->sync(self::TABLET, ['training' => ['level' => 5, 'streak' => 0]])['training']['level']);
        // Plus récent, même plus bas : le niveau redescend aussi. Une horloge en avance est ramenée à maintenant.
        $answer = $this->sync(self::TABLET, ['training' => ['level' => 2, 'streak' => -1, 'levelAt' => $now + 86_400_000]]);
        self::assertSame([2, -1, $now], [$answer['training']['level'], $answer['training']['streak'], $answer['training']['levelAt']]);
        self::assertSame(2, $this->sync(self::PHONE, ['training' => ['level' => 9, 'levelAt' => $now]])['training']['level']);
    }

    public function testHistoryTravelsAndCursorAvoidsSendingItAgain(): void
    {
        $sent = $this->sync(self::PHONE, ['games' => [self::game(1), self::game(2, ['clock' => ['initial' => 180, 'increment' => 2], 'moveTimes' => [1, 2.345, 0]])]]);
        self::assertSame([], self::keys($sent), 'un appareil ne reçoit pas ce qu’il vient d’envoyer');
        $received = $this->sync(self::TABLET);
        self::assertSame([self::game(1)['key'], self::game(2)['key']], self::keys($received));
        self::assertSame('Élodie', $received['games'][0]['white']);
        self::assertEquals([1, 2.35, 0], $received['games'][1]['moveTimes']);
        self::assertSame([], self::keys($this->sync(self::TABLET, since: $received['revision'])));

        $this->sync(self::PHONE, ['games' => [self::game(3)]], $sent['revision']);
        self::assertSame([self::game(3)['key']], self::keys($this->sync(self::TABLET, since: $received['revision'])));
        // Curseur plus grand que celui du serveur (base restaurée) : tout est rendu.
        self::assertCount(3, $this->sync(self::TABLET, since: 9999)['games']);
    }

    public function testDeletionWinsOverALateUpload(): void
    {
        $this->sync(self::PHONE, ['games' => [self::game(1), self::game(2)]]);
        $cursor = $this->sync(self::TABLET)['revision'];
        $this->sync(self::PHONE, ['deleted' => [self::game(1)['key'], self::game(77)['key'], 'nimporte quoi']]);
        $answer = $this->sync(self::TABLET, ['games' => [self::game(1)]], $cursor);
        self::assertSame([self::game(1)['key']], $answer['deleted']);
        self::assertSame([], self::keys($answer));
        self::assertSame([self::game(2)['key']], self::keys($this->sync('troisieme-appareil')));
        self::assertNull($this->db->one('SELECT data FROM progress_games WHERE game_key = ?', [self::game(1)['key']])['data'], 'le contenu est effacé');
    }

    public function testSameOnlineGameFromTwoDevicesIsKeptOnce(): void
    {
        $online = ['key' => 'online-abc123', 'mode' => 'online', 'gameId' => 'abc123'];
        $this->sync(self::PHONE, ['games' => [self::game(1, $online)]]);
        self::assertSame([], $this->sync(self::TABLET, ['games' => [self::game(2, $online)]])['rejected']);
        $answer = $this->sync('troisieme-appareil');
        self::assertSame(['online-abc123'], self::keys($answer));
        self::assertSame(self::game(1)['id'], $answer['games'][0]['id']);
    }

    public function testInvalidGamesAreRejectedWithoutBlockingTheOthers(): void
    {
        $bad = [
            self::game(1, ['mode' => 'triche']), self::game(2, ['opponent' => 'x']), self::game(3, ['outcome' => ['winner' => 'white', 'reason' => 'agreement']]),
            self::game(4, ['outcome' => null]), self::game(5, ['pgn' => str_repeat('e4 ', 30_000)]), self::game(6, ['id' => '../x']),
            self::game(7, ['mode' => 'online', 'gameId' => 'zzz']), self::game(8, ['white' => ['x']]), self::game(9, ['startedAt' => 'hier']),
        ];
        $answer = $this->sync(self::PHONE, ['games' => [...$bad, 'texte', ['key' => 'x'], self::game(10, ['outcome' => ['reason' => 'stalemate'], 'secret' => 'x'])]]);
        self::assertSame(array_column($bad, 'key'), $answer['rejected']);
        $received = $this->sync(self::TABLET);
        self::assertSame([self::game(10)['key']], self::keys($received));
        self::assertArrayNotHasKey('secret', $received['games'][0]);
        self::assertSame(['reason' => 'stalemate'], $received['games'][0]['outcome']);
        $this->sync(self::PHONE, ['games' => array_map(self::game(...), range(1, ProgressService::PAGE + 1))], expect: 422);
    }

    public function testLongHistoryComesInPages(): void
    {
        foreach ([1, 41, 81] as $start) {
            $this->sync(self::PHONE, ['games' => array_map(self::game(...), range($start, $start + 39))]);
        }
        $keys = [];
        $cursor = 0;
        $pages = 0;
        do {
            $answer = $this->sync(self::TABLET, since: $cursor);
            $keys = [...$keys, ...self::keys($answer)];
            $cursor = $answer['revision'];
            $pages++;
        } while ($answer['more']);
        self::assertSame(3, $pages);
        self::assertCount(120, array_unique($keys));
    }

    public function testAccountsAreSeparateAndDeletionErasesEverything(): void
    {
        $this->sync(self::PHONE, ['games' => [self::game(1)], 'training' => ['solved' => ['a']]]);
        $bob = $this->signUp('bruno');
        $answer = $this->sync(self::PHONE, ['deleted' => [self::game(1)['key']], 'games' => [self::game(1)]], token: $bob);
        self::assertSame([], $answer['training']['solved']);
        self::assertCount(1, $this->sync(self::TABLET)['games']);

        $this->call('POST', '/me/delete', ['password' => 'secret-alice-123'], $this->token);
        self::assertSame(1, (int) $this->db->one('SELECT COUNT(*) AS n FROM progress')['n']);
        self::assertSame(1, (int) $this->db->one('SELECT COUNT(*) AS n FROM progress_games')['n']);
    }
}
