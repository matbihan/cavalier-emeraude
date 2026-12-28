<?php

declare(strict_types=1);

namespace ChessArena\Mail;

use RuntimeException;

/** Aucun envoi configuré. */
final class NullMailer implements Mailer
{
    public function isAvailable(): bool
    {
        return false;
    }

    public function send(string $to, string $subject, string $body): void
    {
        throw new RuntimeException("Envoi d'e-mails non configuré.");
    }
}
