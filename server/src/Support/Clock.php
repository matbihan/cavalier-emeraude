<?php

declare(strict_types=1);

namespace ChessArena\Support;

/** Source de l'heure en millisecondes, remplaçable dans les tests. */
interface Clock
{
    public function nowMs(): int;
}
