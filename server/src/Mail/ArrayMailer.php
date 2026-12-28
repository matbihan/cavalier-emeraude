<?php

declare(strict_types=1);

namespace ChessArena\Mail;

/** Garde les messages en mémoire : réservé aux tests. */
final class ArrayMailer implements Mailer
{
    /** @var list<array{to: string, subject: string, body: string}> */
    public array $sent = [];

    public function isAvailable(): bool
    {
        return true;
    }

    public function send(string $to, string $subject, string $body): void
    {
        $this->sent[] = ['to' => $to, 'subject' => $subject, 'body' => $body];
    }
}
