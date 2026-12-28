<?php

declare(strict_types=1);

namespace ChessArena\Service;

use ChessArena\Mail\Mailer;
use ChessArena\Support\ApiError;
use ChessArena\Support\Clock;
use ChessArena\Support\Database;
use Throwable;

/**
 * Codes à six chiffres envoyés par e-mail : vérification de l'adresse et mot de passe oublié.
 * Un code vaut quinze minutes et cinq essais ; seule son empreinte est conservée.
 */
final class EmailCodeService
{
    public const VERIFY = 'verify';
    public const RESET = 'reset';

    private const LIFETIME_MS = 900_000;
    private const MAX_ATTEMPTS = 5;

    public function __construct(private Database $db, private Clock $clock, private Mailer $mailer, private RateLimiter $limiter)
    {
    }

    public function isAvailable(): bool
    {
        return $this->mailer->isAvailable();
    }

    public function isVerified(string $userId): bool
    {
        return $this->db->one('SELECT user_id FROM email_verified WHERE user_id = ?', [$userId]) !== null;
    }

    /** Envoie un code de vérification à l'adresse du compte. */
    public function sendVerification(string $userId): void
    {
        $this->assertAvailable();
        if ($this->isVerified($userId)) {
            throw new ApiError(409, 'already_verified', 'Ton adresse est déjà vérifiée.');
        }
        $this->limiter->hit('verify-send:' . $userId, 3, 900_000);
        $email = $this->emailOf($userId);
        $code = $this->issue($userId, self::VERIFY);
        $this->deliver(
            $email,
            'Cavalier Émeraude : vérifie ton adresse',
            "Bonjour,\n\nTon code de vérification Cavalier Émeraude est : $code\n\n"
            . "Saisis-le dans l'application, onglet Profil. Il est valable 15 minutes.\n\n"
            . "Si tu n'as pas créé de compte Cavalier Émeraude, ignore ce message.",
        );
    }

    /** Envoi à l'inscription : un échec ne doit pas empêcher la création du compte. */
    public function sendVerificationQuietly(string $userId): void
    {
        if (!$this->isAvailable()) {
            return;
        }
        try {
            $this->sendVerification($userId);
        } catch (Throwable $error) {
            error_log('[ChessArena] Code de vérification non envoyé : ' . $error->getMessage());
        }
    }

    public function confirmVerification(string $userId, string $code): void
    {
        $this->limiter->hit('verify-try:' . $userId, 10, 900_000);
        $this->consume($userId, self::VERIFY, $code);
        $this->markVerified($userId);
    }

    /**
     * Mot de passe oublié. Ne dit jamais si l'adresse correspond à un compte :
     * la réponse et les limites sont les mêmes dans les deux cas.
     */
    public function sendReset(string $email, string $ip): void
    {
        $this->assertAvailable();
        $email = strtolower(trim($email));
        if (filter_var($email, FILTER_VALIDATE_EMAIL) === false) {
            throw new ApiError(422, 'invalid_email', 'Adresse e-mail invalide.');
        }
        $this->limiter->hit('reset-send-ip:' . $ip, 5, 3_600_000);
        $this->limiter->hit('reset-send:' . hash('sha256', $email), 3, 3_600_000);
        $user = $this->db->one('SELECT id FROM users WHERE email = ? AND deleted_at IS NULL', [$email]);
        if ($user === null) {
            return;
        }
        $code = $this->issue($user['id'], self::RESET);
        try {
            $this->mailer->send(
                $email,
                'Cavalier Émeraude : réinitialise ton mot de passe',
                "Bonjour,\n\nTon code pour choisir un nouveau mot de passe Cavalier Émeraude est : $code\n\n"
                . "Saisis-le dans l'application. Il est valable 15 minutes.\n\n"
                . "Si tu n'es pas à l'origine de cette demande, ignore ce message : ton mot de passe ne change pas.",
            );
        } catch (Throwable $error) {
            // Même réponse qu'en cas de succès, pour ne rien révéler ; l'échec est journalisé.
            error_log('[ChessArena] Code de réinitialisation non envoyé : ' . $error->getMessage());
        }
    }

    /** Vérifie le code de réinitialisation et retourne l'identifiant du compte. */
    public function confirmReset(string $email, string $code, string $ip): string
    {
        $this->limiter->hit('reset-try-ip:' . $ip, 20, 600_000);
        $user = $this->db->one('SELECT id FROM users WHERE email = ? AND deleted_at IS NULL', [strtolower(trim($email))]);
        if ($user === null) {
            throw self::invalidCode();
        }
        $this->consume($user['id'], self::RESET, $code);
        // Avoir reçu le code prouve que l'adresse appartient bien au joueur.
        $this->markVerified($user['id']);

        return $user['id'];
    }

    public function purgeUser(string $userId): void
    {
        $this->db->run('DELETE FROM email_codes WHERE user_id = ?', [$userId]);
        $this->db->run('DELETE FROM email_verified WHERE user_id = ?', [$userId]);
    }

    private function issue(string $userId, string $purpose): string
    {
        $code = str_pad((string) random_int(0, 999_999), 6, '0', STR_PAD_LEFT);
        $now = $this->clock->nowMs();
        $this->db->run('DELETE FROM email_codes WHERE expires_at < ?', [$now]);
        $this->db->run('DELETE FROM email_codes WHERE user_id = ? AND purpose = ?', [$userId, $purpose]);
        $this->db->run(
            'INSERT INTO email_codes (user_id, purpose, code_hash, expires_at, attempts) VALUES (?, ?, ?, ?, 0)',
            [$userId, $purpose, self::hash($userId, $purpose, $code), $now + self::LIFETIME_MS],
        );

        return $code;
    }

    private function consume(string $userId, string $purpose, string $code): void
    {
        $row = $this->db->one('SELECT code_hash, expires_at, attempts FROM email_codes WHERE user_id = ? AND purpose = ?', [$userId, $purpose]);
        if ($row === null || (int) $row['expires_at'] < $this->clock->nowMs()) {
            throw self::invalidCode();
        }
        $code = preg_replace('/\s+/', '', $code) ?? '';
        if (!hash_equals((string) $row['code_hash'], self::hash($userId, $purpose, $code))) {
            if ((int) $row['attempts'] + 1 >= self::MAX_ATTEMPTS) {
                $this->db->run('DELETE FROM email_codes WHERE user_id = ? AND purpose = ?', [$userId, $purpose]);
            } else {
                $this->db->run('UPDATE email_codes SET attempts = attempts + 1 WHERE user_id = ? AND purpose = ?', [$userId, $purpose]);
            }
            throw self::invalidCode();
        }
        $this->db->run('DELETE FROM email_codes WHERE user_id = ? AND purpose = ?', [$userId, $purpose]);
    }

    /** Marque l'adresse comme vérifiée (code confirmé, ou adresse attestée par Google). */
    public function markVerified(string $userId): void
    {
        if (!$this->isVerified($userId)) {
            $this->db->run('INSERT INTO email_verified (user_id, verified_at) VALUES (?, ?)', [$userId, $this->clock->nowMs()]);
        }
    }

    private function emailOf(string $userId): string
    {
        $user = $this->db->one('SELECT email FROM users WHERE id = ? AND deleted_at IS NULL', [$userId]);
        if ($user === null || $user['email'] === null) {
            throw new ApiError(404, 'user_not_found', 'Joueur introuvable.');
        }

        return (string) $user['email'];
    }

    private function deliver(string $to, string $subject, string $body): void
    {
        try {
            $this->mailer->send($to, $subject, $body);
        } catch (Throwable $error) {
            error_log('[ChessArena] E-mail non envoyé : ' . $error->getMessage());
            throw new ApiError(503, 'mail_failed', "L'e-mail n'a pas pu être envoyé. Réessaie plus tard.");
        }
    }

    private function assertAvailable(): void
    {
        if (!$this->isAvailable()) {
            throw new ApiError(503, 'mail_unavailable', "L'envoi d'e-mails n'est pas configuré sur ce serveur.");
        }
    }

    private static function invalidCode(): ApiError
    {
        return new ApiError(422, 'invalid_code', 'Code incorrect ou expiré. Vérifie-le ou demande un nouveau code.');
    }

    private static function hash(string $userId, string $purpose, string $code): string
    {
        return hash('sha256', $userId . ':' . $purpose . ':' . $code);
    }
}
