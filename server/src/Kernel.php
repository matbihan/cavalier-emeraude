<?php

declare(strict_types=1);

namespace ChessArena;

use ChessArena\Auth\AppleTokenClient;
use ChessArena\Auth\OidcIdTokenVerifier;
use ChessArena\Auth\IdTokenVerifier;
use ChessArena\Mail\ArrayMailer;
use ChessArena\Mail\Mailer;
use ChessArena\Push\PushSender;
use ChessArena\Push\PushService;
use ChessArena\Service\AuthService;
use ChessArena\Service\CorrespondenceService;
use ChessArena\Service\EmailCodeService;
use ChessArena\Service\GameService;
use ChessArena\Service\InvitationService;
use ChessArena\Service\MatchmakingService;
use ChessArena\Service\ModerationService;
use ChessArena\Service\ProgressService;
use ChessArena\Service\RateLimiter;
use ChessArena\Service\RatingService;
use ChessArena\Service\SessionService;
use ChessArena\Service\SocialService;
use ChessArena\Service\TournamentService;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use Throwable;

/**
 * Routeur HTTP de l'API. Reçoit une requête décodée, renvoie [statut, corps JSON] :
 * aucune dépendance aux variables globales, donc testable sans serveur web.
 */
final class Kernel
{
    public const API_VERSION = 1;

    private RatingService $ratings;
    private AuthService $auth;
    private SessionService $sessions;
    private EmailCodeService $emailCodes;
    private GameService $games;
    private MatchmakingService $matchmaking;
    private InvitationService $invitations;
    private SocialService $social;
    private ModerationService $moderation;
    private CorrespondenceService $correspondence;
    private TournamentService $tournaments;
    private PushService $push;
    private ProgressService $progress;
    private RateLimiter $limiter;

    /** @param array<string, PushSender> $pushSenders services de notification par plate-forme ; vide : aucune notification distante */
    public function __construct(Database $db, Clock $clock, private int $longPollSeconds = 20, private bool $debug = false, ?Mailer $mailer = null, ?IdTokenVerifier $google = null, ?IdTokenVerifier $apple = null, ?AppleTokenClient $appleTokens = null, array $pushSenders = [])
    {
        $this->ratings = new RatingService($db, $clock);
        $this->limiter = $limiter = new RateLimiter($db, $clock);
        $this->progress = new ProgressService($db, $clock);
        // Sans transport fourni (tests), les messages restent en mémoire.
        $this->emailCodes = new EmailCodeService($db, $clock, $mailer ?? new ArrayMailer(), $limiter);
        $this->sessions = new SessionService($db, $clock);
        $this->auth = new AuthService($db, $clock, $this->ratings, $limiter, $this->emailCodes,
            // Sans vérificateur fourni, la connexion avec Google ou avec Apple est fermée.
            $google ?? OidcIdTokenVerifier::google([], static fn (): array => [], $clock),
            $apple ?? OidcIdTokenVerifier::apple([], static fn (): array => [], $clock),
            $appleTokens ?? AppleTokenClient::closed($clock),
            $this->sessions);
        $this->push = new PushService($db, $clock, $pushSenders);
        $this->games = new GameService($db, $clock, $this->ratings, $this->push);
        $this->moderation = new ModerationService($db, $clock, $limiter);
        $this->matchmaking = new MatchmakingService($db, $clock, $this->ratings, $this->games, $this->moderation);
        $this->invitations = new InvitationService($db, $clock, $this->games, $this->moderation);
        $this->social = new SocialService($db, $clock, $this->games, $limiter, $this->moderation, $this->push);
        $this->correspondence = new CorrespondenceService($db, $clock, $this->games, $this->social, $this->push);
        $this->tournaments = new TournamentService($db, $clock, $this->games);
    }

    /**
     * @param array<string, mixed> $query
     * @param array<string, mixed> $body
     * @return array{0: int, 1: array<string, mixed>}
     */
    public function handle(string $method, string $path, array $query = [], array $body = [], ?string $token = null, string $ip = ''): array
    {
        try {
            return [200, $this->route($method, '/' . trim($path, '/'), $query, $body, $token, $ip)];
        } catch (ApiError $error) {
            $this->push->discard();

            return [$error->status, ['error' => ['code' => $error->errorCode, 'message' => $error->getMessage()] + $error->details]];
        } catch (Throwable $error) {
            $this->push->discard();
            error_log('[ChessArena] ' . $error);

            return [500, ['error' => [
                'code' => 'server_error',
                'message' => $this->debug ? $error->getMessage() : 'Erreur du serveur. Réessaie dans un instant.',
            ]]];
        }
    }

    public function hasPendingNotifications(): bool
    {
        return $this->push->hasPending();
    }

    /** Envoie les notifications nées de la dernière requête ; à appeler une fois la réponse rendue. */
    public function deliverNotifications(): int
    {
        return $this->push->deliver();
    }

    /**
     * @param array<string, mixed> $query
     * @param array<string, mixed> $body
     * @return array<string, mixed>
     */
    private function route(string $method, string $path, array $query, array $body, ?string $token, string $ip): array
    {
        $prefix = '/api/v' . self::API_VERSION;
        if (!str_starts_with($path, $prefix)) {
            throw new ApiError(404, 'not_found', 'Ressource introuvable.');
        }
        $route = $method . ' ' . (substr($path, strlen($prefix)) ?: '/');
        $m = [];

        // Routes publiques.
        switch (true) {
            case $route === 'GET /health':
                return ['status' => 'ok', 'apiVersion' => self::API_VERSION, 'longPollSeconds' => $this->longPollSeconds, 'email' => $this->emailCodes->isAvailable(), 'google' => $this->auth->googleAvailable(), 'apple' => $this->auth->appleAvailable(), 'push' => $this->push->availability(), 'progress' => true, 'sessions' => true];
            case $route === 'POST /auth/register':
                return $this->auth->register(self::str($body, 'email'), self::str($body, 'username'), self::str($body, 'password'), $ip);
            case $route === 'POST /auth/login':
                return $this->auth->login(self::str($body, 'email'), self::str($body, 'password'), $ip);
            case $route === 'POST /auth/google':
                return $this->auth->signInWithGoogle(self::str($body, 'idToken'), self::str($body, 'nonce'), $ip);
            case $route === 'POST /auth/apple':
                return $this->auth->signInWithApple(
                    self::str($body, 'idToken'), self::str($body, 'nonce'),
                    is_string($body['name'] ?? null) ? $body['name'] : '',
                    is_string($body['authorizationCode'] ?? null) ? $body['authorizationCode'] : '',
                    $ip,
                );
            case $route === 'POST /auth/password/forgot':
                $this->emailCodes->sendReset(self::str($body, 'email'), $ip);

                return ['ok' => true];
            case $route === 'POST /auth/password/reset':
                return $this->auth->resetPassword(self::str($body, 'email'), self::str($body, 'code'), self::str($body, 'password'), $ip);
        }

        $userId = $this->sessions->authenticate($token);
        $this->social->touch($userId);
        $id = '([a-z0-9]{6,16})';

        switch (true) {
            case $route === 'POST /auth/logout':
                $this->sessions->close((string) $token);

                return ['ok' => true];
            case $route === 'POST /auth/logout-others':
                $this->sessions->closeAll($userId, (string) $token);

                return ['ok' => true];
            case $route === 'GET /me':
                return ['user' => $this->auth->privateProfile($userId), 'activeGameId' => $this->games->activeGameId($userId)];
            case $route === 'PATCH /me':
                return ['user' => $this->auth->updateProfile(
                    $userId,
                    isset($body['username']) ? self::str($body, 'username') : null,
                    isset($body['avatar']) ? self::str($body, 'avatar') : null,
                )];
            case $route === 'POST /me/email/send-code':
                $this->emailCodes->sendVerification($userId);

                return ['ok' => true];
            case $route === 'POST /me/email/verify':
                $this->emailCodes->confirmVerification($userId, self::str($body, 'code'));

                return ['user' => $this->auth->privateProfile($userId)];
            case $route === 'GET /me/ratings/history':
                $category = (string) ($query['category'] ?? 'blitz');
                if (!in_array($category, RatingService::CATEGORIES, true)) {
                    throw new ApiError(422, 'invalid_category', 'Cadence inconnue.');
                }

                return $this->ratings->history($userId, $category);
            case $route === 'POST /me/delete':
                $this->auth->deleteAccount($userId, isset($body['password']) ? self::str($body, 'password') : '');
                $this->correspondence->purgeUser($userId);
                $this->social->purgeUser($userId);
                $this->moderation->purgeUser($userId);
                $this->tournaments->purgeUser($userId);
                $this->push->purgeUser($userId);
                $this->progress->purgeUser($userId);

                return ['ok' => true];
            case $route === 'POST /me/progress':
                $this->limiter->hit('progress:' . $userId, 600, 3_600_000);

                return $this->progress->sync($userId, $body);
            case $route === 'PUT /me/devices':
                $this->push->register(
                    $userId, is_string($body['token'] ?? null) ? $body['token'] : '', is_string($body['platform'] ?? null) ? $body['platform'] : '',
                    is_string($body['environment'] ?? null) ? $body['environment'] : '', $body['families'] ?? null, $body['keys'] ?? null,
                    SessionService::hash((string) $token),
                );

                return ['ok' => true];
            case $route === 'DELETE /me/devices':
                $this->push->unregister($userId, is_string($body['token'] ?? null) ? $body['token'] : '');

                return ['ok' => true];
            case $route === 'GET /users':
                return $this->social->search($userId, (string) ($query['q'] ?? ''));

            case $route === 'GET /inbox':
                return $this->social->inbox($userId) + ['correspondence' => $this->correspondence->waiting($userId)];
            case $route === 'GET /friends':
                return $this->social->friends($userId);
            case $route === 'POST /friends':
                return $this->social->request($userId, self::str($body, 'userId'));
            case preg_match("#^POST /friends/$id/accept$#", $route, $m) === 1:
                return $this->social->accept($userId, $m[1]);
            case preg_match("#^DELETE /friends/$id$#", $route, $m) === 1:
                $this->social->remove($userId, $m[1]);

                return ['ok' => true];
            case preg_match("#^GET /friends/$id/messages$#", $route, $m) === 1:
                return $this->social->messages($userId, $m[1]);
            case preg_match("#^POST /friends/$id/messages$#", $route, $m) === 1:
                return $this->social->send($userId, $m[1], self::str($body, 'body'));
            case preg_match("#^POST /friends/$id/challenge$#", $route, $m) === 1:
                return $this->social->challenge($userId, $m[1], self::int($body, 'initialMs'), self::int($body, 'incrementMs'));
            case preg_match("#^GET /challenges/$id$#", $route, $m) === 1:
                return $this->social->showChallenge($userId, $m[1]);
            case preg_match("#^POST /challenges/$id/accept$#", $route, $m) === 1:
                return $this->social->acceptChallenge($userId, $m[1]);
            case preg_match("#^DELETE /challenges/$id$#", $route, $m) === 1:
                $this->social->declineChallenge($userId, $m[1]);

                return ['ok' => true];

            case $route === 'GET /correspondence':
                return $this->correspondence->index($userId);
            case $route === 'POST /correspondence/proposals':
                return $this->correspondence->propose($userId, self::str($body, 'userId'), self::int($body, 'daysPerMove'));
            case preg_match("#^POST /correspondence/proposals/$id/accept$#", $route, $m) === 1:
                return $this->correspondence->accept($userId, $m[1]);
            case preg_match("#^DELETE /correspondence/proposals/$id$#", $route, $m) === 1:
                $this->correspondence->decline($userId, $m[1]);

                return ['ok' => true];

            case $route === 'GET /blocks':
                return ['users' => array_map(fn (array $row): array => $this->social->card($row['id']), $this->moderation->blocked($userId))];
            case $route === 'POST /blocks':
                // Bloquer rompt aussi l'amitié : conversation et défis en attente sont effacés.
                $this->moderation->block($userId, self::str($body, 'userId'));
                $this->social->remove($userId, self::str($body, 'userId'));

                return ['ok' => true];
            case preg_match("#^DELETE /blocks/$id$#", $route, $m) === 1:
                $this->moderation->unblock($userId, $m[1]);

                return ['ok' => true];
            case $route === 'POST /reports':
                $this->moderation->report(
                    $userId,
                    self::str($body, 'userId'),
                    self::str($body, 'reason'),
                    isset($body['details']) ? self::str($body, 'details') : '',
                    isset($body['gameId']) ? self::str($body, 'gameId') : null,
                );

                return ['ok' => true];

            case $route === 'GET /tournaments':
                return $this->tournaments->index($userId);
            case $route === 'POST /tournaments':
                return $this->tournaments->create(
                    $userId, self::str($body, 'name'), self::int($body, 'initialMs'), self::int($body, 'incrementMs'), self::int($body, 'maxPlayers'),
                );
            case preg_match("#^GET /tournaments/$id$#", $route, $m) === 1:
                return $this->tournaments->show($userId, $m[1]);
            case preg_match("#^POST /tournaments/$id/join$#", $route, $m) === 1:
                return $this->tournaments->join($userId, $m[1]);
            case preg_match("#^POST /tournaments/$id/start$#", $route, $m) === 1:
                return $this->tournaments->start($userId, $m[1]);
            case preg_match("#^POST /tournaments/$id/leave$#", $route, $m) === 1:
                $this->tournaments->leave($userId, $m[1]);

                return ['ok' => true];

            case preg_match('#^GET /users/([a-z0-9]+)$#', $route, $m) === 1:
                return ['user' => $this->auth->publicProfile($m[1])];

            case $route === 'GET /leaderboard':
                $category = (string) ($query['category'] ?? 'blitz');
                if (!in_array($category, RatingService::CATEGORIES, true)) {
                    throw new ApiError(422, 'invalid_category', 'Cadence inconnue.');
                }

                return $this->ratings->leaderboard($category, $userId);

            case $route === 'POST /seeks':
                return $this->matchmaking->seek($userId, self::int($body, 'initialMs'), self::int($body, 'incrementMs'));
            case $route === 'GET /seeks/current':
                return $this->matchmaking->poll($userId);
            case $route === 'DELETE /seeks/current':
                $this->matchmaking->cancel($userId);

                return ['ok' => true];

            case $route === 'POST /invitations':
                return ['invitation' => $this->invitations->create(
                    $userId, self::int($body, 'initialMs'), self::int($body, 'incrementMs'), (string) ($body['color'] ?? 'random'),
                )];
            case preg_match('#^GET /invitations/([A-Za-z0-9]{4,8})$#', $route, $m) === 1:
                return ['invitation' => $this->invitations->show($m[1])];
            case preg_match('#^POST /invitations/([A-Za-z0-9]{4,8})/accept$#', $route, $m) === 1:
                return ['invitation' => $this->invitations->accept($m[1], $userId)];
            case preg_match('#^DELETE /invitations/([A-Za-z0-9]{4,8})$#', $route, $m) === 1:
                $this->invitations->cancel($m[1], $userId);

                return ['ok' => true];

            case $route === 'GET /games':
                return ['games' => $this->games->history($userId, (int) ($query['limit'] ?? 30))];
            case preg_match('#^GET /games/([a-z0-9]+)$#', $route, $m) === 1:
                $since = isset($query['since']) ? (int) $query['since'] : null;
                $wait = min($this->longPollSeconds, max(0, (int) ($query['wait'] ?? 0)));

                return ['game' => $this->games->state($m[1], $userId, $since, $wait)];
            case preg_match('#^POST /games/([a-z0-9]+)/move$#', $route, $m) === 1:
                return ['game' => $this->games->move($m[1], $userId, self::str($body, 'uci'), isset($body['ply']) ? (int) $body['ply'] : null)];
            case preg_match('#^POST /games/([a-z0-9]+)/resign$#', $route, $m) === 1:
                return ['game' => $this->games->resign($m[1], $userId)];
            case preg_match('#^POST /games/([a-z0-9]+)/draw/(offer|accept|decline)$#', $route, $m) === 1:
                return ['game' => $m[2] === 'offer'
                    ? $this->games->offerDraw($m[1], $userId)
                    : $this->games->answerDraw($m[1], $userId, $m[2] === 'accept')];
            case preg_match('#^POST /games/([a-z0-9]+)/rematch$#', $route, $m) === 1:
                $players = $this->games->state($m[1], $userId);
                if ($this->moderation->separated($players['white']['id'], $players['black']['id'])) {
                    throw new ApiError(403, 'blocked', 'Tu ne peux pas jouer contre ce joueur.');
                }

                return ['game' => $this->games->rematch($m[1], $userId)];
        }

        throw new ApiError(404, 'not_found', 'Ressource introuvable.');
    }

    /** @param array<string, mixed> $body */
    private static function str(array $body, string $key): string
    {
        if (!isset($body[$key]) || !is_string($body[$key])) {
            throw new ApiError(422, 'missing_field', "Champ manquant : $key.");
        }

        return $body[$key];
    }

    /** @param array<string, mixed> $body */
    private static function int(array $body, string $key): int
    {
        if (!isset($body[$key]) || !is_int($body[$key])) {
            throw new ApiError(422, 'missing_field', "Champ manquant : $key.");
        }

        return $body[$key];
    }
}
