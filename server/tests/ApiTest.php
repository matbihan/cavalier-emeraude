<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Service\AuthService;
use ChessArena\Service\SessionService;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

final class FakeClock implements Clock
{
    public int $now = 1_800_000_000_000;

    public function nowMs(): int
    {
        return $this->now;
    }

    public function advance(int $ms): void
    {
        $this->now += $ms;
    }
}

/** Tests fonctionnels de l'API, de bout en bout, sur une base SQLite en mémoire. */
final class ApiTest extends TestCase
{
    private Kernel $kernel;
    private FakeClock $clock;

    protected function setUp(): void
    {
        // Par défaut SQLite en mémoire ; TEST_DATABASE_DSN permet de rejouer la suite sur MySQL/MariaDB
        // (base jetable uniquement : toutes ses tables sont supprimées avant chaque test).
        $dsn = getenv('TEST_DATABASE_DSN') ?: 'sqlite::memory:';
        $db = new Database($dsn, getenv('TEST_DATABASE_USER') ?: null, getenv('TEST_DATABASE_PASSWORD') ?: null);
        if (!str_starts_with($dsn, 'sqlite:')) {
            foreach ($db->all('SHOW TABLES') as $row) {
                $db->run('DROP TABLE `' . reset($row) . '`');
            }
        }
        $db->migrate(dirname(__DIR__) . '/schema.sql');
        $this->clock = new FakeClock();
        $this->kernel = new Kernel($db, $this->clock, 0, true);
    }

    /** @return array<string, mixed> */
    private function call(string $method, string $path, array $body = [], ?string $token = null, int $expect = 200, array $query = []): array
    {
        [$status, $payload] = $this->kernel->handle($method, '/api/v1' . $path, $query, $body, $token, '127.0.0.1');
        self::assertSame($expect, $status, json_encode($payload, JSON_UNESCAPED_UNICODE));

        return $payload;
    }

    private function signUp(string $name): string
    {
        return $this->call('POST', '/auth/register', [
            'email' => "$name@example.test", 'username' => $name, 'password' => "secret-$name-123",
        ])['token'];
    }

    /** Crée une partie classée 3+2 par appariement. @return array{0: string, 1: string, 2: string} [id, jeton blancs, jeton noirs] */
    private function startGame(): array
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        self::assertSame('waiting', $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 2000], $a)['status']);
        $matched = $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 2000], $b);
        self::assertSame('matched', $matched['status']);
        $id = $matched['gameId'];
        self::assertSame(['status' => 'matched', 'gameId' => $id], $this->call('GET', '/seeks/current', [], $a));
        $game = $this->call('GET', "/games/$id", [], $a)['game'];

        return $game['you'] === 'w' ? [$id, $a, $b] : [$id, $b, $a];
    }

    /** @param list<string> $moves */
    private function play(string $id, string $white, string $black, array $moves): array
    {
        $game = [];
        foreach ($moves as $i => $uci) {
            $game = $this->call('POST', "/games/$id/move", ['uci' => $uci, 'ply' => $i], $i % 2 === 0 ? $white : $black)['game'];
        }

        return $game;
    }

    public function testRegistrationLoginAndProfile(): void
    {
        $token = $this->signUp('alice');
        $me = $this->call('GET', '/me', [], $token);
        self::assertSame('alice', $me['user']['username']);
        self::assertSame(1500, $me['user']['ratings']['blitz']['rating']);
        self::assertTrue($me['user']['ratings']['blitz']['provisional']);
        self::assertNull($me['activeGameId']);

        $this->call('POST', '/auth/register', ['email' => 'alice@example.test', 'username' => 'autre', 'password' => 'motdepasse'], null, 409);
        $this->call('POST', '/auth/register', ['email' => 'x@example.test', 'username' => 'ALICE', 'password' => 'motdepasse'], null, 409);
        $this->call('POST', '/auth/register', ['email' => 'y@example.test', 'username' => 'yann', 'password' => 'court'], null, 422);
        $this->call('POST', '/auth/login', ['email' => 'alice@example.test', 'password' => 'mauvais'], null, 401);

        $second = $this->call('POST', '/auth/login', ['email' => 'Alice@Example.test', 'password' => 'secret-alice-123'])['token'];
        $this->call('PATCH', '/me', ['username' => 'Alice_2', 'avatar' => 'crown.fill'], $second);
        self::assertSame('Alice_2', $this->call('GET', '/me', [], $token)['user']['username']);

        $this->call('POST', '/auth/logout', [], $second);
        $this->call('GET', '/me', [], $second, 401);
        $this->call('GET', '/me', [], null, 401);
    }

    public function testCheckmateUpdatesRatingsAndLeaderboard(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->call('POST', "/games/$id/move", ['uci' => 'e2e5'], $white, 422);
        $this->call('POST', "/games/$id/move", ['uci' => 'e7e5'], $black, 409);

        $game = $this->play($id, $white, $black, ['f2f3', 'e7e5', 'g2g4', 'd8h4']);
        self::assertSame('finished', $game['status']);
        self::assertSame('0-1', $game['result']);
        self::assertSame('checkmate', $game['reason']);
        self::assertTrue($game['rated']);
        self::assertSame('blitz', $game['category']);
        self::assertLessThan(1500, $game['white']['ratingAfter']);
        self::assertGreaterThan(1500, $game['black']['ratingAfter']);

        $board = $this->call('GET', '/leaderboard', [], $white, 200, ['category' => 'blitz']);
        self::assertCount(2, $board['entries']);
        self::assertSame(1, $board['entries'][0]['rank']);
        self::assertSame($game['black']['id'], $board['entries'][0]['userId']);
        self::assertSame(2, $board['me']['rank']);
        self::assertSame([], $this->call('GET', '/leaderboard', [], $white, 200, ['category' => 'bullet'])['entries']);

        self::assertCount(1, $this->call('GET', '/games', [], $white)['games']);
        $this->call('POST', "/games/$id/move", ['uci' => 'a2a3'], $white, 409);
    }

    public function testClockRunsAfterFirstMovesAndAddsIncrement(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->clock->advance(20_000);
        $this->play($id, $white, $black, ['e2e4']);
        $this->clock->advance(20_000);
        $game = $this->call('POST', "/games/$id/move", ['uci' => 'e7e5', 'ply' => 1], $black)['game'];
        self::assertSame(180_000, $game['whiteMs']);
        self::assertSame(180_000, $game['blackMs']);
        self::assertSame('w', $game['running']);

        $this->clock->advance(10_000);
        self::assertSame(170_000, $this->call('GET', "/games/$id", [], $black)['game']['whiteMs']);
        $game = $this->call('POST', "/games/$id/move", ['uci' => 'g1f3', 'ply' => 2], $white)['game'];
        self::assertSame(172_000, $game['whiteMs']);
        self::assertSame('b', $game['running']);
    }

    public function testFlagFallLosesTheGame(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->play($id, $white, $black, ['e2e4', 'e7e5']);
        $this->clock->advance(180_001);
        // Le coup arrive après la chute du drapeau : il n'est pas joué et la défaite est enregistrée.
        $game = $this->call('POST', "/games/$id/move", ['uci' => 'g1f3', 'ply' => 2], $white)['game'];
        self::assertSame('finished', $game['status']);
        self::assertSame('0-1', $game['result']);
        self::assertSame('timeout', $game['reason']);
        self::assertSame(0, $game['whiteMs']);
        self::assertSame(['e2e4', 'e7e5'], $game['moves']);
        self::assertSame('timeout', $this->call('GET', "/games/$id", [], $black)['game']['reason']);
        $this->call('POST', "/games/$id/move", ['uci' => 'g1f3', 'ply' => 2], $white, 409);
    }

    public function testFlagFallIsDetectedByThePollingOpponent(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->play($id, $white, $black, ['e2e4', 'e7e5', 'g1f3']);
        $this->clock->advance(180_001);
        $game = $this->call('GET', "/games/$id", [], $white)['game'];
        self::assertSame(['1-0', 'timeout'], [$game['result'], $game['reason']]);
        self::assertGreaterThan(1500, $game['white']['ratingAfter']);
    }

    public function testGameIsAbortedWhenFirstMoveNeverComes(): void
    {
        [$id, $white] = $this->startGame();
        $this->clock->advance(60_001);
        $game = $this->call('GET', "/games/$id", [], $white)['game'];
        self::assertSame('aborted', $game['status']);
        self::assertNull($game['result']);
        self::assertNull($game['white']['ratingAfter']);
        self::assertNull($this->call('GET', '/me', [], $white)['activeGameId']);
    }

    public function testDrawOfferResignAndRematch(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->call('POST', "/games/$id/draw/offer", [], $white, 409);
        $this->play($id, $white, $black, ['e2e4', 'e7e5']);
        self::assertSame('w', $this->call('POST', "/games/$id/draw/offer", [], $white)['game']['drawOfferBy']);
        $this->call('POST', "/games/$id/draw/accept", [], $white, 409);
        self::assertNull($this->call('POST', "/games/$id/draw/decline", [], $black)['game']['drawOfferBy']);
        $this->call('POST', "/games/$id/draw/offer", [], $black);
        $game = $this->call('POST', "/games/$id/draw/accept", [], $white)['game'];
        self::assertSame(['1/2-1/2', 'agreement'], [$game['result'], $game['reason']]);

        self::assertSame('w', $this->call('POST', "/games/$id/rematch", [], $white)['game']['rematchOfferBy']);
        $next = $this->call('POST', "/games/$id/rematch", [], $black)['game']['nextGameId'];
        self::assertNotNull($next);
        $rematch = $this->call('GET', "/games/$next", [], $white)['game'];
        self::assertSame('b', $rematch['you']);
        self::assertSame($next, $this->call('GET', '/me', [], $black)['activeGameId']);

        $this->play($next, $black, $white, ['d2d4', 'd7d5']);
        $game = $this->call('POST', "/games/$next/resign", [], $white)['game'];
        self::assertSame(['1-0', 'resignation'], [$game['result'], $game['reason']]);
    }

    public function testRepeatedMoveIsIdempotentAndThreefoldIsADraw(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->play($id, $white, $black, ['g1f3']);
        $again = $this->call('POST', "/games/$id/move", ['uci' => 'g1f3', 'ply' => 0], $white)['game'];
        self::assertSame(['g1f3'], $again['moves']);
        $this->call('POST', "/games/$id/move", ['uci' => 'b1c3', 'ply' => 0], $white, 409);

        $game = [];
        foreach (['g8f6', 'f3g1', 'f6g8', 'g1f3', 'g8f6', 'f3g1', 'f6g8'] as $i => $uci) {
            $game = $this->call('POST', "/games/$id/move", ['uci' => $uci, 'ply' => $i + 1], $i % 2 === 0 ? $black : $white)['game'];
        }
        self::assertSame(['1/2-1/2', 'repetition'], [$game['result'], $game['reason']]);
    }

    public function testInvitationCreatesAnUnratedGame(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $invitation = $this->call('POST', '/invitations', ['initialMs' => 600_000, 'incrementMs' => 0, 'color' => 'white'], $a)['invitation'];
        $code = $invitation['code'];
        self::assertMatchesRegularExpression('/^[A-Z2-9]{6}$/', $code);
        $this->call('POST', "/invitations/$code/accept", [], $a, 409);
        self::assertSame('alice', $this->call('GET', '/invitations/' . strtolower($code), [], $b)['invitation']['creator']['username']);

        $gameId = $this->call('POST', "/invitations/$code/accept", [], $b)['invitation']['gameId'];
        self::assertSame($gameId, $this->call('GET', "/invitations/$code", [], $a)['invitation']['gameId']);
        $game = $this->call('GET', "/games/$gameId", [], $a)['game'];
        self::assertSame('w', $game['you']);
        self::assertFalse($game['rated']);
        self::assertSame('rapid', $game['category']);

        $c = $this->signUp('chloe');
        $this->call('POST', "/invitations/$code/accept", [], $c, 409);
        $this->call('GET', "/games/$gameId", [], $c, 403);
        $this->call('GET', '/invitations/ZZZZZZ', [], $c, 404);

        $game = $this->play($gameId, $a, $b, ['f2f3', 'e7e5', 'g2g4', 'd8h4']);
        self::assertNull($game['white']['ratingAfter']);
    }

    public function testExpiredInvitationIsRefused(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $code = $this->call('POST', '/invitations', ['initialMs' => 300_000, 'incrementMs' => 0], $a)['invitation']['code'];
        $this->clock->advance(3_600_001);
        $this->call('POST', "/invitations/$code/accept", [], $b, 410);
    }

    public function testMatchmakingRules(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->call('POST', '/seeks', ['initialMs' => 100, 'incrementMs' => 0], $a, 422);
        $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 0], $a);
        // Cadence différente : pas d'appariement.
        self::assertSame('waiting', $this->call('POST', '/seeks', ['initialMs' => 300_000, 'incrementMs' => 0], $b)['status']);
        // Recherche abandonnée (plus interrogée) : ignorée.
        $this->clock->advance(9_000);
        self::assertSame('waiting', $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 0], $b)['status']);
        $this->call('DELETE', '/seeks/current', [], $b);
        self::assertSame('none', $this->call('GET', '/seeks/current', [], $b)['status']);
        // Alice revient : sa recherche est de nouveau active, mais Bruno est parti.
        self::assertSame('waiting', $this->call('GET', '/seeks/current', [], $a)['status']);
        self::assertSame('matched', $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 0], $b)['status']);
        $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 0], $b, 409);
    }

    public function testAccountDeletionRemovesPersonalData(): void
    {
        [$id, $white, $black] = $this->startGame();
        $this->play($id, $white, $black, ['f2f3', 'e7e5', 'g2g4', 'd8h4']);
        $this->call('POST', '/me/delete', ['password' => 'faux'], $white, 403);
        $me = $this->call('GET', '/me', [], $white)['user'];
        $this->call('POST', '/me/delete', ['password' => 'secret-' . $me['username'] . '-123'], $white);
        $this->call('GET', '/me', [], $white, 401);
        $this->call('POST', '/auth/login', ['email' => $me['email'], 'password' => 'secret-' . $me['username'] . '-123'], null, 401);
        self::assertSame('Compte supprimé', $this->call('GET', "/games/$id", [], $black)['game']['white']['username']);
        self::assertCount(1, $this->call('GET', '/leaderboard', [], $black, 200, ['category' => 'blitz'])['entries']);
    }

    /** Une même adresse IP, même en changeant de compte à chaque essai. */
    public function testLoginIsRateLimited(): void
    {
        for ($i = 0; $i < 20; $i++) {
            $this->call('POST', '/auth/login', ['email' => "x$i@example.test", 'password' => 'mauvais-mot'], null, 401);
        }
        $this->call('POST', '/auth/login', ['email' => 'x@example.test', 'password' => 'mauvais-mot'], null, 429);
    }

    public function testIdleSessionExpiresWhileAUsedOneLasts(): void
    {
        $idle = $this->signUp('alice');
        $used = $this->signUp('bruno');
        for ($i = 0; $i < 4; $i++) {
            $this->clock->advance(intdiv(SessionService::IDLE_LIFETIME_MS, 3));
            $this->call('GET', '/me', [], $used);
        }
        $this->call('GET', '/me', [], $idle, 401);
    }

    public function testOtherSessionsCanBeClosed(): void
    {
        self::assertTrue($this->call('GET', '/health')['sessions']);
        $first = $this->signUp('alice');
        $second = $this->call('POST', '/auth/login', ['email' => 'alice@example.test', 'password' => 'secret-alice-123'])['token'];
        $bruno = $this->signUp('bruno');
        $this->call('POST', '/auth/logout-others', [], null, 401);
        $this->call('POST', '/auth/logout-others', [], $second);
        $this->call('GET', '/me', [], $first, 401);
        $this->call('GET', '/me', [], $second);
        $this->call('GET', '/me', [], $bruno);
    }

    /** Tentative de connexion depuis une adresse IP donnée ; retourne le statut. */
    private function login(string $email, string $password, string $ip): int
    {
        return $this->kernel->handle('POST', '/api/v1/auth/login', [], ['email' => $email, 'password' => $password], null, $ip)[0];
    }

    public function testWrongPasswordsAreLimitedPerAccountWhateverTheAddress(): void
    {
        $this->signUp('alice');
        $this->signUp('bruno');
        foreach (['alice@example.test', 'inconnu@example.test'] as $email) {
            for ($i = 0; $i < AuthService::MAX_LOGIN_FAILURES; $i++) {
                self::assertSame(401, $this->login($email, "faux-$i", "10.0.0.$i"));
            }
            // Même réponse pour une adresse inconnue ; l'écriture de l'adresse n'y change rien.
            self::assertSame(429, $this->login($email, 'faux', '10.0.1.1'));
            self::assertSame(429, $this->login(' ' . strtoupper($email), 'faux', '10.0.1.2'));
        }
        self::assertSame(429, $this->login('alice@example.test', 'secret-alice-123', '10.0.1.3'));
        self::assertSame(200, $this->login('bruno@example.test', 'secret-bruno-123', '10.0.1.3'));
        $this->clock->advance(AuthService::LOGIN_FAILURE_WINDOW_MS + 1);
        self::assertSame(200, $this->login('alice@example.test', 'secret-alice-123', '10.0.1.3'));
    }

    public function testASuccessfulLoginForgetsEarlierMistakes(): void
    {
        $this->signUp('alice');
        for ($round = 0; $round < 2; $round++) {
            for ($i = 1; $i < AuthService::MAX_LOGIN_FAILURES; $i++) {
                self::assertSame(401, $this->login('alice@example.test', 'faux', "10.0.$round.$i"));
            }
            self::assertSame(200, $this->login('alice@example.test', 'secret-alice-123', "10.0.$round.99"));
        }
    }
}
