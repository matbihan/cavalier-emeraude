<?php

declare(strict_types=1);

namespace ChessArena\Mail;

use RuntimeException;

/**
 * Écrit chaque message dans un fichier au lieu de l'envoyer : réservé au développement local,
 * où aucun serveur de messagerie n'est disponible. Rien ne part sur Internet.
 */
final class FileMailer implements Mailer
{
    public function __construct(private string $directory)
    {
    }

    public function isAvailable(): bool
    {
        return true;
    }

    public function send(string $to, string $subject, string $body): void
    {
        if (!is_dir($this->directory) && !mkdir($this->directory, 0700, true) && !is_dir($this->directory)) {
            throw new RuntimeException('Dossier des messages inaccessible.');
        }
        $name = sprintf('%s/%s-%s.txt', $this->directory, date('Ymd-His'), bin2hex(random_bytes(3)));
        if (file_put_contents($name, "À : $to\nObjet : $subject\n\n$body\n") === false) {
            throw new RuntimeException('Écriture du message impossible.');
        }
    }
}
