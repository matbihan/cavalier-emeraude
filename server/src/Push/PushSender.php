<?php

declare(strict_types=1);

namespace ChessArena\Push;

/** Remise d'une notification à un appareil par le service d'une plate-forme. */
interface PushSender
{
    public const SENT = 'sent';
    /** Jeton périmé ou inconnu de la plate-forme : l'appareil doit être oublié. */
    public const GONE = 'gone';
    public const FAILED = 'failed';

    public function isAvailable(): bool;

    /** Clé publique que l'application doit présenter pour s'abonner (Web Push) ; `null` si le service n'en demande pas. */
    public function applicationKey(): ?string;

    /** @return self::SENT|self::GONE|self::FAILED */
    public function send(PushDevice $device, PushNotification $notification): string;
}
