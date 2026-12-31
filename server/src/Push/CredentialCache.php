<?php

declare(strict_types=1);

namespace ChessArena\Push;

use ChessArena\Support\Clock;

/**
 * Garde les jetons d'accès de courte durée (Apple, Google) d'une requête à l'autre : les redemander à
 * chaque envoi coûterait un aller-retour et Apple refuse les jetons renouvelés trop souvent.
 * Fichiers en lecture réservée, hors du dossier public ; sans dossier, rien n'est gardé.
 */
final class CredentialCache
{
    public function __construct(private ?string $directory, private Clock $clock)
    {
    }

    /** @param callable(): string $produce renvoie une chaîne vide en cas d'échec (jamais gardée) */
    public function remember(string $name, int $lifetimeSeconds, callable $produce): string
    {
        $file = $this->directory === null ? null : $this->directory . '/' . $name . '.json';
        $now = intdiv($this->clock->nowMs(), 1000);
        if ($file !== null && is_file($file)) {
            $stored = json_decode((string) @file_get_contents($file), true);
            if (is_array($stored) && is_string($stored['value'] ?? null) && (int) ($stored['expires'] ?? 0) > $now) {
                return $stored['value'];
            }
        }
        $value = $produce();
        if ($value !== '' && $file !== null && (is_dir($this->directory) || @mkdir($this->directory, 0o700, true))) {
            $temporary = $file . '.' . bin2hex(random_bytes(4));
            if (@file_put_contents($temporary, (string) json_encode(['value' => $value, 'expires' => $now + $lifetimeSeconds])) !== false) {
                @chmod($temporary, 0o600);
                @rename($temporary, $file);
            }
        }

        return $value;
    }
}
