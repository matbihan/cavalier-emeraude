<?php

declare(strict_types=1);

namespace ChessArena\Auth;

/** Vérifie un jeton d'identité émis par un fournisseur externe (Google). */
interface IdTokenVerifier
{
    /** Faux quand le fournisseur n'est pas configuré sur ce serveur. */
    public function isAvailable(): bool;

    /**
     * Rend l'identité prouvée par le jeton, ou lève une ApiError 401.
     *
     * @return array{subject: string, email: string, name: string}
     */
    public function verify(string $idToken, string $nonce): array;
}
