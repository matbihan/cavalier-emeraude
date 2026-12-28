<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;

/** Invitations par code ou lien : parties amicales, non classées. */
final class InvitationService
{
    public const LIFETIME_MS = 3_600_000;

    public function __construct(private Database $db, private Clock $clock, private GameService $games, private ModerationService $moderation)
    {
    }

    /** @return array<string, mixed> */
    public function create(string $userId, int $initialMs, int $incrementMs, string $color): array
    {
        MatchmakingService::assertTimeControl($initialMs, $incrementMs);
        if (!in_array($color, ['white', 'black', 'random'], true)) {
            throw new ApiError(422, 'invalid_color', 'Couleur invalide.');
        }
        $now = $this->clock->nowMs();
        $this->db->run('DELETE FROM invitations WHERE (creator_id = ? AND game_id IS NULL) OR created_at < ?',
            [$userId, $now - 24 * self::LIFETIME_MS]);
        $code = Ids::inviteCode();
        $this->db->run(
            'INSERT INTO invitations (code, creator_id, initial_ms, increment_ms, creator_color, created_at) VALUES (?, ?, ?, ?, ?, ?)',
            [$code, $userId, $initialMs, $incrementMs, $color, $now],
        );

        return $this->show($code);
    }

    /** @return array<string, mixed> */
    public function show(string $code): array
    {
        $invitation = $this->find($code);
        $creator = $this->db->one('SELECT username, avatar FROM users WHERE id = ?', [$invitation['creator_id']]);
        $expiresAt = (int) $invitation['created_at'] + self::LIFETIME_MS;

        return [
            'code' => $invitation['code'],
            'creator' => ['id' => $invitation['creator_id'], 'username' => $creator['username'] ?? '?', 'avatar' => $creator['avatar'] ?? 'person.fill'],
            'initialMs' => (int) $invitation['initial_ms'],
            'incrementMs' => (int) $invitation['increment_ms'],
            'creatorColor' => $invitation['creator_color'],
            'gameId' => $invitation['game_id'],
            'expiresAt' => $expiresAt,
            'expired' => $invitation['game_id'] === null && $this->clock->nowMs() > $expiresAt,
        ];
    }

    /** @return array<string, mixed> invitation mise à jour, avec l'identifiant de la partie créée */
    public function accept(string $code, string $userId): array
    {
        return $this->db->transaction(function () use ($code, $userId): array {
            $invitation = $this->find($code, lock: true);
            if ($invitation['creator_id'] === $userId) {
                throw new ApiError(409, 'own_invitation', 'Tu ne peux pas accepter ta propre invitation.');
            }
            if ($this->moderation->separated($userId, $invitation['creator_id'])) {
                throw new ApiError(403, 'blocked', 'Tu ne peux pas jouer contre ce joueur.');
            }
            if ($invitation['game_id'] !== null) {
                throw new ApiError(409, 'invitation_used', 'Cette invitation a déjà été acceptée.');
            }
            if ($this->clock->nowMs() > (int) $invitation['created_at'] + self::LIFETIME_MS) {
                throw new ApiError(410, 'invitation_expired', 'Cette invitation a expiré.');
            }
            $creatorIsWhite = match ($invitation['creator_color']) {
                'white' => true,
                'black' => false,
                default => random_int(0, 1) === 0,
            };
            $gameId = $this->games->create(
                $creatorIsWhite ? $invitation['creator_id'] : $userId,
                $creatorIsWhite ? $userId : $invitation['creator_id'],
                (int) $invitation['initial_ms'], (int) $invitation['increment_ms'], false,
            );
            $this->db->run('UPDATE invitations SET game_id = ? WHERE code = ?', [$gameId, $invitation['code']]);

            return $this->show($invitation['code']);
        });
    }

    public function cancel(string $code, string $userId): void
    {
        $this->db->run('DELETE FROM invitations WHERE code = ? AND creator_id = ? AND game_id IS NULL', [self::normalize($code), $userId]);
    }

    /** @return array<string, mixed> */
    private function find(string $code, bool $lock = false): array
    {
        $invitation = $this->db->one('SELECT * FROM invitations WHERE code = ?' . ($lock ? $this->db->forUpdate() : ''), [self::normalize($code)]);
        if ($invitation === null) {
            throw new ApiError(404, 'invitation_not_found', 'Invitation introuvable. Vérifie le code.');
        }

        return $invitation;
    }

    private static function normalize(string $code): string
    {
        return strtoupper(trim($code));
    }
}
