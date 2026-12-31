<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Push\PushService;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;
use PDOException;

/** Amis, présence, messagerie entre amis et défis directs (parties amicales). */
final class SocialService
{
    public const ONLINE_MS = 60_000;
    public const CHALLENGE_LIFETIME_MS = 300_000;
    public const MAX_FRIENDS = 200;
    public const MESSAGE_MAX_LENGTH = 500;
    public const CONVERSATION_LIMIT = 100;

    public function __construct(private Database $db, private Clock $clock, private GameService $games, private RateLimiter $limiter, private ModerationService $moderation, private ?PushService $push = null)
    {
    }

    /** Note que le joueur est actif ; appelé à chaque requête authentifiée, écrit au plus toutes les 20 s. */
    public function touch(string $userId): void
    {
        $now = $this->clock->nowMs();
        $row = $this->db->one('SELECT seen_at FROM presence WHERE user_id = ?', [$userId]);
        if ($row === null) {
            try {
                $this->db->run('INSERT INTO presence (user_id, seen_at) VALUES (?, ?)', [$userId, $now]);
            } catch (PDOException $error) {
                if (!Database::isUniqueViolation($error)) {
                    throw $error;
                }
            }
        } elseif ($now - (int) $row['seen_at'] > 20_000) {
            $this->db->run('UPDATE presence SET seen_at = ? WHERE user_id = ?', [$now, $userId]);
        }
    }

    /** @return array<string, mixed> */
    public function search(string $userId, string $query): array
    {
        $query = trim($query);
        if (!preg_match('/^[\p{L}\p{N}_-]{2,20}$/u', $query)) {
            throw new ApiError(422, 'invalid_query', 'Saisis au moins deux caractères du pseudo.');
        }
        $pattern = str_replace(['!', '_', '%'], ['!!', '!_', '!%'], mb_strtolower($query)) . '%';
        $rows = $this->db->all(
            "SELECT id FROM users WHERE username_key LIKE ? ESCAPE '!' AND deleted_at IS NULL AND id <> ?
             ORDER BY username_key LIMIT 20",
            [$pattern, $userId],
        );

        // Un blocage, dans un sens ou dans l'autre, masque le joueur.
        $rows = array_values(array_filter($rows, fn (array $row): bool => !$this->moderation->separated($userId, $row['id'])));

        return ['users' => array_map(
            fn (array $row): array => $this->card($row['id']) + ['relation' => $this->relation($userId, $row['id'])],
            $rows,
        )];
    }

    /** Demande d'ami ; si l'autre joueur a déjà fait la demande, elle est acceptée. */
    public function request(string $userId, string $targetId): array
    {
        if ($targetId === $userId) {
            throw new ApiError(422, 'self_friend', 'Tu ne peux pas t\'ajouter toi-même.');
        }
        $this->assertUser($targetId);
        if ($this->moderation->hasBlocked($userId, $targetId)) {
            throw new ApiError(409, 'blocked', 'Débloque ce joueur avant de l\'ajouter.');
        }
        if ($this->moderation->hasBlocked($targetId, $userId)) {
            // Même réponse que pour un compte inexistant : le blocage n'est pas révélé.
            throw new ApiError(404, 'user_not_found', 'Joueur introuvable.');
        }
        $this->limiter->hit("friend:$userId", 30, 3_600_000);

        return $this->db->transaction(function () use ($userId, $targetId): array {
            $link = $this->link($userId, $targetId);
            if ($link === null) {
                $this->assertRoom($userId);
                $this->db->run(
                    "INSERT INTO friendships (requester_id, addressee_id, status, created_at) VALUES (?, ?, 'pending', ?)",
                    [$userId, $targetId, $this->clock->nowMs()],
                );
                $this->push?->queue($targetId, $userId, 'friend_request');
            } elseif ($link['status'] === 'pending' && $link['addressee_id'] === $userId) {
                $this->confirm($userId, $targetId);
                $this->push?->queue($targetId, $userId, 'friend_accept');
            }

            return ['relation' => $this->relation($userId, $targetId)];
        });
    }

    /** @return array<string, mixed> */
    public function accept(string $userId, string $otherId): array
    {
        return $this->db->transaction(function () use ($userId, $otherId): array {
            $link = $this->link($userId, $otherId);
            if ($link === null || $link['status'] !== 'pending' || $link['addressee_id'] !== $userId) {
                throw new ApiError(404, 'request_not_found', 'Demande introuvable.');
            }
            $this->confirm($userId, $otherId);
            $this->push?->queue($otherId, $userId, 'friend_accept');

            return ['relation' => 'friend'];
        });
    }

    /** Refuse une demande, annule la sienne ou retire un ami ; la conversation est effacée. */
    public function remove(string $userId, string $otherId): void
    {
        $this->db->transaction(function () use ($userId, $otherId): void {
            $this->db->run(
                'DELETE FROM friendships WHERE (requester_id = ? AND addressee_id = ?) OR (requester_id = ? AND addressee_id = ?)',
                [$userId, $otherId, $otherId, $userId],
            );
            $this->db->run(
                'DELETE FROM messages WHERE (sender_id = ? AND recipient_id = ?) OR (sender_id = ? AND recipient_id = ?)',
                [$userId, $otherId, $otherId, $userId],
            );
            $this->db->run(
                "DELETE FROM challenges WHERE status = 'pending' AND ((from_id = ? AND to_id = ?) OR (from_id = ? AND to_id = ?))",
                [$userId, $otherId, $otherId, $userId],
            );
            $this->db->run(
                'DELETE FROM correspondence_proposals WHERE (from_id = ? AND to_id = ?) OR (from_id = ? AND to_id = ?)',
                [$userId, $otherId, $otherId, $userId],
            );
        });
    }

    /** @return array<string, mixed> amis, demandes reçues, demandes envoyées */
    public function friends(string $userId): array
    {
        $unread = [];
        foreach ($this->db->all(
            'SELECT sender_id, COUNT(*) AS n FROM messages WHERE recipient_id = ? AND read_at IS NULL GROUP BY sender_id',
            [$userId],
        ) as $row) {
            $unread[$row['sender_id']] = (int) $row['n'];
        }
        $friends = $incoming = $outgoing = [];
        foreach ($this->db->all(
            'SELECT * FROM friendships WHERE requester_id = ? OR addressee_id = ? ORDER BY created_at',
            [$userId, $userId],
        ) as $link) {
            $mine = $link['requester_id'] === $userId;
            $other = $mine ? $link['addressee_id'] : $link['requester_id'];
            $card = $this->card($other);
            if ($link['status'] === 'accepted') {
                $friends[] = $card + ['unread' => $unread[$other] ?? 0];
            } elseif ($mine) {
                $outgoing[] = $card;
            } else {
                $incoming[] = $card;
            }
        }
        usort($friends, static fn (array $a, array $b): int => [$b['online'], mb_strtolower($a['username'])] <=> [$a['online'], mb_strtolower($b['username'])]);

        return ['friends' => $friends, 'incoming' => $incoming, 'outgoing' => $outgoing];
    }

    /** Conversation avec un ami, du plus ancien au plus récent ; marque ses messages comme lus. */
    public function messages(string $userId, string $friendId): array
    {
        $this->assertFriends($userId, $friendId);
        $this->db->run(
            'UPDATE messages SET read_at = ? WHERE recipient_id = ? AND sender_id = ? AND read_at IS NULL',
            [$this->clock->nowMs(), $userId, $friendId],
        );
        $rows = $this->db->all(
            'SELECT * FROM messages WHERE (sender_id = ? AND recipient_id = ?) OR (sender_id = ? AND recipient_id = ?)
             ORDER BY created_at DESC, id DESC LIMIT ' . self::CONVERSATION_LIMIT,
            [$userId, $friendId, $friendId, $userId],
        );

        return [
            'friend' => $this->card($friendId),
            'messages' => array_map(static fn (array $row): array => [
                'id' => $row['id'],
                'mine' => $row['sender_id'] === $userId,
                'body' => $row['body'],
                'createdAt' => (int) $row['created_at'],
                'read' => $row['read_at'] !== null,
            ], array_reverse($rows)),
        ];
    }

    /** @return array<string, mixed> */
    public function send(string $userId, string $friendId, string $body): array
    {
        $this->assertFriends($userId, $friendId);
        $body = trim((string) preg_replace('/[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]/u', '', $body));
        if ($body === '' || mb_strlen($body) > self::MESSAGE_MAX_LENGTH) {
            throw new ApiError(422, 'invalid_message', 'Le message doit contenir 1 à ' . self::MESSAGE_MAX_LENGTH . ' caractères.');
        }
        $this->limiter->hit("message:$userId", 30, 60_000);
        $this->db->run(
            'INSERT INTO messages (id, sender_id, recipient_id, body, created_at) VALUES (?, ?, ?, ?, ?)',
            [Ids::random(), $userId, $friendId, $body, $this->clock->nowMs()],
        );
        $this->push?->queue($friendId, $userId, 'message', text: $body);

        return $this->messages($userId, $friendId);
    }

    /** Défie un ami : partie amicale créée dès qu'il accepte. Un seul défi en attente par joueur. */
    public function challenge(string $userId, string $friendId, int $initialMs, int $incrementMs): array
    {
        $this->assertFriends($userId, $friendId);
        MatchmakingService::assertTimeControl($initialMs, $incrementMs);
        $now = $this->clock->nowMs();
        $id = Ids::random();
        $this->db->transaction(function () use ($userId, $friendId, $initialMs, $incrementMs, $now, $id): void {
            $this->db->run("DELETE FROM challenges WHERE (from_id = ? AND status = 'pending') OR created_at < ?", [$userId, $now - 86_400_000]);
            $this->db->run(
                "INSERT INTO challenges (id, from_id, to_id, initial_ms, increment_ms, status, created_at) VALUES (?, ?, ?, ?, ?, 'pending', ?)",
                [$id, $userId, $friendId, $initialMs, $incrementMs, $now],
            );
        });
        $this->push?->queue($friendId, $userId, 'challenge', ['challengeId' => $id], [self::timeControlLabel($initialMs, $incrementMs)]);

        return ['challenge' => $this->presentChallenge($this->findChallenge($id, $userId))];
    }

    /** @return array<string, mixed> */
    public function showChallenge(string $userId, string $id): array
    {
        return ['challenge' => $this->presentChallenge($this->findChallenge($id, $userId))];
    }

    /** @return array<string, mixed> */
    public function acceptChallenge(string $userId, string $id): array
    {
        return $this->db->transaction(function () use ($userId, $id): array {
            $challenge = $this->findChallenge($id, $userId, lock: true);
            if ($challenge['to_id'] !== $userId) {
                throw new ApiError(403, 'not_your_challenge', 'Ce défi ne t\'est pas adressé.');
            }
            if ($this->challengeStatus($challenge) !== 'pending') {
                throw new ApiError(410, 'challenge_closed', 'Ce défi n\'est plus disponible.');
            }
            $fromWhite = random_int(0, 1) === 0;
            $gameId = $this->games->create(
                $fromWhite ? $challenge['from_id'] : $userId,
                $fromWhite ? $userId : $challenge['from_id'],
                (int) $challenge['initial_ms'], (int) $challenge['increment_ms'], false,
            );
            $this->db->run("UPDATE challenges SET status = 'accepted', game_id = ? WHERE id = ?", [$gameId, $id]);
            $this->push?->queue($challenge['from_id'], $userId, 'challenge_accept', ['gameId' => $gameId]);

            return ['challenge' => $this->presentChallenge($this->findChallenge($id, $userId))];
        });
    }

    /** Refus par le destinataire ou annulation par l'auteur. */
    public function declineChallenge(string $userId, string $id): void
    {
        $this->findChallenge($id, $userId);
        $this->db->run("UPDATE challenges SET status = 'declined' WHERE id = ? AND status = 'pending'", [$id]);
    }

    /** Ce qui attend le joueur : demandes d'ami, messages non lus, défis reçus. */
    public function inbox(string $userId): array
    {
        $now = $this->clock->nowMs();
        $requests = array_map(
            fn (array $row): array => $this->card($row['requester_id']),
            $this->db->all("SELECT requester_id FROM friendships WHERE addressee_id = ? AND status = 'pending' ORDER BY created_at", [$userId]),
        );
        $unread = [];
        foreach ($this->db->all(
            'SELECT sender_id, COUNT(*) AS n, MAX(created_at) AS latest FROM messages
             WHERE recipient_id = ? AND read_at IS NULL GROUP BY sender_id ORDER BY latest DESC',
            [$userId],
        ) as $row) {
            $last = $this->db->one(
                'SELECT body FROM messages WHERE recipient_id = ? AND sender_id = ? AND read_at IS NULL ORDER BY created_at DESC, id DESC LIMIT 1',
                [$userId, $row['sender_id']],
            );
            $unread[] = ['from' => $this->card($row['sender_id']), 'count' => (int) $row['n'], 'preview' => $last['body'] ?? '', 'latestAt' => (int) $row['latest']];
        }
        $challenges = array_map(
            fn (array $row): array => $this->presentChallenge($row),
            $this->db->all(
                "SELECT * FROM challenges WHERE to_id = ? AND status = 'pending' AND created_at > ? ORDER BY created_at DESC",
                [$userId, $now - self::CHALLENGE_LIFETIME_MS],
            ),
        );

        return [
            'requests' => $requests,
            'unread' => $unread,
            'challenges' => $challenges,
            'activeGameId' => $this->games->activeGameId($userId),
        ];
    }

    /** Efface les traces sociales d'un compte supprimé. */
    public function purgeUser(string $userId): void
    {
        $this->db->run('DELETE FROM friendships WHERE requester_id = ? OR addressee_id = ?', [$userId, $userId]);
        $this->db->run('DELETE FROM messages WHERE sender_id = ? OR recipient_id = ?', [$userId, $userId]);
        $this->db->run('DELETE FROM challenges WHERE from_id = ? OR to_id = ?', [$userId, $userId]);
        $this->db->run('DELETE FROM presence WHERE user_id = ?', [$userId]);
    }

    // --- Mécanique interne ---

    /** @return array<string, mixed> */
    public function card(string $userId): array
    {
        $user = $this->db->one(
            'SELECT u.id, u.username, u.avatar, p.seen_at FROM users u LEFT JOIN presence p ON p.user_id = u.id WHERE u.id = ?',
            [$userId],
        );

        return [
            'id' => $userId,
            'username' => $user['username'] ?? '?',
            'avatar' => $user['avatar'] ?? 'person.fill',
            'online' => $user !== null && $user['seen_at'] !== null && $this->clock->nowMs() - (int) $user['seen_at'] < self::ONLINE_MS,
        ];
    }

    /** Cadence telle qu'on la dit : « 5+3 », « 10+0 », « 0,5+0 » pour trente secondes. */
    public static function timeControlLabel(int $initialMs, int $incrementMs): string
    {
        $minutes = $initialMs / 60_000;

        return str_replace('.', ',', (string) (floor($minutes) == $minutes ? (int) $minutes : round($minutes, 2))) . '+' . intdiv($incrementMs, 1000);
    }

    /** @return array<string, mixed>|null */
    private function link(string $a, string $b): ?array
    {
        return $this->db->one(
            'SELECT * FROM friendships WHERE (requester_id = ? AND addressee_id = ?) OR (requester_id = ? AND addressee_id = ?)',
            [$a, $b, $b, $a],
        );
    }

    /** Relation vue par `$userId` : none, friend, incoming (demande reçue) ou outgoing (demande envoyée). */
    private function relation(string $userId, string $otherId): string
    {
        $link = $this->link($userId, $otherId);
        if ($link === null) {
            return 'none';
        }
        if ($link['status'] === 'accepted') {
            return 'friend';
        }

        return $link['requester_id'] === $userId ? 'outgoing' : 'incoming';
    }

    private function confirm(string $userId, string $otherId): void
    {
        $this->assertRoom($userId);
        $this->assertRoom($otherId);
        $this->db->run(
            "UPDATE friendships SET status = 'accepted' WHERE (requester_id = ? AND addressee_id = ?) OR (requester_id = ? AND addressee_id = ?)",
            [$userId, $otherId, $otherId, $userId],
        );
    }

    private function assertRoom(string $userId): void
    {
        $row = $this->db->one('SELECT COUNT(*) AS n FROM friendships WHERE requester_id = ? OR addressee_id = ?', [$userId, $userId]);
        if ((int) ($row['n'] ?? 0) >= self::MAX_FRIENDS) {
            throw new ApiError(409, 'too_many_friends', 'Liste d\'amis pleine.');
        }
    }

    private function assertUser(string $userId): void
    {
        if ($this->db->one('SELECT id FROM users WHERE id = ? AND deleted_at IS NULL', [$userId]) === null) {
            throw new ApiError(404, 'user_not_found', 'Joueur introuvable.');
        }
    }

    public function assertFriends(string $userId, string $otherId): void
    {
        if ($this->relation($userId, $otherId) !== 'friend') {
            throw new ApiError(403, 'not_friends', 'Vous n\'êtes pas amis.');
        }
    }

    /** @return array<string, mixed> */
    private function findChallenge(string $id, string $userId, bool $lock = false): array
    {
        $challenge = $this->db->one('SELECT * FROM challenges WHERE id = ?' . ($lock ? $this->db->forUpdate() : ''), [$id]);
        if ($challenge === null || ($challenge['from_id'] !== $userId && $challenge['to_id'] !== $userId)) {
            throw new ApiError(404, 'challenge_not_found', 'Défi introuvable.');
        }

        return $challenge;
    }

    /** @param array<string, mixed> $challenge */
    private function challengeStatus(array $challenge): string
    {
        if ($challenge['status'] === 'pending' && $this->clock->nowMs() > (int) $challenge['created_at'] + self::CHALLENGE_LIFETIME_MS) {
            return 'expired';
        }

        return $challenge['status'];
    }

    /**
     * @param array<string, mixed> $challenge
     * @return array<string, mixed>
     */
    private function presentChallenge(array $challenge): array
    {
        return [
            'id' => $challenge['id'],
            'from' => $this->card($challenge['from_id']),
            'to' => $this->card($challenge['to_id']),
            'initialMs' => (int) $challenge['initial_ms'],
            'incrementMs' => (int) $challenge['increment_ms'],
            'status' => $this->challengeStatus($challenge),
            'gameId' => $challenge['game_id'],
            'expiresAt' => (int) $challenge['created_at'] + self::CHALLENGE_LIFETIME_MS,
        ];
    }
}
