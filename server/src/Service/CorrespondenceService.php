<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Push\PushService;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;

/**
 * Parties par correspondance entre amis : propositions, et liste des parties du joueur.
 *
 * Les propositions ont leur propre table et leurs propres routes : une application antérieure, qui ne connaît
 * que les défis en direct, ne les voit pas et continue de fonctionner. Une fois acceptée, la partie se joue par
 * les routes ordinaires de {@see GameService}. Règles : docs/CORRESPONDANCE.md.
 */
final class CorrespondenceService
{
    public const MIN_DAYS = 1;
    public const MAX_DAYS = 14;
    /** Une proposition reste ouverte une semaine : l'ami n'a pas besoin d'être connecté. */
    public const PROPOSAL_LIFETIME_MS = 7 * GameService::DAY_MS;
    public const MAX_PENDING = 10;

    public function __construct(
        private Database $db,
        private Clock $clock,
        private GameService $games,
        private SocialService $social,
        private ?PushService $push = null,
    ) {
    }

    /** @return array{proposal: array<string, mixed>} */
    public function propose(string $userId, string $friendId, int $daysPerMove): array
    {
        $this->social->assertFriends($userId, $friendId);
        if ($daysPerMove < self::MIN_DAYS || $daysPerMove > self::MAX_DAYS) {
            throw new ApiError(422, 'invalid_time_control', 'Le délai par coup va de ' . self::MIN_DAYS . ' à ' . self::MAX_DAYS . ' jours.');
        }
        $id = Ids::random();
        $this->db->transaction(function () use ($userId, $friendId, $daysPerMove, $id): void {
            $this->db->one('SELECT id FROM users WHERE id = ?' . $this->db->forUpdate(), [$userId]);
            $now = $this->clock->nowMs();
            $this->db->run('DELETE FROM correspondence_proposals WHERE created_at <= ?', [$now - self::PROPOSAL_LIFETIME_MS]);
            $this->games->assertCorrespondenceRoom($userId, $userId);
            $pending = $this->db->one('SELECT COUNT(*) AS n FROM correspondence_proposals WHERE from_id = ?', [$userId]);
            if ((int) ($pending['n'] ?? 0) >= self::MAX_PENDING) {
                throw new ApiError(409, 'too_many_proposals', 'Tu as déjà ' . self::MAX_PENDING . ' propositions en attente.');
            }
            $this->db->run(
                'INSERT INTO correspondence_proposals (id, from_id, to_id, days_per_move, created_at) VALUES (?, ?, ?, ?, ?)',
                [$id, $userId, $friendId, $daysPerMove, $now],
            );
        });
        $this->push?->queue($friendId, $userId, 'correspondence', [], [(string) $daysPerMove]);

        return ['proposal' => $this->present($this->find($id, $userId))];
    }

    /** @return array{gameId: string} */
    public function accept(string $userId, string $id): array
    {
        return $this->db->transaction(function () use ($userId, $id): array {
            $proposal = $this->find($id, $userId, lock: true);
            if ($proposal['to_id'] !== $userId) {
                throw new ApiError(403, 'not_your_challenge', "Cette proposition ne t'est pas adressée.");
            }
            $players = random_int(0, 1) === 0 ? [$proposal['from_id'], $userId] : [$userId, $proposal['from_id']];
            $gameId = $this->games->createCorrespondence($players[0], $players[1], (int) $proposal['days_per_move'], $userId);
            $this->db->run('DELETE FROM correspondence_proposals WHERE id = ?', [$id]);
            $this->push?->queue($proposal['from_id'], $userId, 'correspondence_accept', ['gameId' => $gameId]);

            return ['gameId' => $gameId];
        });
    }

    /** Refus par le destinataire ou annulation par l'auteur. */
    public function decline(string $userId, string $id): void
    {
        $this->find($id, $userId);
        $this->db->run('DELETE FROM correspondence_proposals WHERE id = ?', [$id]);
    }

    /**
     * Tout ce que montre l'écran des parties par correspondance.
     *
     * @return array{games: list<array<string, mixed>>, received: list<array<string, mixed>>, sent: list<array<string, mixed>>}
     */
    public function index(string $userId): array
    {
        return [
            'games' => $this->games->correspondence($userId),
            'received' => $this->proposals('to_id', $userId),
            'sent' => $this->proposals('from_id', $userId),
        ];
    }

    /** @return array{yourTurn: int, received: int} ce qui attend le joueur, pour les pastilles */
    public function waiting(string $userId): array
    {
        $row = $this->db->one(
            'SELECT COUNT(*) AS n FROM correspondence_proposals WHERE to_id = ? AND created_at > ?',
            [$userId, $this->clock->nowMs() - self::PROPOSAL_LIFETIME_MS],
        );

        return ['yourTurn' => $this->games->correspondenceTurns($userId), 'received' => (int) ($row['n'] ?? 0)];
    }

    /** Compte supprimé : ses propositions disparaissent et ses parties en cours sont abandonnées. */
    public function purgeUser(string $userId): void
    {
        $this->db->run('DELETE FROM correspondence_proposals WHERE from_id = ? OR to_id = ?', [$userId, $userId]);
        $this->games->resignCorrespondence($userId);
    }

    /** @return list<array<string, mixed>> */
    private function proposals(string $side, string $userId): array
    {
        return array_map(
            fn (array $row): array => $this->present($row),
            $this->db->all(
                "SELECT * FROM correspondence_proposals WHERE $side = ? AND created_at > ? ORDER BY created_at DESC, id",
                [$userId, $this->clock->nowMs() - self::PROPOSAL_LIFETIME_MS],
            ),
        );
    }

    /** @return array<string, mixed> */
    private function find(string $id, string $userId, bool $lock = false): array
    {
        $row = $this->db->one('SELECT * FROM correspondence_proposals WHERE id = ?' . ($lock ? $this->db->forUpdate() : ''), [$id]);
        if ($row === null || ($row['from_id'] !== $userId && $row['to_id'] !== $userId)
            || $this->clock->nowMs() >= (int) $row['created_at'] + self::PROPOSAL_LIFETIME_MS) {
            throw new ApiError(404, 'challenge_not_found', "Cette proposition n'est plus disponible.");
        }

        return $row;
    }

    /**
     * @param array<string, mixed> $row
     * @return array<string, mixed>
     */
    private function present(array $row): array
    {
        return [
            'id' => $row['id'],
            'from' => $this->social->card($row['from_id']),
            'to' => $this->social->card($row['to_id']),
            'daysPerMove' => (int) $row['days_per_move'],
            'expiresAt' => (int) $row['created_at'] + self::PROPOSAL_LIFETIME_MS,
        ];
    }
}
