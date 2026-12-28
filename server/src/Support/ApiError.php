<?php

declare(strict_types=1);

namespace ChessArena\Support;

use RuntimeException;

/** Erreur métier renvoyée telle quelle au client : statut HTTP, code stable, message en français. */
final class ApiError extends RuntimeException
{
    /** @param array<string, mixed> $details */
    public function __construct(
        public readonly int $status,
        public readonly string $errorCode,
        string $message,
        public readonly array $details = [],
    ) {
        parent::__construct($message);
    }
}
