<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Push\ApnsSender;
use ChessArena\Push\CredentialCache;
use ChessArena\Push\FcmSender;
use ChessArena\Push\PushNotification;
use ChessArena\Push\PushSender;
use ChessArena\Service\SocialService;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** Service de notification factice : retient ce qui lui est confié. */
final class RecordingSender implements PushSender
{
    /** @var list<array{token: string, environment: string, notification: PushNotification}> */
    public array $sent = [];
    public bool $available = true;
    /** @var array<string, string> résultat imposé par jeton */
    public array $results = [];

    public function isAvailable(): bool
    {
        return $this->available;
    }

    public function send(string $token, string $environment, PushNotification $notification): string
    {
        $this->sent[] = ['token' => $token, 'environment' => $environment, 'notification' => $notification];

        return $this->results[$token] ?? self::SENT;
    }
}

/** Notifications distantes : appareils, déclencheurs, réglages et formats envoyés à Apple et à Google. */
final class PushTest extends TestCase
{
    private const ALL = ['message', 'friend', 'challenge', 'your_turn'];
    private const IOS_TOKEN = 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90';

    private Kernel $kernel;
    private Database $db;
    private FakeClock $clock;
    private RecordingSender $ios;
    private RecordingSender $android;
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
        $this->android = new RecordingSender();
        $this->kernel = new Kernel($this->db, $this->clock, 0, true, pushSenders: ['ios' => $this->ios, 'android' => $this->android]);
    }

    /** Comme le point d'entrée : la requête, puis l'envoi de ce qu'elle a déposé. */
    private function call(string $method, string $path, array $body = [], ?string $token = null, int $expect = 200): array
    {
        [$status, $payload] = $this->kernel->handle($method, '/api/v1' . $path, [], $body, $token, '127.0.0.1');
        self::assertSame($expect, $status, json_encode($payload, JSON_UNESCAPED_UNICODE));
        $this->kernel->deliverNotifications();

        return $payload;
    }

    private function signUp(string $name): string
    {
        $answer = $this->call('POST', '/auth/register', ['email' => "$name@example.test", 'username' => $name, 'password' => "secret-$name-123"]);
        $this->ids[$name] = $answer['user']['id'];

        return $answer['token'];
    }

    private function device(string $session, string $token, string $platform = 'android', array $families = self::ALL, string $environment = 'production'): void
    {
        self::assertSame(['ok' => true], $this->call('PUT', '/me/devices', ['token' => $token, 'platform' => $platform, 'environment' => $environment, 'families' => $families], $session));
    }

    /** @return array{0: string, 1: string} alice et bruno, amis ; ce qui a été envoyé jusque-là est oublié */
    private function friends(): array
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/friends/' . $this->ids['alice'] . '/accept', [], $b);
        $this->ios->sent = $this->android->sent = [];

        return [$a, $b];
    }

    /** @return list<string> types envoyés à ce service */
    private static function kinds(RecordingSender $sender): array
    {
        return array_map(static fn (array $sent): string => $sent['notification']->kind, $sender->sent);
    }

    public function testHealthAnnouncesWhichPlatformsCanSend(): void
    {
        self::assertSame(['ios' => true, 'android' => true], $this->call('GET', '/health')['push']);
        $this->ios->available = false;
        self::assertSame(['ios' => false, 'android' => true], $this->call('GET', '/health')['push']);

        $closed = new Kernel($this->db, $this->clock, 0, true);
        self::assertSame(['ios' => false, 'android' => false], $closed->handle('GET', '/api/v1/health')[1]['push']);
    }

    public function testDeviceRegistrationIsValidated(): void
    {
        $a = $this->signUp('alice');
        $this->call('PUT', '/me/devices', ['token' => 't', 'platform' => 'android', 'families' => []], null, 401);
        foreach ([
            ['token' => '', 'platform' => 'android', 'families' => []],
            ['token' => str_repeat('x', 4097), 'platform' => 'android', 'families' => []],
            ['token' => 't', 'platform' => 'windows', 'families' => []],
            ['token' => 't', 'platform' => 'android'],
            ['token' => 't', 'platform' => 'android', 'families' => ['publicité']],
            ['token' => 't', 'platform' => 'android', 'families' => [3]],
            ['token' => ['t'], 'platform' => 'android', 'families' => []],
        ] as $body) {
            self::assertSame('invalid_device', $this->call('PUT', '/me/devices', $body, $a, 422)['error']['code']);
        }
        self::assertSame([], $this->db->all('SELECT * FROM push_devices'));
    }

    public function testFriendRequestAndAcceptanceNotifyTheOtherPlayer(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->device($a, 'jeton-alice');
        $this->device($b, self::IOS_TOKEN, 'ios', self::ALL, 'sandbox');

        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        self::assertCount(1, $this->ios->sent);
        self::assertSame(self::IOS_TOKEN, $this->ios->sent[0]['token']);
        self::assertSame('sandbox', $this->ios->sent[0]['environment']);
        $request = $this->ios->sent[0]['notification'];
        self::assertSame('push_friend_request_title', $request->titleKey);
        self::assertSame('push_friend_request_body', $request->bodyKey);
        self::assertSame(['alice'], $request->bodyArgs);
        self::assertSame(['kind' => 'friend_request', 'userId' => $this->ids['alice']], $request->data);
        self::assertSame([], $this->android->sent, 'celui qui agit ne reçoit rien');

        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a); // demande déjà en attente
        self::assertCount(1, $this->ios->sent);

        $this->call('POST', '/friends/' . $this->ids['alice'] . '/accept', [], $b);
        self::assertSame(['friend_accept'], self::kinds($this->android));
        self::assertSame(['bruno'], $this->android->sent[0]['notification']->bodyArgs);
        self::assertSame($this->ids['bruno'], $this->android->sent[0]['notification']->data['userId']);
    }

    public function testCrossedRequestCountsAsAcceptance(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->device($a, 'jeton-alice');
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/friends', ['userId' => $this->ids['alice']], $b);
        self::assertSame(['friend_accept'], self::kinds($this->android));
    }

    public function testMessageCarriesSenderNameAndShortenedText(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'jeton-bruno');
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'On rejoue ce soir ?'], $a);
        $message = $this->android->sent[0]['notification'];
        self::assertSame(['message', 'alice', 'On rejoue ce soir ?', null], [$message->kind, $message->title, $message->body, $message->titleKey]);
        self::assertSame(['kind' => 'message', 'userId' => $this->ids['alice']], $message->data);

        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => str_repeat('é', 300)], $a);
        $long = $this->android->sent[1]['notification']->body;
        self::assertSame(140, mb_strlen($long));
        self::assertStringEndsWith('é…', $long);
    }

    public function testRefusedRequestSendsNothing(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->device($b, 'jeton-bruno');
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a, 403); // pas encore amis
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/friends/' . $this->ids['alice'] . '/accept', [], $b);
        $this->android->sent = [];
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => ''], $a, 422);
        self::assertSame([], $this->android->sent);
    }

    public function testChallengeAndItsAcceptance(): void
    {
        [$a, $b] = $this->friends();
        $this->device($a, 'jeton-alice');
        $this->device($b, 'jeton-bruno');
        $id = $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 300_000, 'incrementMs' => 3000], $a)['challenge']['id'];
        $challenge = $this->android->sent[0]['notification'];
        self::assertSame('jeton-bruno', $this->android->sent[0]['token']);
        self::assertSame(['push_challenge_title', 'push_challenge_body', ['alice', '5+3']], [$challenge->titleKey, $challenge->bodyKey, $challenge->bodyArgs]);
        self::assertSame(['kind' => 'challenge', 'userId' => $this->ids['alice'], 'challengeId' => $id], $challenge->data);

        $gameId = $this->call('POST', "/challenges/$id/accept", [], $b)['challenge']['gameId'];
        self::assertSame('jeton-alice', $this->android->sent[1]['token']);
        self::assertSame(['kind' => 'challenge_accept', 'userId' => $this->ids['bruno'], 'gameId' => $gameId], $this->android->sent[1]['notification']->data);
        self::assertSame(['bruno'], $this->android->sent[1]['notification']->bodyArgs);
    }

    public function testTimeControlLabel(): void
    {
        self::assertSame('5+3', SocialService::timeControlLabel(300_000, 3000));
        self::assertSame('10+0', SocialService::timeControlLabel(600_000, 0));
        self::assertSame('0,5+0', SocialService::timeControlLabel(30_000, 0));
    }

    public function testYourTurnOnlyReachesAPlayerWhoIsAway(): void
    {
        [$a, $b] = $this->friends();
        $this->device($a, 'jeton-alice');
        $this->device($b, 'jeton-bruno');
        $id = $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 600_000, 'incrementMs' => 0], $a)['challenge']['id'];
        $gameId = $this->call('POST', "/challenges/$id/accept", [], $b)['challenge']['gameId'];
        $game = $this->call('GET', "/games/$gameId", [], $a)['game'];
        [$white, $black] = $game['white']['id'] === $this->ids['alice'] ? [$a, $b] : [$b, $a];
        [$whiteName, $blackToken] = $white === $a ? ['alice', 'jeton-bruno'] : ['bruno', 'jeton-alice'];
        $this->android->sent = [];

        $this->call('POST', "/games/$gameId/move", ['uci' => 'e2e4', 'ply' => 0], $white);
        self::assertSame([], $this->android->sent, "l'adversaire vient d'être vu : il a la partie sous les yeux");

        $this->call('POST', "/games/$gameId/move", ['uci' => 'e7e5', 'ply' => 1], $black);
        $this->clock->advance(61_000);
        $this->call('POST', "/games/$gameId/move", ['uci' => 'g1f3', 'ply' => 2], $white);
        self::assertSame(['your_turn'], self::kinds($this->android));
        self::assertSame($blackToken, $this->android->sent[0]['token']);
        $turn = $this->android->sent[0]['notification'];
        self::assertSame(['push_your_turn_title', 'push_your_turn_body', [$whiteName]], [$turn->titleKey, $turn->bodyKey, $turn->bodyArgs]);
        self::assertSame($gameId, $turn->data['gameId']);

        // Le même coup renvoyé après une coupure réseau ne notifie pas une seconde fois.
        $this->clock->advance(61_000);
        $this->call('POST', "/games/$gameId/move", ['uci' => 'g1f3', 'ply' => 2], $white);
        self::assertCount(1, $this->android->sent);
        // Un coup refusé non plus.
        $this->call('POST', "/games/$gameId/move", ['uci' => 'a2a3', 'ply' => 3], $white, 409);
        self::assertCount(1, $this->android->sent);
    }

    public function testNoYourTurnWhenTheMoveEndsTheGame(): void
    {
        [$a, $b] = $this->friends();
        $this->device($a, 'jeton-alice');
        $this->device($b, 'jeton-bruno');
        $id = $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 600_000, 'incrementMs' => 0], $a)['challenge']['id'];
        $gameId = $this->call('POST', "/challenges/$id/accept", [], $b)['challenge']['gameId'];
        [$white, $black] = $this->call('GET', "/games/$gameId", [], $a)['game']['white']['id'] === $this->ids['alice'] ? [$a, $b] : [$b, $a];
        $this->android->sent = [];
        foreach (['f2f3', 'e7e5', 'g2g4'] as $ply => $uci) {
            $this->call('POST', "/games/$gameId/move", ['uci' => $uci, 'ply' => $ply], $ply % 2 === 0 ? $white : $black);
        }
        $this->clock->advance(61_000);
        $mate = $this->call('POST', "/games/$gameId/move", ['uci' => 'd8h4', 'ply' => 3], $black)['game'];
        self::assertSame('finished', $mate['status']);
        self::assertSame([], $this->android->sent);
    }

    public function testMutedFamiliesAndClosedPlatformsAreSkipped(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'jeton-bruno', 'android', ['challenge']);
        $this->device($b, self::IOS_TOKEN, 'ios', ['message', 'challenge']);
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        self::assertSame([], $this->android->sent);
        self::assertSame(['message'], self::kinds($this->ios));

        $this->ios->available = false;
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 60_000, 'incrementMs' => 0], $a);
        self::assertSame(['challenge'], self::kinds($this->android));
        self::assertSame(['message'], self::kinds($this->ios), 'plate-forme fermée : rien ne lui est confié');

        // Un nouvel enregistrement du même jeton remplace ses réglages.
        $this->device($b, 'jeton-bruno', 'android', []);
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 60_000, 'incrementMs' => 0], $a);
        self::assertCount(1, $this->android->sent);
        self::assertCount(2, $this->db->all('SELECT * FROM push_devices'));
    }

    public function testTokenFollowsTheLastAccountAndLeavesOnUnregister(): void
    {
        [$a, $b] = $this->friends();
        $c = $this->signUp('chloe');
        $this->device($b, 'téléphone');
        $this->device($c, 'téléphone'); // chloé se connecte sur le téléphone de bruno
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        self::assertSame([], $this->android->sent, 'bruno ne possède plus ce téléphone');
        self::assertSame([['user_id' => $this->ids['chloe']]], $this->db->all('SELECT user_id FROM push_devices'));

        $this->call('DELETE', '/me/devices', ['token' => 'téléphone'], $b); // pas le sien : sans effet
        self::assertCount(1, $this->db->all('SELECT * FROM push_devices'));
        $this->call('DELETE', '/me/devices', ['token' => 'téléphone'], $c);
        $this->call('DELETE', '/me/devices', ['token' => 'téléphone'], $c); // inconnu : sans erreur
        self::assertSame([], $this->db->all('SELECT * FROM push_devices'));
    }

    public function testExpiredTokenIsForgottenAndFailureIsKept(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'périmé');
        $this->clock->advance(1);
        $this->device($b, 'en-panne');
        $this->android->results = ['périmé' => PushSender::GONE, 'en-panne' => PushSender::FAILED];
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        self::assertCount(2, $this->android->sent);
        self::assertSame([['token' => 'en-panne']], $this->db->all('SELECT token FROM push_devices'));
    }

    public function testOldestDevicesAreDroppedBeyondTheLimit(): void
    {
        $a = $this->signUp('alice');
        for ($i = 1; $i <= 12; $i++) {
            $this->clock->advance(1000);
            $this->device($a, "appareil-$i");
        }
        $tokens = array_column($this->db->all('SELECT token FROM push_devices ORDER BY updated_at'), 'token');
        self::assertCount(10, $tokens);
        self::assertSame('appareil-3', $tokens[0]);
    }

    public function testDeletingTheAccountForgetsItsDevices(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'jeton-bruno');
        $this->call('POST', '/me/delete', ['password' => 'secret-bruno-123'], $b);
        self::assertSame([], $this->db->all('SELECT * FROM push_devices'));
    }

    public function testNothingLeavesBeforeDelivery(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'jeton-bruno');
        $this->kernel->handle('POST', '/api/v1/friends/' . $this->ids['bruno'] . '/messages', [], ['body' => 'Salut'], $a);
        self::assertTrue($this->kernel->hasPendingNotifications());
        self::assertSame([], $this->android->sent);
        self::assertSame(1, $this->kernel->deliverNotifications());
        self::assertFalse($this->kernel->hasPendingNotifications());
        self::assertSame(0, $this->kernel->deliverNotifications());
        self::assertCount(1, $this->android->sent);
    }

    public function testApnsRequest(): void
    {
        $key = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1']);
        openssl_pkey_export($key, $pem);
        $requests = [];
        $answer = [200, ''];
        $sender = new ApnsSender('fr.exemple.app', 'EQUIPE1234', 'CLE1234567', $pem, $this->clock, new CredentialCache(null, $this->clock),
            function (string $url, array $headers, string $body) use (&$requests, &$answer): array {
                $requests[] = [$url, $headers, json_decode($body, true)];

                return $answer;
            });
        self::assertTrue($sender->isAvailable());
        $keyed = new PushNotification('challenge', ['kind' => 'challenge', 'userId' => 'u1', 'challengeId' => 'c1'], titleKey: 'push_challenge_title', bodyKey: 'push_challenge_body', bodyArgs: ['alice', '5+3']);

        self::assertSame(PushSender::SENT, $sender->send(strtoupper(self::IOS_TOKEN), 'sandbox', $keyed));
        [$url, $headers, $payload] = $requests[0];
        self::assertSame('https://api.sandbox.push.apple.com/3/device/' . self::IOS_TOKEN, $url);
        self::assertContains('apns-topic: fr.exemple.app', $headers);
        self::assertContains('apns-push-type: alert', $headers);
        self::assertSame(
            ['aps' => ['alert' => ['title-loc-key' => 'push_challenge_title', 'loc-key' => 'push_challenge_body', 'loc-args' => ['alice', '5+3']], 'sound' => 'default', 'thread-id' => 'challenge'],
                'kind' => 'challenge', 'userId' => 'u1', 'challengeId' => 'c1'],
            $payload,
        );

        // Le jeton d'authentification est un JWT ES256 signé par la clé de l'équipe.
        $bearer = substr(array_values(array_filter($headers, static fn (string $h): bool => str_starts_with($h, 'authorization: bearer ')))[0], 22);
        [$head, $claims, $signature] = explode('.', $bearer);
        self::assertSame(['alg' => 'ES256', 'kid' => 'CLE1234567'], json_decode(self::unb64($head), true));
        self::assertSame(['iss' => 'EQUIPE1234', 'iat' => intdiv($this->clock->now, 1000)], json_decode(self::unb64($claims), true));
        $raw = self::unb64($signature);
        self::assertSame(64, strlen($raw));
        $integer = static fn (string $bytes): string => "\x02" . chr(strlen($b = (ord(ltrim($bytes, "\x00")[0] ?? "\x00") & 0x80 ? "\x00" : '') . ltrim($bytes, "\x00"))) . $b;
        $der = $integer(substr($raw, 0, 32)) . $integer(substr($raw, 32));
        self::assertSame(1, openssl_verify("$head.$claims", "\x30" . chr(strlen($der)) . $der, openssl_pkey_get_details($key)['key'], OPENSSL_ALGO_SHA256));

        self::assertSame(PushSender::SENT, $sender->send(self::IOS_TOKEN, 'production', new PushNotification('message', ['kind' => 'message', 'userId' => 'u1'], title: 'alice', body: 'Salut')));
        self::assertStringStartsWith('https://api.push.apple.com/3/device/', $requests[1][0]);
        self::assertSame(['title' => 'alice', 'body' => 'Salut'], $requests[1][2]['aps']['alert']);

        $answer = [410, '{"reason":"Unregistered"}'];
        self::assertSame(PushSender::GONE, $sender->send(self::IOS_TOKEN, 'production', $keyed));
        $answer = [400, '{"reason":"BadDeviceToken"}'];
        self::assertSame(PushSender::GONE, $sender->send(self::IOS_TOKEN, 'production', $keyed));
        $answer = [503, ''];
        self::assertSame(PushSender::FAILED, $sender->send(self::IOS_TOKEN, 'production', $keyed));
        $answer = [403, '{"reason":"InvalidProviderToken"}'];
        self::assertSame(PushSender::FAILED, $sender->send(self::IOS_TOKEN, 'production', $keyed));

        $count = count($requests);
        self::assertSame(PushSender::FAILED, $sender->send('../../autre/chemin', 'production', $keyed), "un jeton qui n'est pas hexadécimal ne part pas");
        self::assertCount($count, $requests);
    }

    public function testApnsStaysClosedWithoutItsSettings(): void
    {
        $cache = new CredentialCache(null, $this->clock);
        $http = static fn (): array => [200, ''];
        self::assertFalse((new ApnsSender('fr.exemple.app', '', 'CLE', 'pem', $this->clock, $cache, $http))->isAvailable());
        self::assertFalse((new ApnsSender('', 'EQUIPE', 'CLE', 'pem', $this->clock, $cache, $http))->isAvailable());
        self::assertFalse((new ApnsSender('fr.exemple.app', 'EQUIPE', 'CLE', '', $this->clock, $cache, $http))->isAvailable());
        $broken = new ApnsSender('fr.exemple.app', 'EQUIPE', 'CLE', 'pas une clé', $this->clock, $cache, $http);
        self::assertSame(PushSender::FAILED, $broken->send(self::IOS_TOKEN, 'production', new PushNotification('message', [], title: 'a', body: 'b')));
    }

    public function testFcmRequestAndAccessTokenReuse(): void
    {
        $key = openssl_pkey_new(['private_key_bits' => 2048, 'private_key_type' => OPENSSL_KEYTYPE_RSA]);
        openssl_pkey_export($key, $pem);
        $directory = sys_get_temp_dir() . '/chessarena-push-test-' . bin2hex(random_bytes(6));
        $requests = [];
        $answer = [200, '{"name":"projects/demo-echecs/messages/1"}'];
        $http = function (string $url, array $headers, string $body) use (&$requests, &$answer): array {
            $requests[] = [$url, $headers, $body];

            return str_contains($url, 'oauth2') ? [200, '{"access_token":"jeton-acces","expires_in":3599}'] : $answer;
        };
        $account = ['project_id' => 'demo-echecs', 'client_email' => 'envoi@demo-echecs.iam.gserviceaccount.com', 'private_key' => $pem, 'token_uri' => 'https://oauth2.googleapis.com/token'];
        $sender = new FcmSender($account, $this->clock, new CredentialCache($directory, $this->clock), $http);
        self::assertTrue($sender->isAvailable());
        $keyed = new PushNotification('your_turn', ['kind' => 'your_turn', 'userId' => 'u1', 'gameId' => 'g1'], titleKey: 'push_your_turn_title', bodyKey: 'push_your_turn_body', bodyArgs: ['Élodie']);

        try {
            self::assertSame(PushSender::SENT, $sender->send('jeton-fcm', 'production', $keyed));
            self::assertCount(2, $requests);
            parse_str($requests[0][2], $form);
            self::assertSame('urn:ietf:params:oauth:grant-type:jwt-bearer', $form['grant_type']);
            [$head, $claims, $signature] = explode('.', $form['assertion']);
            self::assertSame('RS256', json_decode(self::unb64($head), true)['alg']);
            $decoded = json_decode(self::unb64($claims), true);
            self::assertSame([$account['client_email'], 'https://www.googleapis.com/auth/firebase.messaging', 'https://oauth2.googleapis.com/token'], [$decoded['iss'], $decoded['scope'], $decoded['aud']]);
            self::assertSame(1, openssl_verify("$head.$claims", self::unb64($signature), openssl_pkey_get_details($key)['key'], OPENSSL_ALGO_SHA256));

            self::assertSame('https://fcm.googleapis.com/v1/projects/demo-echecs/messages:send', $requests[1][0]);
            self::assertContains('authorization: Bearer jeton-acces', $requests[1][1]);
            self::assertSame(['message' => [
                'token' => 'jeton-fcm',
                'data' => ['kind' => 'your_turn', 'userId' => 'u1', 'gameId' => 'g1', 'titleKey' => 'push_your_turn_title', 'bodyKey' => 'push_your_turn_body', 'bodyArgs' => '["Élodie"]'],
                'android' => ['priority' => 'high'],
            ]], json_decode($requests[1][2], true));

            // Le jeton d'accès sert aux envois suivants, même depuis une autre requête PHP ; il est redemandé une fois périmé.
            $other = new FcmSender($account, $this->clock, new CredentialCache($directory, $this->clock), $http);
            $other->send('jeton-fcm', 'production', new PushNotification('message', ['kind' => 'message', 'userId' => 'u1'], title: 'alice', body: 'Salut'));
            self::assertCount(3, $requests);
            self::assertSame(['kind' => 'message', 'userId' => 'u1', 'title' => 'alice', 'body' => 'Salut'], json_decode($requests[2][2], true)['message']['data']);
            self::assertSame('0600', substr(sprintf('%o', fileperms(glob($directory . '/fcm-*.json')[0])), -4));
            $this->clock->advance(3_001_000);
            $other->send('jeton-fcm', 'production', $keyed);
            self::assertCount(5, $requests);

            $answer = [404, '{"error":{"status":"NOT_FOUND","details":[{"errorCode":"UNREGISTERED"}]}}'];
            self::assertSame(PushSender::GONE, $sender->send('jeton-fcm', 'production', $keyed));
            $answer = [500, '{"error":{"status":"INTERNAL"}}'];
            self::assertSame(PushSender::FAILED, $sender->send('jeton-fcm', 'production', $keyed));
        } finally {
            array_map('unlink', glob($directory . '/*') ?: []);
            @rmdir($directory);
        }
    }

    public function testFcmStaysClosedWithoutAServiceAccount(): void
    {
        self::assertFalse(FcmSender::closed($this->clock)->isAvailable());
        self::assertFalse(FcmSender::fromFile('', $this->clock, new CredentialCache(null, $this->clock))->isAvailable());
        self::assertFalse(FcmSender::fromFile('/chemin/absent.json', $this->clock, new CredentialCache(null, $this->clock))->isAvailable());
        $incomplete = new FcmSender(['project_id' => 'demo-echecs', 'client_email' => 'a@b.c'], $this->clock, new CredentialCache(null, $this->clock));
        self::assertFalse($incomplete->isAvailable());
        self::assertSame(PushSender::FAILED, $incomplete->send('jeton', 'production', new PushNotification('message', [], title: 'a', body: 'b')));
    }

    private static function unb64(string $text): string
    {
        return (string) base64_decode(strtr($text, '-_', '+/'));
    }
}
