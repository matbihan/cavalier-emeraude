<?php

declare(strict_types=1);

namespace ChessArena\Mail;

/** Envoi d'un e-mail en texte brut. */
interface Mailer
{
    /** Faux si aucun envoi n'est configuré : les fonctions par e-mail sont alors fermées. */
    public function isAvailable(): bool;

    /** @throws \RuntimeException si l'envoi échoue */
    public function send(string $to, string $subject, string $body): void;
}
