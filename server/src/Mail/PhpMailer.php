<?php

declare(strict_types=1);

namespace ChessArena\Mail;

use RuntimeException;

/** Envoi par la fonction mail() de PHP, disponible sur les hébergements mutualisés. */
final class PhpMailer implements Mailer
{
    public function __construct(private string $from, private string $fromName = 'Cavalier Émeraude')
    {
        if (filter_var($from, FILTER_VALIDATE_EMAIL) === false) {
            throw new RuntimeException('MAIL_FROM doit être une adresse e-mail valide.');
        }
    }

    public function isAvailable(): bool
    {
        return true;
    }

    public function send(string $to, string $subject, string $body): void
    {
        // Les adresses ont été validées en amont ; on refuse tout de même un saut de ligne (injection d'en-têtes).
        if (preg_match('/[\r\n]/', $to . $subject) === 1) {
            throw new RuntimeException('Destinataire ou objet invalide.');
        }
        // Domaines réservés (RFC 2606) : jamais remis. Les comptes d'essai de smoke.php en utilisent un.
        if (preg_match('/\.(invalid|test|example|localhost)$/i', $to) === 1) {
            throw new RuntimeException('Adresse sur un domaine réservé : rien à envoyer.');
        }
        $headers = [
            'From' => sprintf('%s <%s>', mb_encode_mimeheader($this->fromName, 'UTF-8'), $this->from),
            'MIME-Version' => '1.0',
            'Content-Type' => 'text/plain; charset=UTF-8',
            'Content-Transfer-Encoding' => '8bit',
        ];
        $sent = mail($to, mb_encode_mimeheader($subject, 'UTF-8'), str_replace("\n", "\r\n", $body), $headers, '-f' . $this->from);
        if (!$sent) {
            throw new RuntimeException("La fonction mail() a refusé l'envoi.");
        }
    }
}
