<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Auth\AppleTokenClient;
use ChessArena\Auth\OidcIdTokenVerifier;
use ChessArena\Kernel;
use ChessArena\Mail\ArrayMailer;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** « Se connecter avec Apple » : vérification du jeton, création de compte, révocation à la suppression. */
final class AppleSignInTest extends TestCase
{
    private const BUNDLE = 'test.chessarena.app';

    private Database $db;
    private FakeClock $clock;
    /** @var \OpenSSLAsymmetricKey */
    private $rsaKey;
    /** @var array<string, array{n: string, e: string}> */
    private array $keys = [];
    /** @var \OpenSSLAsymmetricKey */
    private $teamKey;
    /** @var list<array{0: string, 1: array<string, string>}> */
    private array $posts = [];
    private int $revokeStatus = 200;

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
        $this->clock = new FakeClock();
        $this->rsaKey = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
        $rsa = openssl_pkey_get_details($this->rsaKey)['rsa'];
        $this->keys['apple-key'] = ['n' => self::b64($rsa['n']), 'e' => self::b64($rsa['e'])];
        $this->teamKey = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1']);
    }

    private function kernel(bool $withTokens = true): Kernel
    {
        $verifier = OidcIdTokenVerifier::apple([self::BUNDLE], fn (bool $refresh): array => $this->keys, $this->clock);
        $tokens = $withTokens ? $this->tokenClient() : null;

        return new Kernel($this->db, $this->clock, 0, true, new ArrayMailer(), null, $verifier, $tokens);
    }

    private function tokenClient(): AppleTokenClient
    {
        openssl_pkey_export($this->teamKey, $pem);

        return new AppleTokenClient(self::BUNDLE, 'TEAM123456', 'KEY1234567', $pem, $this->clock, function (string $url, array $fields): array {
            $this->posts[] = [$url, $fields];
            if (str_ends_with($url, '/auth/token')) {
                return $fields['code'] === 'good-code' ? [200, '{"refresh_token":"refresh-abc","access_token":"x"}'] : [400, '{"error":"invalid_grant"}'];
            }

            return [$this->revokeStatus, ''];
        });
    }

    private static function b64(string $bytes): string
    {
        return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
    }

    /** @param array<string, mixed> $overrides */
    private function token(array $overrides = []): string
    {
        $now = intdiv($this->clock->nowMs(), 1000);
        $claims = $overrides + [
            'iss' => 'https://appleid.apple.com', 'aud' => self::BUNDLE, 'sub' => '001234.abcdef0123456789abcdef0123456789.1234',
            'email' => 'x7k2p9@privaterelay.appleid.com', 'email_verified' => 'true', 'is_private_email' => 'true',
            'nonce' => 'nonce-1', 'iat' => $now, 'exp' => $now + 600,
        ];
        $signed = self::b64((string) json_encode(['alg' => 'RS256', 'kid' => 'apple-key'])) . '.' . self::b64((string) json_encode($claims));
        openssl_sign($signed, $signature, $this->rsaKey, OPENSSL_ALGO_SHA256);

        return $signed . '.' . self::b64($signature);
    }

    /**
     * @param array<string, mixed> $body
     * @return array<string, mixed>
     */
    private function call(Kernel $kernel, string $path, array $body = [], ?string $token = null, int $expect = 200, string $method = 'POST'): array
    {
        [$status, $payload] = $kernel->handle($method, '/api/v1' . $path, [], $body, $token, '127.0.0.1');
        self::assertSame($expect, $status, (string) json_encode($payload, JSON_UNESCAPED_UNICODE));

        return $payload;
    }

    public function testHealthAnnouncesApple(): void
    {
        self::assertTrue($this->call($this->kernel(), '/health', method: 'GET')['apple']);
        $closed = new Kernel($this->db, $this->clock, 0, true, new ArrayMailer());
        self::assertFalse($this->call($closed, '/health', method: 'GET')['apple']);
        $refused = $this->call($closed, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1'], null, 503);
        self::assertSame('apple_unavailable', $refused['error']['code']);
    }

    public function testFirstSignInCreatesAnAccountNamedByTheAppAndLaterSignInsFindIt(): void
    {
        $kernel = $this->kernel();
        $first = $this->call($kernel, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1', 'name' => 'Ada Lovelace']);
        self::assertTrue($first['created']);
        self::assertSame('AdaLovelace', $first['user']['username']);
        self::assertSame('x7k2p9@privaterelay.appleid.com', $first['user']['email']);
        self::assertFalse($first['user']['hasPassword']);
        self::assertTrue($first['user']['emailVerified']);

        // Les connexions suivantes n'apportent plus de nom : le même compte revient.
        $again = $this->call($kernel, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1']);
        self::assertFalse($again['created']);
        self::assertSame($first['user']['id'], $again['user']['id']);
    }

    public function testWithoutANameTheUsernameFallsBack(): void
    {
        $result = $this->call($this->kernel(), '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1']);
        self::assertSame('Joueur', $result['user']['username']);
    }

    public function testRefusesTokensFromAnotherIssuerAudienceOrNonce(): void
    {
        $kernel = $this->kernel();
        foreach ([['iss' => 'https://accounts.google.com'], ['aud' => 'another.app'], ['nonce' => 'other'], ['exp' => 1]] as $overrides) {
            $refused = $this->call($kernel, '/auth/apple', ['idToken' => $this->token($overrides), 'nonce' => 'nonce-1'], null, 401);
            self::assertSame('apple_token_invalid', $refused['error']['code']);
        }
        $noEmail = $this->call($kernel, '/auth/apple', ['idToken' => $this->token(['email' => '']), 'nonce' => 'nonce-1'], null, 401);
        self::assertSame('apple_email_unverified', $noEmail['error']['code']);
        self::assertSame(0, (int) $this->db->one('SELECT COUNT(*) AS n FROM users')['n']);
    }

    public function testAuthorizationCodeIsExchangedAndTheTokenRevokedOnDeletion(): void
    {
        $kernel = $this->kernel();
        $session = $this->call($kernel, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1', 'authorizationCode' => 'good-code']);
        self::assertSame('https://appleid.apple.com/auth/token', $this->posts[0][0]);
        self::assertSame(self::BUNDLE, $this->posts[0][1]['client_id']);
        self::assertSame('refresh-abc', $this->db->one('SELECT refresh_token FROM apple_tokens')['refresh_token']);

        $this->call($kernel, '/me/delete', [], $session['token']);
        self::assertSame('https://appleid.apple.com/auth/revoke', $this->posts[1][0]);
        self::assertSame('refresh-abc', $this->posts[1][1]['token']);
        self::assertNull($this->db->one('SELECT user_id FROM apple_tokens'));
        self::assertNull($this->db->one("SELECT user_id FROM user_identities WHERE provider = 'apple'"));
    }

    public function testARefusedCodeOrAFailedRevocationNeverBlocksTheUser(): void
    {
        $kernel = $this->kernel();
        $session = $this->call($kernel, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1', 'authorizationCode' => 'bad-code']);
        self::assertNull($this->db->one('SELECT user_id FROM apple_tokens'));

        $this->call($kernel, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1', 'authorizationCode' => 'good-code']);
        $this->revokeStatus = 500;
        $log = ini_set('error_log', '/dev/null');
        $this->call($kernel, '/me/delete', [], $session['token']);
        ini_set('error_log', (string) $log);
        self::assertNull($this->db->one('SELECT user_id FROM apple_tokens'));
        self::assertSame('Compte supprimé', $this->db->one('SELECT username FROM users')['username']);
    }

    public function testWithoutTheTeamKeyNothingIsExchanged(): void
    {
        $kernel = $this->kernel(withTokens: false);
        $session = $this->call($kernel, '/auth/apple', ['idToken' => $this->token(), 'nonce' => 'nonce-1', 'authorizationCode' => 'good-code']);
        self::assertSame([], $this->posts);
        self::assertNull($this->db->one('SELECT user_id FROM apple_tokens'));
        $this->call($kernel, '/me/delete', [], $session['token']);
    }

    public function testClientSecretIsAnEs256JwtSignedByTheTeamKey(): void
    {
        [$header, $claims, $signature] = explode('.', $this->tokenClient()->clientSecret());
        self::assertSame(['alg' => 'ES256', 'kid' => 'KEY1234567'], json_decode((string) base64_decode(strtr($header, '-_', '+/')), true));
        $payload = json_decode((string) base64_decode(strtr($claims, '-_', '+/')), true);
        self::assertSame('TEAM123456', $payload['iss']);
        self::assertSame(self::BUNDLE, $payload['sub']);
        self::assertSame('https://appleid.apple.com', $payload['aud']);
        self::assertSame(300, $payload['exp'] - $payload['iat']);

        $raw = (string) base64_decode(strtr($signature, '-_', '+/'));
        self::assertSame(64, strlen($raw));
        $integer = static function (string $bytes): string {
            $bytes = ltrim($bytes, "\x00");
            $bytes = (ord($bytes[0]) & 0x80) !== 0 ? "\x00" . $bytes : $bytes;

            return "\x02" . chr(strlen($bytes)) . $bytes;
        };
        $sequence = $integer(substr($raw, 0, 32)) . $integer(substr($raw, 32));
        $der = "\x30" . chr(strlen($sequence)) . $sequence;
        $public = openssl_pkey_get_details($this->teamKey)['key'];
        self::assertSame(1, openssl_verify($header . '.' . $claims, $der, $public, OPENSSL_ALGO_SHA256));
    }
}
