<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Auth\OidcIdTokenVerifier;
use ChessArena\Kernel;
use ChessArena\Mail\ArrayMailer;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** Connexion avec Google : vérification du jeton, création et rattachement de compte. */
final class GoogleSignInTest extends TestCase
{
    private const CLIENT = 'test-client.apps.googleusercontent.com';

    private Database $db;
    private Kernel $kernel;
    private FakeClock $clock;
    private ArrayMailer $mailer;
    /** @var \OpenSSLAsymmetricKey */
    private $privateKey;
    /** @var array<string, array{n: string, e: string}> */
    private array $keys = [];
    private int $keyFetches = 0;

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
        [$this->privateKey, $this->keys['key-1']] = self::keyPair();
        $verifier = OidcIdTokenVerifier::google([self::CLIENT], function (bool $refresh): array {
            $this->keyFetches++;

            return $this->keys;
        }, $this->clock);
        $this->kernel = new Kernel($this->db, $this->clock, 0, true, $this->mailer, $verifier);
    }

    /** @return array{0: \OpenSSLAsymmetricKey, 1: array{n: string, e: string}} */
    private static function keyPair(): array
    {
        $key = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
        self::assertNotFalse($key);
        $rsa = openssl_pkey_get_details($key)['rsa'];

        return [$key, ['n' => self::b64($rsa['n']), 'e' => self::b64($rsa['e'])]];
    }

    private static function b64(string $bytes): string
    {
        return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
    }

    /** @param array<string, mixed> $overrides */
    private function token(array $overrides = [], string $kid = 'key-1', mixed $key = null, string $alg = 'RS256'): string
    {
        $now = intdiv($this->clock->nowMs(), 1000);
        $claims = $overrides + [
            'iss' => 'https://accounts.google.com', 'aud' => self::CLIENT, 'sub' => '1094857362',
            'email' => 'Ada@Example.test', 'email_verified' => true, 'name' => 'Ada Lovelace',
            'nonce' => 'nonce-1', 'iat' => $now, 'exp' => $now + 3600,
        ];
        $signed = self::b64((string) json_encode(['alg' => $alg, 'kid' => $kid, 'typ' => 'JWT'])) . '.' . self::b64((string) json_encode($claims));
        openssl_sign($signed, $signature, $key ?? $this->privateKey, OPENSSL_ALGO_SHA256);

        return $signed . '.' . self::b64($signature);
    }

    /** @return array<string, mixed> */
    private function call(string $method, string $path, array $body = [], ?string $token = null, int $expect = 200): array
    {
        [$status, $payload] = $this->kernel->handle($method, '/api/v1' . $path, [], $body, $token, '127.0.0.1');
        self::assertSame($expect, $status, json_encode($payload, JSON_UNESCAPED_UNICODE));

        return $payload;
    }

    /** @param array<string, mixed> $overrides */
    private function google(array $overrides = [], int $expect = 200, string $nonce = 'nonce-1'): array
    {
        return $this->call('POST', '/auth/google', ['idToken' => $this->token($overrides), 'nonce' => $nonce], null, $expect);
    }

    public function testHealthAnnouncesGoogle(): void
    {
        self::assertTrue($this->call('GET', '/health')['google']);
        $closed = new Kernel($this->db, $this->clock, 0, true, $this->mailer);
        [, $health] = $closed->handle('GET', '/api/v1/health');
        self::assertFalse($health['google']);
        [$status, $payload] = $closed->handle('POST', '/api/v1/auth/google', [], ['idToken' => $this->token(), 'nonce' => 'nonce-1']);
        self::assertSame(503, $status);
        self::assertSame('google_unavailable', $payload['error']['code']);
    }

    public function testFirstSignInCreatesAVerifiedAccountWithoutPassword(): void
    {
        $first = $this->google();
        self::assertTrue($first['created']);
        self::assertSame('ada@example.test', $first['user']['email']);
        self::assertSame('AdaLovelace', $first['user']['username']);
        self::assertTrue($first['user']['emailVerified']);
        self::assertFalse($first['user']['hasPassword']);
        self::assertSame([], $this->mailer->sent, 'Aucun code à envoyer : Google atteste déjà l\'adresse.');
        self::assertSame($first['user']['id'], $this->call('GET', '/me', [], $first['token'])['user']['id']);

        $second = $this->google(['email' => 'renamed@example.test']);
        self::assertFalse($second['created']);
        self::assertSame($first['user']['id'], $second['user']['id'], 'Le compte suit l\'identifiant Google, pas l\'adresse.');
        self::assertSame(1, (int) $this->db->one('SELECT COUNT(*) AS n FROM users')['n']);
    }

    public function testUsernameFallsBackAndAvoidsCollisions(): void
    {
        $this->call('POST', '/auth/register', ['email' => 'other@example.test', 'username' => 'adalovelace', 'password' => 'secret-other-123']);
        $taken = $this->google();
        self::assertMatchesRegularExpression('/^AdaLovelace\d{2,5}$/', $taken['user']['username']);
        $nameless = $this->google(['sub' => '22', 'email' => 'x@example.test', 'name' => '☺ !']);
        self::assertStringStartsWith('Joueur', $nameless['user']['username']);
    }

    public function testLinksToAVerifiedAccountAndKeepsItsPassword(): void
    {
        $registered = $this->call('POST', '/auth/register', ['email' => 'ada@example.test', 'username' => 'Ada', 'password' => 'secret-ada-123']);
        self::assertSame(1, preg_match('/\b(\d{6})\b/', end($this->mailer->sent)['body'], $m));
        $this->call('POST', '/me/email/verify', ['code' => $m[1]], $registered['token']);

        $signedIn = $this->google();
        self::assertFalse($signedIn['created']);
        self::assertSame($registered['user']['id'], $signedIn['user']['id']);
        self::assertTrue($signedIn['user']['hasPassword']);
        $this->call('GET', '/me', [], $registered['token']);
        $this->call('POST', '/auth/login', ['email' => 'ada@example.test', 'password' => 'secret-ada-123']);
    }

    public function testLinkingAnUnverifiedAccountDropsItsPasswordAndSessions(): void
    {
        // Quelqu'un a ouvert un compte avec l'adresse d'autrui, sans jamais la vérifier.
        $squatter = $this->call('POST', '/auth/register', ['email' => 'ada@example.test', 'username' => 'Ada', 'password' => 'secret-squat-123']);

        $owner = $this->google();
        self::assertSame($squatter['user']['id'], $owner['user']['id']);
        self::assertFalse($owner['user']['hasPassword']);
        self::assertTrue($owner['user']['emailVerified']);
        $this->call('GET', '/me', [], $squatter['token'], 401);
        $this->call('POST', '/auth/login', ['email' => 'ada@example.test', 'password' => 'secret-squat-123'], null, 401);
        $this->call('GET', '/me', [], $owner['token']);
    }

    public function testRefusesForgedOrMisaddressedTokens(): void
    {
        [$otherKey] = self::keyPair();
        $now = intdiv($this->clock->nowMs(), 1000);
        $bad = [
            'signature d\'une autre clé' => $this->token([], 'key-1', $otherKey),
            'clé inconnue' => $this->token([], 'key-9'),
            'autre application' => $this->token(['aud' => 'someone-else.apps.googleusercontent.com']),
            'autre émetteur' => $this->token(['iss' => 'https://accounts.example.test']),
            'expiré' => $this->token(['iat' => $now - 7200, 'exp' => $now - 3600]),
            'nonce différent' => $this->token(['nonce' => 'nonce-2']),
            'sans nonce' => $this->token(['nonce' => null]),
            'algorithme none' => $this->token([], 'key-1', null, 'none'),
            'pas un jeton' => 'abc.def',
        ];
        foreach ($bad as $label => $token) {
            [$status, $payload] = $this->kernel->handle('POST', '/api/v1/auth/google', [], ['idToken' => $token, 'nonce' => 'nonce-1'], null, '10.0.0.' . random_int(1, 250));
            self::assertSame(401, $status, $label);
            self::assertSame('google_token_invalid', $payload['error']['code'], $label);
        }
        // Charge utile modifiée après signature.
        [$head, , $signature] = explode('.', $this->token());
        $tampered = $head . '.' . self::b64((string) json_encode(['iss' => 'https://accounts.google.com', 'aud' => self::CLIENT, 'sub' => '666',
            'email' => 'eve@example.test', 'email_verified' => true, 'nonce' => 'nonce-1', 'exp' => $now + 3600])) . '.' . $signature;
        $this->call('POST', '/auth/google', ['idToken' => $tampered, 'nonce' => 'nonce-1'], null, 401);

        $unverified = $this->google(['email_verified' => false], 401);
        self::assertSame('google_email_unverified', $unverified['error']['code']);
        self::assertSame(0, (int) $this->db->one('SELECT COUNT(*) AS n FROM users')['n']);
    }

    public function testRotatedKeyIsFetchedOutsideTheCache(): void
    {
        [$newKey, $jwk] = self::keyPair();
        $verifier = OidcIdTokenVerifier::google([self::CLIENT], fn (bool $refresh): array => $refresh ? ['key-2' => $jwk] : $this->keys, $this->clock);
        $identity = $verifier->verify($this->token([], 'key-2', $newKey), 'nonce-1');
        self::assertSame('1094857362', $identity['subject']);
    }

    public function testPasswordlessAccountCanBeDeletedAndRecreated(): void
    {
        $first = $this->google();
        $this->call('POST', '/me/delete', [], $first['token']);
        $this->call('GET', '/me', [], $first['token'], 401);
        self::assertSame(0, (int) $this->db->one('SELECT COUNT(*) AS n FROM user_identities')['n']);

        $again = $this->google();
        self::assertTrue($again['created']);
        self::assertNotSame($first['user']['id'], $again['user']['id']);
    }

    public function testAccountWithPasswordStillNeedsItToBeDeleted(): void
    {
        $registered = $this->call('POST', '/auth/register', ['email' => 'bob@example.test', 'username' => 'Bob', 'password' => 'secret-bob-123']);
        $this->call('POST', '/me/delete', [], $registered['token'], 403);
        $this->call('POST', '/me/delete', ['password' => 'wrong-password'], $registered['token'], 403);
        $this->call('POST', '/me/delete', ['password' => 'secret-bob-123'], $registered['token']);
    }

    public function testProviderKeysAreCachedInTheirOwnFolder(): void
    {
        $folder = sys_get_temp_dir() . '/chessarena-test-' . bin2hex(random_bytes(6));
        $calls = 0;
        $keys = OidcIdTokenVerifier::remoteKeys('https://exemple.test/cles', "$folder/google.json", $this->clock, function () use (&$calls): string {
            $calls++;

            return (string) json_encode(['keys' => [['kty' => 'RSA', 'kid' => 'key-1'] + $this->keys['key-1']]]);
        });
        try {
            self::assertSame(['key-1' => $this->keys['key-1']], $keys(false));
            self::assertSame(0o700, fileperms($folder) & 0o777);
            self::assertSame(['key-1' => $this->keys['key-1']], $keys(false));
            self::assertSame(1, $calls, 'Relues depuis le cache.');
        } finally {
            @unlink("$folder/google.json");
            @rmdir($folder);
        }
        self::assertStringNotContainsString('sys_get_temp_dir', (string) file_get_contents(dirname(__DIR__) . '/public/index.php'));
    }
}
