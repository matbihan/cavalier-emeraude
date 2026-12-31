<?php

declare(strict_types=1);

namespace ChessArena\Push;

/** Appareil à prévenir, tel que l'application l'a enregistré. */
final class PushDevice
{
    /**
     * @param string $token jeton APNs en hexadécimal (iOS) ou adresse d'abonnement Web Push (Android)
     * @param string $environment « production » ou « sandbox », pour iOS seulement
     * @param string $publicKey clé publique de l'appareil en base64url, pour Web Push seulement
     * @param string $authSecret secret de l'appareil en base64url, pour Web Push seulement
     */
    public function __construct(
        public readonly string $token,
        public readonly string $environment = 'production',
        public readonly string $publicKey = '',
        public readonly string $authSecret = '',
    ) {
    }
}
