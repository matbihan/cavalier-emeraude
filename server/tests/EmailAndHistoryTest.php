<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Mail\ArrayMailer;
use ChessArena\Mail\Mailer;
use ChessArena\Mail\NullMailer;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** Vérification de l'adresse, mot de passe oublié et historique du classement. */
final class EmailAndHistoryTest extends TestCase
{
    private Database $db;
    private Kernel $kernel;
    private FakeClock $clock;
    private ArrayMailer $mailer;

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
        $this->mailer = new ArrayMailer();
        $this->kernel = new Kernel($this->db, $this->clock, 0, true, $this->mailer);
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

    /** Code à six chiffres du dernier message envoyé. */
    private function lastCode(): string
    {
        $last = end($this->mailer->sent);
        self::assertIsArray($last);
        self::assertSame(1, preg_match('/\b(\d{6})\b/', $last['body'], $m));

        return $m[1];
    }

    private static function wrong(string $code): string
    {
        return $code === '000000' ? '111111' : '000000';
    }

    public function testRegistrationSendsACodeThatVerifiesTheAddress(): void
    {
        $token = $this->signUp('alice');
        self::assertCount(1, $this->mailer->sent);
        self::assertSame('alice@example.test', $this->mailer->sent[0]['to']);
        self::assertFalse($this->call('GET', '/me', [], $token)['user']['emailVerified']);
        self::assertTrue($this->call('GET', '/health')['email']);

        $code = $this->lastCode();
        $this->call('POST', '/me/email/verify', ['code' => self::wrong($code)], $token, 422);
        self::assertFalse($this->call('GET', '/me', [], $token)['user']['emailVerified']);
        // Les espaces saisis par mégarde sont tolérés.
        $user = $this->call('POST', '/me/email/verify', ['code' => substr($code, 0, 3) . ' ' . substr($code, 3)], $token)['user'];
        self::assertTrue($user['emailVerified']);

        // Un code ne sert qu'une fois, et une adresse vérifiée ne redemande pas de code.
        $this->call('POST', '/me/email/verify', ['code' => $code], $token, 422);
        $this->call('POST', '/me/email/send-code', [], $token, 409);
        // Le profil public ne dit rien de l'adresse.
        $other = $this->signUp('bruno');
        $id = $this->call('GET', '/me', [], $token)['user']['id'];
        $public = $this->call('GET', "/users/$id", [], $other)['user'];
        self::assertArrayNotHasKey('email', $public);
        self::assertArrayNotHasKey('emailVerified', $public);
    }

    public function testCodeExpiresAndIsWithdrawnAfterFiveWrongTries(): void
    {
        $token = $this->signUp('alice');
        $code = $this->lastCode();
        $this->clock->advance(15 * 60_000 + 1);
        $this->call('POST', '/me/email/verify', ['code' => $code], $token, 422);

        $this->call('POST', '/me/email/send-code', [], $token);
        $fresh = $this->lastCode();
        for ($i = 0; $i < 5; $i++) {
            $this->call('POST', '/me/email/verify', ['code' => self::wrong($fresh)], $token, 422);
        }
        // Après cinq erreurs, même le bon code est refusé.
        $this->call('POST', '/me/email/verify', ['code' => $fresh], $token, 422);
        self::assertFalse($this->call('GET', '/me', [], $token)['user']['emailVerified']);
    }

    public function testSendingCodesIsRateLimited(): void
    {
        $token = $this->signUp('alice'); // premier envoi
        $this->call('POST', '/me/email/send-code', [], $token);
        $this->call('POST', '/me/email/send-code', [], $token);
        $this->call('POST', '/me/email/send-code', [], $token, 429);
        self::assertCount(3, $this->mailer->sent);
    }

    public function testForgottenPasswordIsResetWithTheCode(): void
    {
        $old = $this->signUp('alice');
        $this->call('PUT', '/me/devices', ['platform' => 'ios', 'token' => 'aa', 'families' => ['message']], $old);
        $sentBefore = count($this->mailer->sent);

        // Adresse inconnue : même réponse, aucun message.
        $this->call('POST', '/auth/password/forgot', ['email' => 'inconnu@example.test']);
        self::assertCount($sentBefore, $this->mailer->sent);
        $this->call('POST', '/auth/password/forgot', ['email' => 'pas une adresse'], null, 422);

        $this->call('POST', '/auth/password/forgot', ['email' => ' Alice@Example.test ']);
        self::assertCount($sentBefore + 1, $this->mailer->sent);
        $code = $this->lastCode();

        $new = 'nouveau-secret-456';
        $this->call('POST', '/auth/password/reset', ['email' => 'alice@example.test', 'code' => self::wrong($code), 'password' => $new], null, 422);
        $this->call('POST', '/auth/password/reset', ['email' => 'inconnu@example.test', 'code' => $code, 'password' => $new], null, 422);
        $this->call('POST', '/auth/password/reset', ['email' => 'alice@example.test', 'code' => $code, 'password' => 'court'], null, 422);

        $reset = $this->call('POST', '/auth/password/reset', ['email' => 'alice@example.test', 'code' => $code, 'password' => $new]);
        self::assertSame('alice', $reset['user']['username']);
        // Recevoir le code prouve la possession de l'adresse.
        self::assertTrue($reset['user']['emailVerified']);
        $this->call('GET', '/me', [], $reset['token']);
        // Les anciennes sessions sont fermées, l'ancien mot de passe ne vaut plus rien.
        $this->call('GET', '/me', [], $old, 401);
        self::assertNull($this->db->one('SELECT token_hash FROM push_devices'), 'Un appareil perdu ne reçoit plus le début des messages.');
        $this->call('POST', '/auth/login', ['email' => 'alice@example.test', 'password' => 'secret-alice-123'], null, 401);
        $this->call('POST', '/auth/login', ['email' => 'alice@example.test', 'password' => $new]);
        // Le code ne sert qu'une fois.
        $this->call('POST', '/auth/password/reset', ['email' => 'alice@example.test', 'code' => $code, 'password' => 'encore-un-autre'], null, 422);
    }

    public function testResetRequestsAreRateLimitedPerAddress(): void
    {
        $this->signUp('alice');
        for ($i = 0; $i < 3; $i++) {
            $this->call('POST', '/auth/password/forgot', ['email' => 'alice@example.test']);
        }
        $this->call('POST', '/auth/password/forgot', ['email' => 'alice@example.test'], null, 429);
    }

    public function testResetRequestsForAnUnknownAddressHitTheSameLimit(): void
    {
        // La réponse ne doit pas trahir l'existence du compte : mêmes statuts que pour une adresse connue.
        for ($i = 0; $i < 3; $i++) {
            $this->call('POST', '/auth/password/forgot', ['email' => 'inconnu@example.test']);
        }
        $this->call('POST', '/auth/password/forgot', ['email' => 'inconnu@example.test'], null, 429);
        self::assertSame([], $this->mailer->sent);
    }

    public function testWithoutMailTransportTheFeaturesAreClosedButAccountsWork(): void
    {
        $kernel = new Kernel($this->db, $this->clock, 0, true, new NullMailer());
        [$status, $health] = $kernel->handle('GET', '/api/v1/health');
        self::assertSame(200, $status);
        self::assertFalse($health['email']);
        [$status, $registered] = $kernel->handle('POST', '/api/v1/auth/register', [], [
            'email' => 'carla@example.test', 'username' => 'carla', 'password' => 'secret-carla-123',
        ], null, '127.0.0.1');
        self::assertSame(200, $status);
        [$status] = $kernel->handle('POST', '/api/v1/auth/password/forgot', [], ['email' => 'carla@example.test'], null, '127.0.0.1');
        self::assertSame(503, $status);
        [$status] = $kernel->handle('POST', '/api/v1/me/email/send-code', [], [], $registered['token'], '127.0.0.1');
        self::assertSame(503, $status);
    }

    public function testFailingTransportDoesNotBlockRegistrationNorRevealAccounts(): void
    {
        $failing = new class implements Mailer {
            public function isAvailable(): bool
            {
                return true;
            }

            public function send(string $to, string $subject, string $body): void
            {
                throw new \RuntimeException('panne');
            }
        };
        $kernel = new Kernel($this->db, $this->clock, 0, true, $failing);
        [$status, $registered] = $kernel->handle('POST', '/api/v1/auth/register', [], [
            'email' => 'dora@example.test', 'username' => 'dora', 'password' => 'secret-dora-123',
        ], null, '127.0.0.1');
        self::assertSame(200, $status);
        [$status] = $kernel->handle('POST', '/api/v1/auth/password/forgot', [], ['email' => 'dora@example.test'], null, '127.0.0.1');
        self::assertSame(200, $status);
        [$status, $body] = $kernel->handle('POST', '/api/v1/me/email/send-code', [], [], $registered['token'], '127.0.0.1');
        self::assertSame(503, $status);
        self::assertSame('mail_failed', $body['error']['code']);
    }

    /** Joue une partie classée 3+2 gagnée par les noirs. @return array{0: string, 1: string} [jeton blancs, jeton noirs] */
    private function ratedGame(string $a, string $b): array
    {
        $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 2000], $a);
        $id = $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 2000], $b)['gameId'];
        // Classements éloignés : la fenêtre d'appariement s'élargit avec l'attente.
        for ($i = 0; $id === null && $i < 60; $i++) {
            $this->clock->advance(5_000);
            $this->call('GET', '/seeks/current', [], $a);
            $id = $this->call('GET', '/seeks/current', [], $b)['gameId'];
        }
        self::assertNotNull($id);
        [$white, $black] = $this->call('GET', "/games/$id", [], $a)['game']['you'] === 'w' ? [$a, $b] : [$b, $a];
        foreach (['f2f3', 'e7e5', 'g2g4', 'd8h4'] as $i => $uci) {
            $this->call('POST', "/games/$id/move", ['uci' => $uci, 'ply' => $i], $i % 2 === 0 ? $white : $black);
        }

        return [$white, $black];
    }

    public function testRatingHistoryGainsOnePointPerRatedGame(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $empty = $this->call('GET', '/me/ratings/history', [], $a, 200, ['category' => 'blitz']);
        self::assertSame([], $empty['points']);
        self::assertSame(1500, $empty['initialRating']);

        [$white, $black] = $this->ratedGame($a, $b);
        $this->clock->advance(60_000);
        $c = $this->signUp('carla');
        $this->ratedGame($a, $c);

        $history = $this->call('GET', '/me/ratings/history', [], $a, 200, ['category' => 'blitz']);
        self::assertSame([1, 2], array_column($history['points'], 'games'));
        self::assertGreaterThanOrEqual(60_000, $history['points'][1]['at'] - $history['points'][0]['at']);
        // Le dernier point est le classement affiché sur le profil.
        self::assertSame($this->call('GET', '/me', [], $a)['user']['ratings']['blitz']['rating'], $history['points'][1]['rating']);
        self::assertCount(1, $this->call('GET', '/me/ratings/history', [], $b, 200, ['category' => 'blitz'])['points']);
        // Le perdant de la première partie est passé sous 1500, le gagnant au-dessus.
        self::assertLessThan(1500, $this->call('GET', '/me/ratings/history', [], $white, 200, ['category' => 'blitz'])['points'][0]['rating']);
        self::assertGreaterThan(1500, $this->call('GET', '/me/ratings/history', [], $black, 200, ['category' => 'blitz'])['points'][0]['rating']);

        // Les autres cadences restent vides ; une cadence inconnue est refusée.
        self::assertSame([], $this->call('GET', '/me/ratings/history', [], $a, 200, ['category' => 'rapid'])['points']);
        $this->call('GET', '/me/ratings/history', [], $a, 422, ['category' => 'éclair']);
        $this->call('GET', '/me/ratings/history', [], null, 401, ['category' => 'blitz']);

        // La suppression du compte efface les codes.
        $this->call('POST', '/me/delete', ['password' => 'secret-alice-123'], $a);
        self::assertSame(0, (int) $this->db->one("SELECT COUNT(*) AS n FROM email_codes c JOIN users u ON u.id = c.user_id WHERE u.deleted_at IS NOT NULL")['n']);
    }
}
