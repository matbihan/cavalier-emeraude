<?php

declare(strict_types=1);

namespace ChessArena\Push;

/**
 * Une notification à remettre. Le texte est soit littéral (message d'un ami), soit désigné par des clés
 * que l'application résout dans sa langue.
 */
final class PushNotification
{
    /**
     * @param list<string> $bodyArgs
     * @param array<string, string> $data données jointes, pour ouvrir le bon écran
     */
    public function __construct(
        public readonly string $kind,
        public readonly array $data,
        public readonly ?string $title = null,
        public readonly ?string $body = null,
        public readonly ?string $titleKey = null,
        public readonly ?string $bodyKey = null,
        public readonly array $bodyArgs = [],
    ) {
    }
}
