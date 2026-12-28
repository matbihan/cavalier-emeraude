<?php

declare(strict_types=1);

namespace ChessArena\Tests;

use ChessArena\Kernel;
use ChessArena\Service\TournamentService;
use ChessArena\Support\Database;
use PHPUnit\Framework\TestCase;

/** Phase 4 : amis, messagerie, défis et tournois, de bout en bout sur une base jetable. */
final class EngagementTest extends TestCase
{
    private Kernel $kernel;
    private FakeClock $clock;
    /** @var array<string, string> identifiant par pseudo */
    private array $ids = [];

    protected function setUp(): void
    {
        $dsn = getenv('TEST_DATABASE_DSN') ?: 'sqlite::memory:';
        $db = new Database($dsn, getenv('TEST_DATABASE_USER') ?: null, getenv('TEST_DATABASE_PASSWORD') ?: null);
        if (!str_starts_with($dsn, 'sqlite:')) {
            foreach ($db->all('SHOW TABLES') as $row) {
                $db->run('DROP TABLE `' . reset($row) . '`');
            }
        }
        $db->migrate(dirname(__DIR__) . '/schema.sql');
        $db->migrate(dirname(__DIR__) . '/schema.sql'); // la migration doit pouvoir être relancée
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
        $answer = $this->call('POST', '/auth/register', [
            'email' => "$name@example.test", 'username' => $name, 'password' => "secret-$name-123",
        ]);
        $this->ids[$name] = $answer['user']['id'];

        return $answer['token'];
    }

    /** @return array{0: string, 1: string} jetons d'alice et de bruno, devenus amis */
    private function friends(): array
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/friends/' . $this->ids['alice'] . '/accept', [], $b);

        return [$a, $b];
    }

    public function testSearchRequestAcceptAndRemoveFriend(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->signUp('brunehilde');

        $found = $this->call('GET', '/users', [], $a, 200, ['q' => 'BRU'])['users'];
        self::assertSame(['brunehilde', 'bruno'], array_column($found, 'username'));
        self::assertSame('none', $found[1]['relation']);
        self::assertSame([], $this->call('GET', '/users', [], $a, 200, ['q' => 'ali'])['users'], 'on ne se trouve pas soi-même');
        $this->call('GET', '/users', [], $a, 422, ['q' => 'b']);
        $this->call('GET', '/users', [], $a, 422, ['q' => '%%']);

        $this->call('POST', '/friends', ['userId' => $this->ids['alice']], $a, 422);
        $this->call('POST', '/friends', ['userId' => 'inconnu00000'], $a, 404);
        self::assertSame('outgoing', $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a)['relation']);
        self::assertSame('outgoing', $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a)['relation'], 'demande répétée sans effet');

        $inbox = $this->call('GET', '/inbox', [], $b);
        self::assertSame(['alice'], array_column($inbox['requests'], 'username'));
        self::assertSame(['alice'], array_column($this->call('GET', '/friends', [], $b)['incoming'], 'username'));
        self::assertSame(['bruno'], array_column($this->call('GET', '/friends', [], $a)['outgoing'], 'username'));

        // Tant que la demande n'est pas acceptée : ni message ni défi.
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a, 403);
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/accept', [], $a, 404);

        self::assertSame('friend', $this->call('POST', '/friends/' . $this->ids['alice'] . '/accept', [], $b)['relation']);
        $list = $this->call('GET', '/friends', [], $a);
        self::assertSame(['bruno'], array_column($list['friends'], 'username'));
        self::assertTrue($list['friends'][0]['online']);
        self::assertSame([], $this->call('GET', '/inbox', [], $b)['requests']);

        $this->clock->advance(61_000);
        $this->call('GET', '/me', [], $a);
        self::assertTrue($this->call('GET', '/friends', [], $b)['friends'][0]['online'], 'alice vient d\'interroger le serveur');
        $this->clock->advance(61_000);
        self::assertFalse($this->call('GET', '/friends', [], $b)['friends'][0]['online']);

        $this->call('DELETE', '/friends/' . $this->ids['alice'], [], $b);
        self::assertSame([], $this->call('GET', '/friends', [], $a)['friends']);
    }

    public function testCrossedRequestsBecomeAFriendship(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a);
        self::assertSame('friend', $this->call('POST', '/friends', ['userId' => $this->ids['alice']], $b)['relation']);
    }

    public function testMessagesBetweenFriends(): void
    {
        [$a, $b] = $this->friends();
        $c = $this->signUp('chloe');
        $alice = $this->ids['alice'];
        $bruno = $this->ids['bruno'];

        $this->call('POST', "/friends/$bruno/messages", ['body' => '   '], $a, 422);
        $this->call('POST', "/friends/$bruno/messages", ['body' => str_repeat('é', 501)], $a, 422);
        $this->call('POST', "/friends/$bruno/messages", ['body' => " Une partie ?\x07 "], $a);
        $this->clock->advance(1000);
        $sent = $this->call('POST', "/friends/$bruno/messages", ['body' => str_repeat('é', 500)], $a)['messages'];
        self::assertCount(2, $sent);
        self::assertSame('Une partie ?', $sent[0]['body']);
        self::assertTrue($sent[0]['mine']);
        self::assertFalse($sent[0]['read']);

        $inbox = $this->call('GET', '/inbox', [], $b);
        self::assertSame(2, $inbox['unread'][0]['count']);
        self::assertSame('alice', $inbox['unread'][0]['from']['username']);
        self::assertSame(2, $this->call('GET', '/friends', [], $b)['friends'][0]['unread']);

        $read = $this->call('GET', "/friends/$alice/messages", [], $b)['messages'];
        self::assertFalse($read[0]['mine']);
        self::assertSame([], $this->call('GET', '/inbox', [], $b)['unread']);
        self::assertTrue($this->call('GET', "/friends/$bruno/messages", [], $a)['messages'][0]['read']);

        // Un tiers ne lit ni n'écrit dans la conversation.
        $this->call('GET', "/friends/$alice/messages", [], $c, 403);
        $this->call('POST', "/friends/$alice/messages", ['body' => 'coucou'], $c, 403);

        // Retirer l'ami efface la conversation.
        $this->call('DELETE', "/friends/$bruno", [], $a);
        $this->call('POST', '/friends', ['userId' => $bruno], $a);
        $this->call('POST', "/friends/$alice/accept", [], $b);
        self::assertSame([], $this->call('GET', "/friends/$alice/messages", [], $b)['messages']);
    }

    public function testMessagesAreRateLimited(): void
    {
        [$a] = $this->friends();
        $bruno = $this->ids['bruno'];
        for ($i = 0; $i < 30; $i++) {
            $this->call('POST', "/friends/$bruno/messages", ['body' => "message $i"], $a);
        }
        $this->call('POST', "/friends/$bruno/messages", ['body' => 'un de trop'], $a, 429);
        $this->clock->advance(60_001);
        $this->call('POST', "/friends/$bruno/messages", ['body' => 'après une minute'], $a);
    }

    public function testChallengeCreatesAnUnratedGame(): void
    {
        [$a, $b] = $this->friends();
        $c = $this->signUp('chloe');
        $this->call('POST', '/friends/' . $this->ids['chloe'] . '/challenge', ['initialMs' => 300_000, 'incrementMs' => 0], $a, 403);

        $challenge = $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 300_000, 'incrementMs' => 3000], $a)['challenge'];
        self::assertSame('pending', $challenge['status']);
        $id = $challenge['id'];
        self::assertSame([$id], array_column($this->call('GET', '/inbox', [], $b)['challenges'], 'id'));
        $this->call('GET', "/challenges/$id", [], $c, 404);
        $this->call('POST', "/challenges/$id/accept", [], $a, 403);

        $accepted = $this->call('POST', "/challenges/$id/accept", [], $b)['challenge'];
        self::assertSame('accepted', $accepted['status']);
        $gameId = $accepted['gameId'];
        self::assertSame($gameId, $this->call('GET', "/challenges/$id", [], $a)['challenge']['gameId']);
        $game = $this->call('GET', "/games/$gameId", [], $a)['game'];
        self::assertFalse($game['rated']);
        self::assertSame(300_000, $game['initialMs']);
        self::assertNull($game['tournamentId']);
        self::assertSame($gameId, $this->call('GET', '/inbox', [], $b)['activeGameId']);
        $this->call('POST', "/challenges/$id/accept", [], $b, 410);
    }

    public function testChallengeCanBeDeclinedReplacedOrExpire(): void
    {
        [$a, $b] = $this->friends();
        $bruno = $this->ids['bruno'];
        $first = $this->call('POST', "/friends/$bruno/challenge", ['initialMs' => 60_000, 'incrementMs' => 0], $a)['challenge']['id'];
        $second = $this->call('POST', "/friends/$bruno/challenge", ['initialMs' => 180_000, 'incrementMs' => 0], $a)['challenge']['id'];
        $this->call('GET', "/challenges/$first", [], $a, 404);
        self::assertCount(1, $this->call('GET', '/inbox', [], $b)['challenges']);

        $this->call('DELETE', "/challenges/$second", [], $b);
        self::assertSame('declined', $this->call('GET', "/challenges/$second", [], $a)['challenge']['status']);
        self::assertSame([], $this->call('GET', '/inbox', [], $b)['challenges']);

        $third = $this->call('POST', "/friends/$bruno/challenge", ['initialMs' => 180_000, 'incrementMs' => 0], $a)['challenge']['id'];
        $this->clock->advance(300_001);
        self::assertSame('expired', $this->call('GET', "/challenges/$third", [], $a)['challenge']['status']);
        self::assertSame([], $this->call('GET', '/inbox', [], $b)['challenges']);
        $this->call('POST', "/challenges/$third/accept", [], $b, 410);
    }

    public function testAccountDeletionRemovesSocialData(): void
    {
        [$a, $b] = $this->friends();
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        $this->call('POST', '/tournaments', ['name' => 'Tournoi d\'alice', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 4], $a);
        $this->call('POST', '/me/delete', ['password' => 'secret-alice-123'], $a);
        self::assertSame([], $this->call('GET', '/friends', [], $b)['friends']);
        self::assertSame([], $this->call('GET', '/inbox', [], $b)['unread']);
        self::assertSame([], $this->call('GET', '/tournaments', [], $b)['open']);
    }

    public function testRoundRobinPairsEveryoneExactlyOnce(): void
    {
        for ($n = 3; $n <= 8; $n++) {
            $players = array_map(static fn (int $i): string => "p$i", range(1, $n));
            $rounds = $n % 2 === 0 ? $n - 1 : $n;
            $met = [];
            $whites = array_fill_keys($players, 0);
            for ($round = 1; $round <= $rounds; $round++) {
                $seen = [];
                foreach (TournamentService::roundPairs($players, $round) as [$white, $black]) {
                    foreach ([$white, $black] as $player) {
                        if ($player !== null) {
                            self::assertNotContains($player, $seen, "$player joue deux fois à la ronde $round");
                            $seen[] = $player;
                        }
                    }
                    if ($white !== null && $black !== null) {
                        $pair = [$white, $black];
                        sort($pair);
                        $met[] = implode('-', $pair);
                        $whites[$white]++;
                    }
                }
                self::assertCount($n, $seen, 'chaque joueur joue ou est exempt à chaque ronde');
            }
            self::assertCount($n * ($n - 1) / 2, $met);
            self::assertCount($n * ($n - 1) / 2, array_unique($met), "à $n joueurs, deux joueurs se rencontrent deux fois");
            self::assertLessThanOrEqual(3, max($whites) - min($whites), "couleurs trop déséquilibrées à $n joueurs");
        }
    }

    public function testTournamentRegistrationRules(): void
    {
        $a = $this->signUp('alice');
        $b = $this->signUp('bruno');
        $c = $this->signUp('chloe');
        $d = $this->signUp('david');

        $this->call('POST', '/tournaments', ['name' => 'X', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 4], $a, 422);
        $this->call('POST', '/tournaments', ['name' => 'Blitz du soir', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 9], $a, 422);
        $this->call('POST', '/tournaments', ['name' => 'Blitz du soir', 'initialMs' => 1, 'incrementMs' => 0, 'maxPlayers' => 4], $a, 422);
        $tournament = $this->call('POST', '/tournaments', ['name' => ' Blitz   du soir ', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 3], $a)['tournament'];
        $id = $tournament['id'];
        self::assertSame('Blitz du soir', $tournament['name']);
        self::assertSame('open', $tournament['status']);
        self::assertTrue($tournament['joined']);
        self::assertTrue($tournament['isOrganizer']);
        $this->call('POST', '/tournaments', ['name' => 'Un second', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 4], $a, 409);

        $listed = $this->call('GET', '/tournaments', [], $b)['open'];
        self::assertSame([$id], array_column($listed, 'id'));
        self::assertFalse($listed[0]['joined']);

        $this->call('POST', "/tournaments/$id/start", [], $a, 409); // un seul inscrit
        self::assertSame(2, $this->call('POST', "/tournaments/$id/join", [], $b)['tournament']['playerCount']);
        self::assertSame(2, $this->call('POST', "/tournaments/$id/join", [], $b)['tournament']['playerCount']);
        $this->call('POST', "/tournaments/$id/leave", [], $b);
        $this->call('POST', "/tournaments/$id/join", [], $b);
        $this->call('POST', "/tournaments/$id/join", [], $c);
        $this->call('POST', "/tournaments/$id/join", [], $d, 409); // complet
        $this->call('POST', "/tournaments/$id/start", [], $b, 403);

        $started = $this->call('POST', "/tournaments/$id/start", [], $a)['tournament'];
        self::assertSame('running', $started['status']);
        self::assertSame(3, $started['rounds']);
        self::assertSame(1, $started['round']);
        $this->call('POST', "/tournaments/$id/leave", [], $c, 409);
        $this->call('POST', "/tournaments/$id/join", [], $d, 409);
        self::assertSame([], $this->call('GET', '/tournaments', [], $d)['open']);
        self::assertSame([$id], array_column($this->call('GET', '/tournaments', [], $c)['mine'], 'id'));

        // L'organisateur qui quitte avant le départ supprime le tournoi.
        $other = $this->call('POST', '/tournaments', ['name' => 'Annulé', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 4], $d)['tournament']['id'];
        $this->call('POST', "/tournaments/$other/leave", [], $d);
        $this->call('GET', "/tournaments/$other", [], $d, 404);
    }

    public function testFourPlayerTournamentRunsToTheEnd(): void
    {
        $tokens = [];
        foreach (['alice', 'bruno', 'chloe', 'david'] as $name) {
            $tokens[$this->ids[$name] ?? ''] = null;
            $token = $this->signUp($name);
            $tokens[$this->ids[$name]] = $token;
        }
        unset($tokens['']);
        $alice = $tokens[$this->ids['alice']];
        $id = $this->call('POST', '/tournaments', ['name' => 'Quatre amis', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 4], $alice)['tournament']['id'];
        foreach (['bruno', 'chloe', 'david'] as $name) {
            $this->call('POST', "/tournaments/$id/join", [], $tokens[$this->ids[$name]]);
        }
        $state = $this->call('POST', "/tournaments/$id/start", [], $alice)['tournament'];
        self::assertSame(3, $state['rounds']);

        // À chaque ronde : les Blancs gagnent à l'échiquier 1 (mat du lion), nulle par accord à l'échiquier 2.
        for ($round = 1; $round <= 3; $round++) {
            $state = $this->call('GET', "/tournaments/$id", [], $alice)['tournament'];
            self::assertSame('running', $state['status']);
            self::assertSame($round, $state['round']);
            $pairings = $state['schedule'][$round - 1]['pairings'];
            self::assertCount(2, $pairings);
            foreach ($pairings as $pairing) {
                $white = $tokens[$pairing['white']['id']];
                $black = $tokens[$pairing['black']['id']];
                $gameId = $pairing['gameId'];
                self::assertSame($gameId, $this->call('GET', "/tournaments/$id", [], $white)['tournament']['myGameId']);
                self::assertSame($id, $this->call('GET', "/games/$gameId", [], $white)['game']['tournamentId']);
                if ($pairing['board'] === 1) {
                    foreach (['e2e4', 'f7f6', 'd2d4', 'g7g5', 'd1h5'] as $ply => $uci) {
                        $game = $this->call('POST', "/games/$gameId/move", ['uci' => $uci, 'ply' => $ply], $ply % 2 === 0 ? $white : $black)['game'];
                    }
                    self::assertSame('1-0', $game['result']);
                    self::assertFalse($game['rated']);
                    $this->call('POST', "/games/$gameId/rematch", [], $white, 409);
                } else {
                    $this->call('POST', "/games/$gameId/move", ['uci' => 'e2e4', 'ply' => 0], $white);
                    $this->call('POST', "/games/$gameId/move", ['uci' => 'e7e5', 'ply' => 1], $black);
                    $this->call('POST', "/games/$gameId/draw/offer", [], $white);
                    self::assertSame('1/2-1/2', $this->call('POST', "/games/$gameId/draw/accept", [], $black)['game']['result']);
                }
            }
        }

        $final = $this->call('GET', "/tournaments/$id", [], $alice)['tournament'];
        self::assertSame('finished', $final['status']);
        self::assertNull($final['myGameId']);
        self::assertCount(4, $final['standings']);
        self::assertEqualsWithDelta(6.0, array_sum(array_column($final['standings'], 'points')), 0.001, 'six parties, six points distribués');
        self::assertSame([3, 3, 3, 3], array_column($final['standings'], 'played'));
        $points = array_column($final['standings'], 'points');
        $sorted = $points;
        rsort($sorted);
        self::assertSame($sorted, $points, 'classement par points décroissants');
        self::assertSame(1, $final['standings'][0]['rank']);
        foreach ($final['schedule'] as $round) {
            foreach ($round['pairings'] as $pairing) {
                self::assertContains($pairing['result'], ['1-0', '1/2-1/2']);
            }
        }
    }

    public function testThreePlayerTournamentGivesAByeAndForfeitsAbsentPlayers(): void
    {
        $tokens = [];
        foreach (['alice', 'bruno', 'chloe'] as $name) {
            $token = $this->signUp($name);
            $tokens[$this->ids[$name]] = $token;
        }
        $alice = $tokens[$this->ids['alice']];
        $id = $this->call('POST', '/tournaments', ['name' => 'Trio', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 3], $alice)['tournament']['id'];
        $this->call('POST', "/tournaments/$id/join", [], $tokens[$this->ids['bruno']]);
        $this->call('POST', "/tournaments/$id/join", [], $tokens[$this->ids['chloe']]);
        $state = $this->call('POST', "/tournaments/$id/start", [], $alice)['tournament'];

        $pairings = $state['schedule'][0]['pairings'];
        $byes = array_values(array_filter($pairings, static fn (array $p): bool => $p['result'] === 'bye'));
        $games = array_values(array_filter($pairings, static fn (array $p): bool => $p['gameId'] !== null));
        self::assertCount(1, $byes);
        self::assertCount(1, $games);

        // Ronde 1 : personne ne joue. Après une minute, les Blancs, qui devaient commencer, perdent par forfait.
        $this->clock->advance(60_001);
        $state = $this->call('GET', "/tournaments/$id", [], $alice)['tournament'];
        self::assertSame('0-1', $state['schedule'][0]['pairings'][$games[0]['board'] - 1]['result']);
        $white = $tokens[$games[0]['white']['id']];
        $forfeited = $this->call('GET', '/games/' . $games[0]['gameId'], [], $white)['game'];
        self::assertSame('finished', $forfeited['status']);
        self::assertSame('forfeit', $forfeited['reason']);
        self::assertSame(2, $state['round']);

        // Ronde 2 : les Blancs jouent, les Noirs ne répondent pas et perdent par forfait.
        $game = array_values(array_filter($state['schedule'][1]['pairings'], static fn (array $p): bool => $p['gameId'] !== null))[0];
        $this->call('POST', '/games/' . $game['gameId'] . '/move', ['uci' => 'e2e4', 'ply' => 0], $tokens[$game['white']['id']]);
        $this->clock->advance(60_001);
        $state = $this->call('GET', "/tournaments/$id", [], $alice)['tournament'];
        self::assertSame('1-0', $state['schedule'][1]['pairings'][$game['board'] - 1]['result']);
        self::assertSame(3, $state['round']);

        // Ronde 3 : abandon avant le deuxième coup, compté comme une défaite et non comme une annulation.
        $game = array_values(array_filter($state['schedule'][2]['pairings'], static fn (array $p): bool => $p['gameId'] !== null))[0];
        $resigned = $this->call('POST', '/games/' . $game['gameId'] . '/resign', [], $tokens[$game['black']['id']])['game'];
        self::assertSame('1-0', $resigned['result']);

        $final = $this->call('GET', "/tournaments/$id", [], $alice)['tournament'];
        self::assertSame('finished', $final['status']);
        // Trois parties décisives et trois exemptions : six points en tout.
        self::assertEqualsWithDelta(6.0, array_sum(array_column($final['standings'], 'points')), 0.001);
        self::assertSame([2, 2, 2], array_column($final['standings'], 'played'));
    }

    public function testPlayerBusyElsewhereForfeitsTheRound(): void
    {
        $tokens = [];
        foreach (['alice', 'bruno', 'chloe', 'david', 'emma'] as $name) {
            $token = $this->signUp($name);
            $tokens[$this->ids[$name]] = $token;
        }
        $alice = $tokens[$this->ids['alice']];
        $emma = $tokens[$this->ids['emma']];
        $id = $this->call('POST', '/tournaments', ['name' => 'Occupé', 'initialMs' => 180_000, 'incrementMs' => 0, 'maxPlayers' => 4], $alice)['tournament']['id'];
        foreach (['bruno', 'chloe', 'david'] as $name) {
            $this->call('POST', "/tournaments/$id/join", [], $tokens[$this->ids[$name]]);
        }
        // David commence une partie classée contre Emma juste avant le lancement.
        $david = $tokens[$this->ids['david']];
        $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 0], $david);
        self::assertSame('matched', $this->call('POST', '/seeks', ['initialMs' => 180_000, 'incrementMs' => 0], $emma)['status']);

        $state = $this->call('POST', "/tournaments/$id/start", [], $alice)['tournament'];
        $forfeits = array_values(array_filter($state['schedule'][0]['pairings'], static fn (array $p): bool => $p['gameId'] === null));
        self::assertCount(1, $forfeits);
        $loserIsWhite = $forfeits[0]['white']['id'] === $this->ids['david'];
        self::assertSame($loserIsWhite ? '0-1' : '1-0', $forfeits[0]['result']);
    }

    public function testBlockingSeparatesTwoPlayersEverywhere(): void
    {
        [$a, $b] = $this->friends();
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Salut'], $a);
        $this->call('POST', '/blocks', ['userId' => $this->ids['alice']], $a, 422);
        $this->call('POST', '/blocks', ['userId' => 'inconnu00000'], $a, 404);

        $this->call('POST', '/blocks', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/blocks', ['userId' => $this->ids['bruno']], $a); // sans effet la seconde fois
        self::assertSame(['bruno'], array_column($this->call('GET', '/blocks', [], $a)['users'], 'username'));
        self::assertSame([], $this->call('GET', '/blocks', [], $b)['users'], 'le joueur bloqué ne voit rien');

        // L'amitié et la conversation disparaissent, des deux côtés.
        self::assertSame([], $this->call('GET', '/friends', [], $a)['friends']);
        self::assertSame([], $this->call('GET', '/friends', [], $b)['friends']);
        $this->call('GET', '/friends/' . $this->ids['alice'] . '/messages', [], $b, 403);

        // Ni recherche ni demande d'ami, dans un sens comme dans l'autre.
        self::assertSame([], $this->call('GET', '/users', [], $a, 200, ['q' => 'bru'])['users']);
        self::assertSame([], $this->call('GET', '/users', [], $b, 200, ['q' => 'ali'])['users']);
        $this->call('POST', '/friends', ['userId' => $this->ids['bruno']], $a, 409);
        $this->call('POST', '/friends', ['userId' => $this->ids['alice']], $b, 404);

        // Ni invitation ni appariement.
        $code = $this->call('POST', '/invitations', ['initialMs' => 300_000, 'incrementMs' => 0, 'color' => 'white'], $a)['invitation']['code'];
        $this->call('POST', "/invitations/$code/accept", [], $b, 403);
        $control = ['initialMs' => 180_000, 'incrementMs' => 2000];
        self::assertSame('waiting', $this->call('POST', '/seeks', $control, $a)['status']);
        self::assertSame('waiting', $this->call('POST', '/seeks', $control, $b)['status']);
        $c = $this->signUp('chloe');
        self::assertSame('matched', $this->call('POST', '/seeks', $control, $c)['status'], 'un tiers reste appariable');

        // Pas de revanche non plus après une partie commune, quel que soit celui qui la demande.
        $shared = $this->call('GET', '/inbox', [], $c)['activeGameId'];
        $game = $this->call('POST', "/games/$shared/resign", [], $c)['game'];
        $rival = $game[$game['you'] === 'w' ? 'black' : 'white']['username'] === 'alice' ? $a : $b;
        $this->call('POST', '/blocks', ['userId' => $this->ids['chloe']], $rival);
        $this->call('POST', "/games/$shared/rematch", [], $c, 403);
        $this->call('POST', "/games/$shared/rematch", [], $rival, 403);
        $this->call('DELETE', '/blocks/' . $this->ids['chloe'], [], $rival);
        self::assertSame($game['you'], $this->call('POST', "/games/$shared/rematch", [], $c)['game']['rematchOfferBy'], 'la revanche redevient possible après déblocage');

        // Le déblocage rétablit la recherche, pas l'amitié.
        $this->call('DELETE', '/blocks/' . $this->ids['bruno'], [], $a);
        self::assertSame([], $this->call('GET', '/blocks', [], $a)['users']);
        self::assertSame('none', $this->call('GET', '/users', [], $a, 200, ['q' => 'bru'])['users'][0]['relation']);
        self::assertSame('outgoing', $this->call('POST', '/friends', ['userId' => $this->ids['alice']], $b)['relation']);
    }

    public function testReportsAreStoredWithEvidenceAndRateLimited(): void
    {
        [$a, $b] = $this->friends();
        $this->call('POST', '/friends/' . $this->ids['alice'] . '/messages', ['body' => 'Message déplacé'], $b);
        $this->call('POST', '/friends/' . $this->ids['bruno'] . '/messages', ['body' => 'Réponse d\'alice'], $a);

        $this->call('POST', '/reports', ['userId' => $this->ids['alice'], 'reason' => 'other'], $a, 422);
        $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'inconnu'], $a, 422);
        $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'other', 'details' => str_repeat('x', 501)], $a, 422);
        $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'cheating', 'gameId' => 'inconnue0000'], $a, 422);

        $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'insults', 'details' => 'Propos insultants'], $a);
        $moderation = (new \ReflectionProperty($this->kernel, 'moderation'))->getValue($this->kernel);
        $db = (new \ReflectionProperty($moderation, 'db'))->getValue($moderation);
        $rows = $db->all('SELECT * FROM reports');
        self::assertCount(1, $rows);
        self::assertSame([$this->ids['alice'], $this->ids['bruno'], 'insults', 'Propos insultants', 'open'], [
            $rows[0]['reporter_id'], $rows[0]['reported_id'], $rows[0]['reason'], $rows[0]['details'], $rows[0]['status'],
        ]);
        $evidence = json_decode($rows[0]['evidence'], true);
        self::assertSame(['Message déplacé'], array_column($evidence, 'body'), 'seuls les messages reçus du joueur signalé sont joints');

        // Un signalement pour triche peut citer la partie qui a opposé les deux joueurs.
        $challenge = $this->call('POST', '/friends/' . $this->ids['bruno'] . '/challenge', ['initialMs' => 300_000, 'incrementMs' => 0], $a)['challenge'];
        $gameId = $this->call('POST', '/challenges/' . $challenge['id'] . '/accept', [], $b)['challenge']['gameId'];
        $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'cheating', 'gameId' => $gameId], $a);

        for ($i = 0; $i < 3; $i++) {
            $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'other'], $a);
        }
        $this->call('POST', '/reports', ['userId' => $this->ids['bruno'], 'reason' => 'other'], $a, 429);

        // La suppression du compte signalé efface les signalements.
        $this->call('POST', '/blocks', ['userId' => $this->ids['bruno']], $a);
        $this->call('POST', '/me/delete', ['password' => 'secret-bruno-123'], $b);
        self::assertSame([], $db->all('SELECT id FROM reports'));
        self::assertSame([], $this->call('GET', '/blocks', [], $a)['users']);
    }
}
