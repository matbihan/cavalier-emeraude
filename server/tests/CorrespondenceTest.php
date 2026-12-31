<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Service\CorrespondenceService;
use ChessArena\Service\GameService;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** Parties par correspondance entre amis, de bout en bout sur une base jetable. */
final class CorrespondenceTest extends TestCase
{
    private const DAY = 86_400_000;

    private Kernel $kernel;
    private Database $db;
    private FakeClock $clock;
    private RecordingSender $ios;
    /** @var array<string, string> identifiant par pseudo */
    private array $ids = [];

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
        $this->ios = new RecordingSender();
        $this->kernel = new Kernel($this->db, $this->clock, 0, true, pushSenders: ['ios' => $this->ios]);
    }

    /** @return array<string, mixed> */
    private function call(string $method, string $path, array $body = [], ?string $token = null, int $expect = 200): array
    {
        [$status, $payload] = $this->kernel->handle($method, '/api/v1' . $path, [], $body, $token, '127.0.0.1');
        self::assertSame($expect, $status, $path . ' ' . json_encode($payload, JSON_UNESCAPED_UNICODE));
        $this->kernel->deliverNotifications();

        return $payload;
    }

    private function signUp(string $name): string
    {
        $answer = $this->call('POST', '/auth/register', ['email' => "$name@example.test", 'username' => $name, 'password' => "secret-$name-123"]);
        $this->ids[$name] = $answer['user']['id'];

        return $answer['token'];
    }

    /** @return array{0: string, 1: string} sessions d'alice et de bruno, amis */
    private function friends(): array
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/friends/' . $this->ids['alice'] . '/accept', [], $b);

        return [$a, $b];
    }

    private function propose(string $a, int $days = 3, int $expect = 200): string
    {
        return $this->call('POST', '/correspondence/proposals', ['userId' => $this->ids['bruno'], 'daysPerMove' => $days], $a, $expect)['proposal']['id'] ?? '';
    }

    /** @return array{0: string, 1: string, 2: string} identifiant, session des Blancs, session des Noirs */
    private function game(string $a, string $b, int $days = 3): array
    {
        $id = $this->call('POST', '/correspondence/proposals/' . $this->propose($a, $days) . '/accept', [], $b)['gameId'];
        $white = $this->call('GET', "/games/$id", [], $a)['game']['you'] === 'w';

        return $white ? [$id, $a, $b] : [$id, $b, $a];
    }

    private function move(string $id, string $session, string $uci, int $ply): array
    {
        return $this->call('POST', "/games/$id/move", ['uci' => $uci, 'ply' => $ply], $session)['game'];
    }

    public function testProposalIsListedThenAccepted(): void
    {
        [$a, $b] = $this->friends();
        self::assertSame(['yourTurn' => 0, 'received' => 0], $this->call('GET', '/inbox', [], $a)['correspondence']);
        $id = $this->propose($a);

        self::assertSame([$id], array_column($this->call('GET', '/correspondence', [], $a)['sent'], 'id'));
        $received = $this->call('GET', '/correspondence', [], $b)['received'];
        self::assertSame(['alice', 3], [$received[0]['from']['username'], $received[0]['daysPerMove']]);
        $inbox = $this->call('GET', '/inbox', [], $b);
        self::assertSame(['yourTurn' => 0, 'received' => 1], $inbox['correspondence']);
        self::assertSame([], $inbox['challenges'], 'une application antérieure ne voit pas la proposition');

        $this->call('POST', "/correspondence/proposals/$id/accept", [], $a, 403);
        $gameId = $this->call('POST', "/correspondence/proposals/$id/accept", [], $b)['gameId'];
        $this->call('POST', "/correspondence/proposals/$id/accept", [], $b, 404);
        $list = $this->call('GET', '/correspondence', [], $a);
        self::assertSame([[], [], [$gameId]], [$list['sent'], $list['received'], array_column($list['games'], 'id')]);
        $game = $list['games'][0];
        self::assertSame([3, false, 'correspondence', 'w', null], [$game['daysPerMove'], $game['rated'], $game['category'], $game['running'], $game['startDeadlineMs']]);
        self::assertSame([3 * self::DAY, 3 * self::DAY], [$game['whiteMs'], $game['blackMs']]);
    }

    public function testProposalRules(): void
    {
        [$a, $b] = $this->friends();
        $c = $this->signUp('chloe');
        $this->propose($a, 0, 422);
        $this->propose($a, 15, 422);
        $this->propose($c, 3, 403);

        $declined = $this->propose($a);
        $this->call('DELETE', "/correspondence/proposals/$declined", [], $c, 404);
        $this->call('DELETE', "/correspondence/proposals/$declined", [], $b);
        $this->call('POST', "/correspondence/proposals/$declined/accept", [], $b, 404);

        $expired = $this->propose($a);
        $this->clock->advance(CorrespondenceService::PROPOSAL_LIFETIME_MS);
        $this->call('POST', "/correspondence/proposals/$expired/accept", [], $b, 404);
        self::assertSame([], $this->call('GET', '/correspondence', [], $b)['received']);
        self::assertSame(0, $this->call('GET', '/inbox', [], $b)['correspondence']['received']);

        for ($i = 0; $i < CorrespondenceService::MAX_PENDING; $i++) {
            $last = $this->propose($a);
        }
        $this->propose($a, 3, 409);
        $this->call('DELETE', '/friends/' . $this->ids['bruno'], [], $a);
        $this->call('POST', "/correspondence/proposals/$last/accept", [], $b, 404);
    }

    public function testSeveralGamesAlongsideALiveOne(): void
    {
        [$a, $b] = $this->friends();
        [$first, $white, $black] = $this->game($a, $b);
        [$second] = $this->game($a, $b, 1);
        self::assertNull($this->call('GET', '/me', [], $a)['activeGameId']);

        $challenge = $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 300_000, 'incrementMs' => 0], $a)['challenge']['id'];
        $live = $this->call('POST', "/challenges/$challenge/accept", [], $b)['challenge']['gameId'];
        self::assertSame($live, $this->call('GET', '/me', [], $a)['activeGameId']);
        self::assertNull($this->call('GET', "/games/$live", [], $a)['game']['daysPerMove']);

        $this->move($first, $white, 'e2e4', 0);
        $ids = array_column($this->call('GET', '/correspondence', [], $a)['games'], 'id');
        sort($ids);
        $expected = [$first, $second];
        sort($expected);
        self::assertSame($expected, $ids);
        $turns = fn (string $session): int => $this->call('GET', '/inbox', [], $session)['correspondence']['yourTurn'];
        self::assertSame(2, $turns($a) + $turns($b));
        self::assertGreaterThanOrEqual(1, $turns($black));
    }

    public function testEveryMoveRestartsTheFullDelay(): void
    {
        [$a, $b] = $this->friends();
        [$id, $white, $black] = $this->game($a, $b, 2);
        $this->clock->advance(2 * self::DAY - 1);
        $this->move($id, $white, 'e2e4', 0);
        $this->clock->advance(self::DAY);
        $game = $this->move($id, $black, 'e7e5', 1);
        self::assertSame(['w', 2 * self::DAY, 2 * self::DAY], [$game['running'], $game['whiteMs'], $game['blackMs']]);
        $this->clock->advance(self::DAY + 5);
        $game = $this->call('GET', "/games/$id", [], $black)['game'];
        self::assertSame([self::DAY - 5, 2 * self::DAY], [$game['whiteMs'], $game['blackMs']]);
        $game = $this->move($id, $white, 'g1f3', 2);
        self::assertSame(['b', 2 * self::DAY, 2 * self::DAY], [$game['running'], $game['whiteMs'], $game['blackMs']]);
    }

    public function testMissedDelayLosesOnceBothHavePlayed(): void
    {
        [$a, $b] = $this->friends();
        [$id, $white, $black] = $this->game($a, $b, 1);
        [$idle] = $this->game($a, $b, 1);
        $this->move($id, $white, 'e2e4', 0);
        $this->move($id, $black, 'e7e5', 1);
        $this->clock->advance(self::DAY);
        $games = array_column($this->call('GET', '/correspondence', [], $black)['games'], null, 'id');
        self::assertSame(['finished', '0-1', 'timeout'], [$games[$id]['status'], $games[$id]['result'], $games[$id]['reason']]);
        self::assertSame(['aborted', null], [$games[$idle]['status'], $games[$idle]['result']], 'jamais commencée : annulée');
        self::assertNull($games[$id]['white']['ratingAfter']);
        $this->call('POST', "/games/$id/rematch", [], $white, 409);
        $this->clock->advance(31 * self::DAY);
        self::assertSame([], $this->call('GET', '/correspondence', [], $a)['games']);
    }

    public function testNumberOfGamesIsLimited(): void
    {
        [$a, $b] = $this->friends();
        $waiting = $this->propose($a);
        for ($i = 0; $i < GameService::MAX_CORRESPONDENCE; $i++) {
            $this->game($a, $b);
        }
        $this->propose($a, 3, 409);
        $this->call('POST', "/correspondence/proposals/$waiting/accept", [], $b, 409);
        self::assertCount(1, $this->call('GET', '/correspondence', [], $b)['received'], 'la proposition reste ouverte');
    }

    public function testNotificationsReachAPlayerWhoClosedTheApplication(): void
    {
        [$a, $b] = $this->friends();
        foreach ([[$a, 'a'], [$b, 'b']] as [$session, $token]) {
            $this->call('PUT', '/me/devices', ['token' => str_repeat($token, 64), 'platform' => 'ios', 'environment' => 'production', 'families' => ['challenge', 'your_turn']], $session);
        }
        [$id, $white, $black] = $this->game($a, $b);
        [$proposal, $accept] = array_column($this->ios->sent, 'notification');
        self::assertSame(['push_correspondence_body', ['alice', '3']], [$proposal->bodyKey, $proposal->bodyArgs]);
        self::assertSame(['push_correspondence_accept_body', $id], [$accept->bodyKey, $accept->data['gameId']]);

        $this->ios->sent = [];
        $this->move($id, $white, 'e2e4', 0);
        self::assertSame([], $this->ios->sent, 'application ouverte : la pastille suffit');
        $this->move($id, $black, 'e7e5', 1);
        $this->clock->advance(26_000);
        $this->move($id, $white, 'g1f3', 2);
        self::assertSame(['push_your_turn_body'], array_map(static fn (array $s): ?string => $s['notification']->bodyKey, $this->ios->sent));
    }

    public function testDeletedAccountGivesUpItsGames(): void
    {
        [$a, $b] = $this->friends();
        [$id, $white, $black] = $this->game($a, $b);
        $this->move($id, $white, 'e2e4', 0);
        $this->move($id, $black, 'e7e5', 1);
        $this->propose($a);
        $this->call('POST', '/me/delete', ['password' => 'secret-alice-123'], $a);
        $list = $this->call('GET', '/correspondence', [], $b);
        self::assertSame([[], 'finished', 'resignation'], [$list['received'], $list['games'][0]['status'], $list['games'][0]['reason']]);
    }
}
