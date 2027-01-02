<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Service\SessionService;
use ChessArena\Push\ApnsSender;
use ChessArena\Push\CredentialCache;
use ChessArena\Push\PushDevice;
use ChessArena\Push\PushNotification;
use ChessArena\Push\PushSender;
use ChessArena\Push\PushService;
use ChessArena\Push\WebPushEncryption;
use ChessArena\Push\WebPushSender;
use ChessArena\Service\SocialService;
use ChessArena\Support\Database;
use ChessArena\Support\Jwt;
use OpenSSLAsymmetricKey;
use PHPUnit\Framework\TestCase;

/** Service de notification factice : retient ce qui lui est confié. */
final class RecordingSender implements PushSender
{
    /** @var list<array{token: string, environment: string, notification: PushNotification}> */
    public array $sent = [];
    public bool $available = true;
    public ?string $key = null;
    /** @var array<string, string> résultat imposé par jeton */
    public array $results = [];

    public function isAvailable(): bool
    {
        return $this->available;
    }

    public function applicationKey(): ?string
    {
        return $this->available ? $this->key : null;
    }

    public function send(PushDevice $device, PushNotification $notification): string
    {
        $token = str_replace(PushTest::ENDPOINT, '', $device->token);
        $this->sent[] = ['token' => $token, 'environment' => $device->environment, 'notification' => $notification];

        return $this->results[$token] ?? self::SENT;
    }
}

/** Notifications distantes : appareils, déclencheurs, réglages et formats envoyés à Apple et à Google. */
final class PushTest extends TestCase
{
    private const ALL = ['message', 'friend', 'challenge', 'your_turn'];
    /** Début d'une adresse d'abonnement Android ; les essais n'en nomment que la fin. */
    public const ENDPOINT = 'https://fcm.googleapis.com/fcm/send/';
    /** Clés d'appareil de l'exemple de la RFC 8291. */
    private const KEYS = ['p256dh' => 'BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4', 'auth' => 'BTBZMqHH6r4Tts7J_aSIgg'];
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
        self::assertSame(['ok' => true], $this->call('PUT', '/me/devices', ['platform' => $platform, 'environment' => $environment, 'families' => $families]
            + ($platform === 'android' ? ['token' => self::ENDPOINT . $token, 'keys' => self::KEYS] : ['token' => $token]), $session));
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
        $this->android->key = 'cle-publique';
        self::assertSame(['ios' => true, 'android' => true, 'webPushKey' => 'cle-publique'], $this->call('GET', '/health')['push']);
        $this->ios->available = false;
        self::assertSame(['ios' => false, 'android' => true, 'webPushKey' => 'cle-publique'], $this->call('GET', '/health')['push']);

        $closed = new Kernel($this->db, $this->clock, 0, true);
        self::assertSame(['ios' => false, 'android' => false, 'webPushKey' => null], $closed->handle('GET', '/api/v1/health')[1]['push']);
    }

    public function testDeviceRegistrationIsValidated(): void
    {
        $a = $this->signUp('alice');
        $this->call('PUT', '/me/devices', ['token' => 't', 'platform' => 'android', 'families' => []], null, 401);
        foreach ([
            ['token' => '', 'platform' => 'android', 'families' => []],
            ['token' => str_repeat('x', 4097), 'platform' => 'android', 'families' => []],
            ['token' => 't', 'platform' => 'windows', 'families' => []],
            ['token' => self::ENDPOINT . 't', 'platform' => 'android', 'families' => []],
            ['token' => self::ENDPOINT . 't', 'platform' => 'android', 'families' => [], 'keys' => 'texte'],
            ['token' => self::ENDPOINT . 't', 'platform' => 'android', 'families' => [], 'keys' => ['auth' => 'court'] + self::KEYS],
            ['token' => self::ENDPOINT . 't', 'platform' => 'android', 'families' => [], 'keys' => ['p256dh' => str_repeat('A', 87)] + self::KEYS],
            // L'adresse est appelée par le serveur : seul le service de Google est accepté.
            ['token' => 'https://exemple.test/fcm/send/t', 'platform' => 'android', 'families' => [], 'keys' => self::KEYS],
            ['token' => 'http://fcm.googleapis.com/fcm/send/t', 'platform' => 'android', 'families' => [], 'keys' => self::KEYS],
            ['token' => 'https://fcm.googleapis.com@exemple.test/fcm/send/t', 'platform' => 'android', 'families' => [], 'keys' => self::KEYS],
            ['token' => self::ENDPOINT . '../../v1/projects', 'platform' => 'android', 'families' => [], 'keys' => self::KEYS],
            ['token' => self::ENDPOINT . "t\nx", 'platform' => 'android', 'families' => [], 'keys' => self::KEYS],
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
        $this->device($b, 'telephone');
        $this->device($c, 'telephone'); // chloé se connecte sur le téléphone de bruno
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        self::assertSame([], $this->android->sent, 'bruno ne possède plus ce téléphone');
        self::assertSame([['user_id' => $this->ids['chloe']]], $this->db->all('SELECT user_id FROM push_devices'));

        $this->call('DELETE', '/me/devices', ['token' => self::ENDPOINT . 'telephone'], $b); // pas le sien : sans effet
        self::assertCount(1, $this->db->all('SELECT * FROM push_devices'));
        $this->call('DELETE', '/me/devices', ['token' => self::ENDPOINT . 'telephone'], $c);
        $this->call('DELETE', '/me/devices', ['token' => self::ENDPOINT . 'telephone'], $c); // inconnu : sans erreur
        self::assertSame([], $this->db->all('SELECT * FROM push_devices'));
    }

    public function testExpiredTokenIsForgottenAndFailureIsKept(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'perime');
        $this->device($b, 'en-panne');
        $this->clock->advance(PushService::SETTLING_MS);
        $this->android->results = ['perime' => PushSender::GONE, 'en-panne' => PushSender::FAILED];
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        self::assertCount(2, $this->android->sent);
        self::assertSame([['token' => self::ENDPOINT . 'en-panne']], $this->db->all('SELECT token FROM push_devices'));
    }

    public function testFreshSubscriptionSurvivesAnEarlyRefusal(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'tout-neuf');
        $this->android->results = ['tout-neuf' => PushSender::GONE];
        $path = '/friends/' . $this->ids['bruno'] . '/messages';
        $this->clock->advance(PushService::SETTLING_MS - 1);
        $this->call('POST', $path, ['body' => 'Salut'], $a);
        self::assertCount(1, $this->db->all('SELECT * FROM push_devices'), "Google refuse un abonnement neuf pendant quelques secondes");
        $this->clock->advance(1);
        $this->call('POST', $path, ['body' => 'Toujours là ?'], $a);
        self::assertSame([], $this->db->all('SELECT * FROM push_devices'));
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
        self::assertSame(self::ENDPOINT . 'appareil-3', $tokens[0]);
    }

    public function testDeletingTheAccountForgetsItsDevices(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'jeton-bruno');
        $this->call('POST', '/me/delete', ['password' => 'secret-bruno-123'], $b);
        self::assertSame([], $this->db->all('SELECT * FROM push_devices'));
    }

    private function login(string $name): string
    {
        return $this->call('POST', '/auth/login', ['email' => "$name@example.test", 'password' => "secret-$name-123"])['token'];
    }

    /** @return list<string> jetons des appareils de bruno prévenus par un message d'alice */
    private function notified(string $alice): array
    {
        $this->ios->sent = [];
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Coucou'], $alice);

        $tokens = array_column($this->ios->sent, 'token');
        sort($tokens);

        return $tokens;
    }

    public function testAClosedSessionNoLongerNotifiesItsDevice(): void
    {
        [$a, $phone] = $this->friends();
        $tablet = $this->login('bruno');
        $this->device($phone, 'aa', 'ios');
        $this->device($tablet, 'bb', 'ios');
        self::assertSame(['aa', 'bb'], $this->notified($a));

        $this->call('POST', '/auth/logout-others', [], $tablet);
        self::assertSame(['bb'], $this->notified($a));
        // Déconnexion sans retrait préalable de l'appareil.
        $this->call('POST', '/auth/logout', [], $tablet);
        self::assertSame([], $this->notified($a));
        self::assertSame(0, (int) $this->db->one('SELECT COUNT(*) AS n FROM push_device_sessions')['n']);
    }

    public function testADeviceFollowsItsLatestSession(): void
    {
        [$a, $old] = $this->friends();
        $this->device($old, 'aa', 'ios');
        $new = $this->login('bruno');
        $this->device($new, 'aa', 'ios');
        $this->call('POST', '/auth/logout', [], $old);
        self::assertSame(['aa'], $this->notified($a));
    }

    public function testAnExpiredSessionNoLongerNotifiesItsDevice(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'aa', 'ios');
        $this->clock->advance(intdiv(SessionService::IDLE_LIFETIME_MS, 2) + 1);
        self::assertSame(['aa'], $this->notified($a));
        $this->clock->advance(intdiv(SessionService::IDLE_LIFETIME_MS, 2));
        self::assertSame([], $this->notified($a));
    }

    public function testADeviceRegisteredBeforeTheLinkIsKeptUntilSessionsAreClosed(): void
    {
        [$a, $b] = $this->friends();
        $this->device($b, 'aa', 'ios');
        $this->db->run('DELETE FROM push_device_sessions');
        self::assertSame(['aa'], $this->notified($a));
        $this->call('POST', '/auth/logout-others', [], $b);
        self::assertSame([], $this->notified($a));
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

        self::assertSame(PushSender::SENT, $sender->send(new PushDevice(strtoupper(self::IOS_TOKEN), 'sandbox'), $keyed));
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

        self::assertSame(PushSender::SENT, $sender->send(new PushDevice(self::IOS_TOKEN), new PushNotification('message', ['kind' => 'message', 'userId' => 'u1'], title: 'alice', body: 'Salut')));
        self::assertStringStartsWith('https://api.push.apple.com/3/device/', $requests[1][0]);
        self::assertSame(['title' => 'alice', 'body' => 'Salut'], $requests[1][2]['aps']['alert']);

        $answer = [410, '{"reason":"Unregistered"}'];
        self::assertSame(PushSender::GONE, $sender->send(new PushDevice(self::IOS_TOKEN), $keyed));
        $answer = [400, '{"reason":"BadDeviceToken"}'];
        self::assertSame(PushSender::GONE, $sender->send(new PushDevice(self::IOS_TOKEN), $keyed));
        $answer = [503, ''];
        self::assertSame(PushSender::FAILED, $sender->send(new PushDevice(self::IOS_TOKEN), $keyed));
        $answer = [403, '{"reason":"InvalidProviderToken"}'];
        self::assertSame(PushSender::FAILED, $sender->send(new PushDevice(self::IOS_TOKEN), $keyed));

        $count = count($requests);
        self::assertSame(PushSender::FAILED, $sender->send(new PushDevice('../../autre/chemin'), $keyed), "un jeton qui n'est pas hexadécimal ne part pas");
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
        self::assertSame(PushSender::FAILED, $broken->send(new PushDevice(self::IOS_TOKEN), new PushNotification('message', [], title: 'a', body: 'b')));
    }

    /** Exemple de l'annexe A de la RFC 8291. */
    public function testWebPushEncryptionMatchesTheStandard(): void
    {
        $private = WebPushEncryption::decode('yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw');
        $public = WebPushEncryption::decode('BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8');
        $der = hex2bin('30770201010420') . $private . hex2bin('a00a06082a8648ce3d030107a144034200') . $public;
        $key = openssl_pkey_get_private("-----BEGIN EC PRIVATE KEY-----\n" . chunk_split(base64_encode($der), 64, "\n") . "-----END EC PRIVATE KEY-----\n");
        $body = WebPushEncryption::encrypt(
            'When I grow up, I want to be a watermelon', WebPushEncryption::decode(self::KEYS['p256dh']), WebPushEncryption::decode(self::KEYS['auth']),
            $key, WebPushEncryption::decode('DGv6ra1nlYgDCS1FRnbzlw'),
        );
        self::assertSame(
            'DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN',
            Jwt::b64($body),
        );
        self::assertSame('', WebPushEncryption::encrypt('x', 'pas une clé', WebPushEncryption::decode(self::KEYS['auth'])));
    }

    public function testWebPushRequest(): void
    {
        $server = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1']);
        openssl_pkey_export($server, $pem);
        $phone = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1']);
        $auth = random_bytes(16);
        $device = new PushDevice(self::ENDPOINT . 'abc:DEF-1_2', 'production', Jwt::b64(WebPushEncryption::rawPublicKey($phone)), Jwt::b64($auth));
        $requests = [];
        $status = 201;
        $sender = new WebPushSender($pem, 'https://exemple.test', $this->clock, function (string $url, array $headers, string $body) use (&$requests, &$status): array {
            $requests[] = [$url, $headers, $body];

            return [$status, ''];
        });
        $turn = new PushNotification('your_turn', ['kind' => 'your_turn', 'userId' => 'u1', 'gameId' => 'g1'], titleKey: 'push_your_turn_title', bodyKey: 'push_your_turn_body', bodyArgs: ['Élodie']);

        self::assertSame(PushSender::SENT, $sender->send($device, $turn));
        [$url, $headers, $body] = $requests[0];
        self::assertSame($device->token, $url);
        self::assertContains('content-encoding: aes128gcm', $headers);
        self::assertContains('urgency: high', $headers);
        self::assertSame(1, preg_match('/^authorization: vapid t=([^.]+)\.([^.]+)\.([^,]+), k=(.+)$/', $headers[0], $match));
        self::assertSame($sender->applicationKey(), $match[4]);
        self::assertSame(87, strlen($match[4]));
        self::assertSame(['aud' => 'https://fcm.googleapis.com', 'exp' => intdiv($this->clock->now, 1000) + 43_200, 'sub' => 'https://exemple.test'], json_decode(self::unb64($match[2]), true));

        // Le téléphone retrouve les données avec sa clé privée ; elles sont illisibles pour le service.
        self::assertStringNotContainsString('your_turn', $body);
        self::assertSame(
            ['kind' => 'your_turn', 'userId' => 'u1', 'gameId' => 'g1', 'titleKey' => 'push_your_turn_title', 'bodyKey' => 'push_your_turn_body', 'bodyArgs' => '["Élodie"]'],
            json_decode(self::decrypt($body, $phone, $auth), true),
        );
        $sender->send($device, new PushNotification('message', ['kind' => 'message', 'userId' => 'u1'], title: 'alice', body: 'Salut'));
        self::assertSame(['kind' => 'message', 'userId' => 'u1', 'title' => 'alice', 'body' => 'Salut'], json_decode(self::decrypt($requests[1][2], $phone, $auth), true));

        foreach ([410 => PushSender::GONE, 404 => PushSender::GONE, 403 => PushSender::FAILED, 429 => PushSender::FAILED, 500 => PushSender::FAILED, 0 => PushSender::FAILED] as $status => $expected) {
            self::assertSame($expected, $sender->send($device, $turn));
        }
        $count = count($requests);
        self::assertSame(PushSender::FAILED, $sender->send(new PushDevice('https://exemple.test/', 'production', $device->publicKey, $device->authSecret), $turn));
        self::assertCount($count, $requests);
    }

    public function testWebPushStaysClosedWithoutAKey(): void
    {
        self::assertFalse(WebPushSender::fromFile('', '', $this->clock)->isAvailable());
        self::assertFalse(WebPushSender::fromFile('/chemin/absent.pem', '', $this->clock)->isAvailable());
        $broken = new WebPushSender('pas une clé', '', $this->clock);
        self::assertFalse($broken->isAvailable());
        self::assertNull($broken->applicationKey());
        openssl_pkey_export(openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_RSA, 'private_key_bits' => 2048]), $rsa);
        self::assertFalse((new WebPushSender($rsa, '', $this->clock))->isAvailable(), 'une clé RSA ne convient pas');
        self::assertSame(PushSender::FAILED, $broken->send(new PushDevice(self::ENDPOINT . 't', 'production', ...array_values(self::KEYS)), new PushNotification('message', [], title: 'a', body: 'b')));
    }

    private static function decrypt(string $body, OpenSSLAsymmetricKey $phone, string $auth): string
    {
        $sender = substr($body, 21, 65);
        $input = hash_hkdf('sha256', openssl_pkey_derive(WebPushEncryption::publicKey($sender), $phone), 32, "WebPush: info\x00" . WebPushEncryption::rawPublicKey($phone) . $sender, $auth);
        $salt = substr($body, 0, 16);

        return substr((string) openssl_decrypt(
            substr($body, 86, -16), 'aes-128-gcm', hash_hkdf('sha256', $input, 16, "Content-Encoding: aes128gcm\x00", $salt), OPENSSL_RAW_DATA,
            hash_hkdf('sha256', $input, 12, "Content-Encoding: nonce\x00", $salt), substr($body, -16),
        ), 0, -1);
    }

    private static function unb64(string $text): string
    {
        return (string) base64_decode(strtr($text, '-_', '+/'));
    }
}
