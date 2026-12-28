<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Auth\AppleTokenClient;
use ChessArena\Auth\IdTokenVerifier;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use ChessArena\Support\Ids;
use PDOException;

/** Comptes, mots de passe et jetons d'accès. */
final class AuthService
{
    public function __construct(
        private Database $db,
        private Clock $clock,
        private RatingService $ratings,
        private RateLimiter $limiter,
        private EmailCodeService $emailCodes,
        private IdTokenVerifier $google,
        private IdTokenVerifier $apple,
        private AppleTokenClient $appleTokens,
    ) {
    }

    /** @return array{token: string, user: array<string, mixed>} */
    public function register(string $email, string $username, string $password, string $ip): array
    {
        $this->limiter->hit('register:' . $ip, 10, 3_600_000);
        $email = strtolower(trim($email));
        $username = trim($username);
        if (filter_var($email, FILTER_VALIDATE_EMAIL) === false || strlen($email) > 190) {
            throw new ApiError(422, 'invalid_email', 'Adresse e-mail invalide.');
        }
        $this->assertUsername($username);
        self::assertPassword($password);

        $id = Ids::random();
        try {
            $this->db->run(
                'INSERT INTO users (id, email, username, username_key, password_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)',
                [$id, $email, $username, mb_strtolower($username), password_hash($password, PASSWORD_DEFAULT), $this->clock->nowMs()],
            );
        } catch (PDOException $error) {
            if (!Database::isUniqueViolation($error)) {
                throw $error;
            }
            if ($this->db->one('SELECT id FROM users WHERE email = ?', [$email]) !== null) {
                throw new ApiError(409, 'email_taken', 'Un compte existe déjà avec cette adresse e-mail.');
            }
            throw new ApiError(409, 'username_taken', 'Ce pseudo est déjà pris.');
        }
        $this->emailCodes->sendVerificationQuietly($id);

        return ['token' => $this->issueToken($id), 'user' => $this->privateProfile($id)];
    }

    /** @return array{token: string, user: array<string, mixed>} */
    public function login(string $email, string $password, string $ip): array
    {
        $this->limiter->hit('login:' . $ip, 20, 600_000);
        $user = $this->db->one('SELECT id, password_hash FROM users WHERE email = ? AND deleted_at IS NULL', [strtolower(trim($email))]);
        // Même message dans les deux cas : on ne révèle pas si l'adresse est connue.
        if ($user === null || !password_verify($password, (string) $user['password_hash'])) {
            throw new ApiError(401, 'invalid_credentials', 'Adresse e-mail ou mot de passe incorrect.');
        }

        return ['token' => $this->issueToken($user['id']), 'user' => $this->privateProfile($user['id'])];
    }

    public function googleAvailable(): bool
    {
        return $this->google->isAvailable();
    }

    public function appleAvailable(): bool
    {
        return $this->apple->isAvailable();
    }

    /** @return array{token: string, user: array<string, mixed>, created: bool} */
    public function signInWithGoogle(string $idToken, string $nonce, string $ip): array
    {
        $this->limiter->hit('google:' . $ip, 20, 600_000);

        return $this->signInWithIdentity('google', $this->google->verify($idToken, $nonce));
    }

    /**
     * « Se connecter avec Apple ». Le nom n'est pas dans le jeton : l'application le transmet à la
     * première connexion et il ne sert qu'à proposer un pseudo. Le code d'autorisation, s'il est fourni
     * et que la clé Apple est configurée, donne le jeton à révoquer le jour où le compte est supprimé.
     *
     * @return array{token: string, user: array<string, mixed>, created: bool}
     */
    public function signInWithApple(string $idToken, string $nonce, string $name, string $authorizationCode, string $ip): array
    {
        $this->limiter->hit('apple:' . $ip, 20, 600_000);
        $identity = $this->apple->verify($idToken, $nonce);
        $identity['name'] = mb_substr($name, 0, 60);
        $result = $this->signInWithIdentity('apple', $identity);

        $refreshToken = $this->appleTokens->exchange($authorizationCode);
        if ($refreshToken !== null) {
            $userId = $result['user']['id'];
            $this->db->run('DELETE FROM apple_tokens WHERE user_id = ?', [$userId]);
            $this->db->run('INSERT INTO apple_tokens (user_id, refresh_token, created_at) VALUES (?, ?, ?)', [$userId, $refreshToken, $this->clock->nowMs()]);
        }

        return $result;
    }

    /**
     * Connexion par un fournisseur externe : retrouve le compte lié à cette identité, sinon le compte
     * qui porte la même adresse (le fournisseur l'atteste), sinon en crée un. « created » dit si le compte est nouveau.
     *
     * @param array{subject: string, email: string, name: string} $identity
     * @return array{token: string, user: array<string, mixed>, created: bool}
     */
    private function signInWithIdentity(string $provider, array $identity): array
    {
        [$userId, $created] = $this->db->transaction(function () use ($provider, $identity): array {
            $linked = $this->db->one(
                "SELECT i.user_id FROM user_identities i JOIN users u ON u.id = i.user_id
                 WHERE i.provider = ? AND i.subject = ? AND u.deleted_at IS NULL",
                [$provider, $identity['subject']],
            );
            if ($linked !== null) {
                return [$linked['user_id'], false];
            }
            $now = $this->clock->nowMs();
            $existing = $this->db->one('SELECT id FROM users WHERE email = ? AND deleted_at IS NULL', [$identity['email']]);
            if ($existing !== null) {
                $userId = $existing['id'];
                if (!$this->emailCodes->isVerified($userId)) {
                    // Personne n'a prouvé posséder cette adresse ici : le mot de passe a pu être posé par un tiers.
                    // On le retire et on ferme les sessions ouvertes avant de rattacher le compte à son propriétaire.
                    $this->db->run('UPDATE users SET password_hash = NULL WHERE id = ?', [$userId]);
                    $this->db->run('DELETE FROM tokens WHERE user_id = ?', [$userId]);
                }
                $created = false;
            } else {
                $userId = Ids::random();
                $username = $this->freeUsername($identity['name']);
                $this->db->run(
                    'INSERT INTO users (id, email, username, username_key, password_hash, created_at) VALUES (?, ?, ?, ?, NULL, ?)',
                    [$userId, $identity['email'], $username, mb_strtolower($username), $now],
                );
                $created = true;
            }
            $this->db->run('DELETE FROM user_identities WHERE provider = ? AND subject = ?', [$provider, $identity['subject']]);
            $this->db->run(
                'INSERT INTO user_identities (provider, subject, user_id, created_at) VALUES (?, ?, ?, ?)',
                [$provider, $identity['subject'], $userId, $now],
            );
            $this->emailCodes->markVerified($userId);

            return [$userId, $created];
        });

        return ['token' => $this->issueToken($userId), 'user' => $this->privateProfile($userId), 'created' => $created];
    }

    /** Pseudo libre tiré du nom transmis par le fournisseur : lettres et chiffres seulement, suffixe numérique si déjà pris. */
    private function freeUsername(string $name): string
    {
        $base = mb_substr((string) preg_replace('/[^\p{L}\p{N}]+/u', '', $name), 0, 14);
        if (mb_strlen($base) < 3) {
            $base = 'Joueur';
        }
        for ($attempt = 0; $attempt < 30; $attempt++) {
            $candidate = $attempt === 0 ? $base : $base . random_int(10, 99_999);
            if ($this->db->one('SELECT id FROM users WHERE username_key = ?', [mb_strtolower($candidate)]) === null) {
                return $candidate;
            }
        }

        return 'Joueur' . random_int(100_000, 99_999_999);
    }

    /**
     * Remplace le mot de passe après un code de réinitialisation valide.
     * Toutes les sessions ouvertes sont fermées ; une nouvelle est rendue.
     *
     * @return array{token: string, user: array<string, mixed>}
     */
    public function resetPassword(string $email, string $code, string $password, string $ip): array
    {
        self::assertPassword($password);
        $userId = $this->emailCodes->confirmReset($email, $code, $ip);
        $this->db->run('UPDATE users SET password_hash = ? WHERE id = ?', [password_hash($password, PASSWORD_DEFAULT), $userId]);
        $this->db->run('DELETE FROM tokens WHERE user_id = ?', [$userId]);

        return ['token' => $this->issueToken($userId), 'user' => $this->privateProfile($userId)];
    }

    /** Retourne l'identifiant de l'utilisateur porteur du jeton. */
    public function authenticate(?string $token): string
    {
        if ($token === null || $token === '') {
            throw new ApiError(401, 'unauthenticated', 'Connexion requise.');
        }
        $hash = hash('sha256', $token);
        $row = $this->db->one(
            'SELECT t.user_id, t.last_used_at FROM tokens t JOIN users u ON u.id = t.user_id
             WHERE t.token_hash = ? AND u.deleted_at IS NULL',
            [$hash],
        );
        if ($row === null) {
            throw new ApiError(401, 'unauthenticated', 'Session expirée. Reconnecte-toi.');
        }
        $now = $this->clock->nowMs();
        if ($now - (int) $row['last_used_at'] > 3_600_000) {
            $this->db->run('UPDATE tokens SET last_used_at = ? WHERE token_hash = ?', [$now, $hash]);
        }

        return $row['user_id'];
    }

    public function logout(string $token): void
    {
        $this->db->run('DELETE FROM tokens WHERE token_hash = ?', [hash('sha256', $token)]);
    }

    /** @return array<string, mixed> */
    public function updateProfile(string $userId, ?string $username, ?string $avatar): array
    {
        if ($username !== null) {
            $username = trim($username);
            $this->assertUsername($username);
            try {
                $this->db->run('UPDATE users SET username = ?, username_key = ? WHERE id = ?', [$username, mb_strtolower($username), $userId]);
            } catch (PDOException $error) {
                if (Database::isUniqueViolation($error)) {
                    throw new ApiError(409, 'username_taken', 'Ce pseudo est déjà pris.');
                }
                throw $error;
            }
        }
        if ($avatar !== null) {
            if (!preg_match('/^[a-z0-9.]{1,32}$/', $avatar)) {
                throw new ApiError(422, 'invalid_avatar', 'Avatar invalide.');
            }
            $this->db->run('UPDATE users SET avatar = ? WHERE id = ?', [$avatar, $userId]);
        }

        return $this->privateProfile($userId);
    }

    /** Suppression du compte : données personnelles effacées, parties conservées sous un nom neutre. */
    public function deleteAccount(string $userId, string $password): void
    {
        $user = $this->db->one('SELECT password_hash FROM users WHERE id = ?', [$userId]);
        // Un compte ouvert avec Google ou Apple n'a pas de mot de passe : la session ouverte suffit alors.
        $passwordless = $user !== null && $user['password_hash'] === null;
        if ($user === null || (!$passwordless && !password_verify($password, (string) $user['password_hash']))) {
            throw new ApiError(403, 'invalid_credentials', 'Mot de passe incorrect.');
        }
        // Apple demande que ses jetons soient révoqués quand le compte disparaît ; un échec n'empêche pas la suppression.
        $appleToken = $this->db->one('SELECT refresh_token FROM apple_tokens WHERE user_id = ?', [$userId]);
        if ($appleToken !== null && !$this->appleTokens->revoke((string) $appleToken['refresh_token'])) {
            error_log('ChessArena : révocation du jeton Apple refusée ou impossible pour un compte supprimé.');
        }
        $this->db->transaction(function () use ($userId): void {
            $this->db->run('DELETE FROM apple_tokens WHERE user_id = ?', [$userId]);
            $this->db->run(
                "UPDATE users SET email = NULL, username = 'Compte supprimé', username_key = NULL, password_hash = NULL,
                 avatar = 'person.fill', deleted_at = ? WHERE id = ?",
                [$this->clock->nowMs(), $userId],
            );
            $this->db->run('DELETE FROM tokens WHERE user_id = ?', [$userId]);
            $this->db->run('DELETE FROM user_identities WHERE user_id = ?', [$userId]);
            $this->db->run('DELETE FROM ratings WHERE user_id = ?', [$userId]);
            $this->emailCodes->purgeUser($userId);
            $this->db->run('DELETE FROM seeks WHERE user_id = ?', [$userId]);
            $this->db->run('DELETE FROM invitations WHERE creator_id = ?', [$userId]);
        });
    }

    /** @return array<string, mixed> */
    public function privateProfile(string $userId): array
    {
        $user = $this->db->one('SELECT email, password_hash FROM users WHERE id = ?', [$userId]);

        return $this->publicProfile($userId) + [
            'email' => $user['email'] ?? null,
            'hasPassword' => ($user['password_hash'] ?? null) !== null,
            'emailVerified' => $this->emailCodes->isVerified($userId),
        ];
    }

    /** @return array<string, mixed> */
    public function publicProfile(string $userId): array
    {
        $user = $this->db->one('SELECT id, username, avatar, created_at FROM users WHERE id = ?', [$userId]);
        if ($user === null) {
            throw new ApiError(404, 'user_not_found', 'Joueur introuvable.');
        }

        return [
            'id' => $user['id'],
            'username' => $user['username'],
            'avatar' => $user['avatar'],
            'createdAt' => (int) $user['created_at'],
            'ratings' => $this->ratings->summary($userId),
        ];
    }

    private static function assertPassword(string $password): void
    {
        if (mb_strlen($password) < 8 || strlen($password) > 200) {
            throw new ApiError(422, 'weak_password', 'Le mot de passe doit contenir au moins 8 caractères.');
        }
    }

    private function assertUsername(string $username): void
    {
        if (!preg_match('/^[\p{L}\p{N}_-]{3,20}$/u', $username)) {
            throw new ApiError(422, 'invalid_username', 'Le pseudo doit contenir 3 à 20 lettres, chiffres, tirets ou tirets bas.');
        }
    }

    private function issueToken(string $userId): string
    {
        $token = bin2hex(random_bytes(32));
        $now = $this->clock->nowMs();
        $this->db->run('INSERT INTO tokens (token_hash, user_id, created_at, last_used_at) VALUES (?, ?, ?, ?)',
            [hash('sha256', $token), $userId, $now, $now]);

        return $token;
    }
}
