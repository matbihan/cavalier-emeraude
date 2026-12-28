<?php

declare(strict_types=1);

namespace ChessArena\Support;

/** Configuration lue dans l'environnement, puis dans le fichier .env à la racine du serveur. */
final class Config
{
    /** @param array<string, string> $values */
    private function __construct(private array $values)
    {
    }

    public static function load(string $root): self
    {
        $values = [];
        $file = $root . '/.env';
        if (is_file($file)) {
            foreach (file($file, FILE_IGNORE_NEW_LINES | FILE_SKIP_EMPTY_LINES) ?: [] as $line) {
                $line = trim($line);
                if ($line === '' || $line[0] === '#' || !str_contains($line, '=')) {
                    continue;
                }
                [$key, $value] = explode('=', $line, 2);
                $values[trim($key)] = trim(trim($value), "\"'");
            }
        }
        foreach (['APP_ENV', 'DATABASE_DSN', 'DATABASE_USER', 'DATABASE_PASSWORD', 'LONG_POLL_SECONDS', 'MAIL_TRANSPORT', 'MAIL_FROM'] as $key) {
            $env = getenv($key);
            if ($env !== false && $env !== '') {
                $values[$key] = $env;
            }
        }
        $values['DATABASE_DSN'] ??= 'sqlite:' . $root . '/var/chessarena.sqlite';

        return new self($values);
    }

    public function get(string $key, string $default = ''): string
    {
        return $this->values[$key] ?? $default;
    }

    public function int(string $key, int $default): int
    {
        return isset($this->values[$key]) ? (int) $this->values[$key] : $default;
    }

    public function isDebug(): bool
    {
        return $this->get('APP_ENV', 'prod') === 'dev';
    }
}
