<?php

declare(strict_types=1);

// Point d'entrée unique de l'API. Aucun paquet Composer n'est requis en production.
$root = dirname(__DIR__);
require $root . '/src/autoload.php';

use ChessArena\Auth\AppleTokenClient;
use ChessArena\Auth\OidcIdTokenVerifier;
use ChessArena\Kernel;
use ChessArena\Mail\FileMailer;
use ChessArena\Mail\NullMailer;
use ChessArena\Mail\PhpMailer;
use ChessArena\Push\ApnsSender;
use ChessArena\Push\CredentialCache;
use ChessArena\Push\WebPushSender;
use ChessArena\Support\Config;
use ChessArena\Support\Database;
use ChessArena\Support\SystemClock;
use ChessArena\Web\LegalPages;

header('X-Content-Type-Options: nosniff');
// Ignoré par les navigateurs en HTTP : sans effet sur le serveur de développement.
header('Strict-Transport-Security: max-age=31536000');

// Pages publiques (confidentialité, assistance) : servies en HTML, sans base de données.
$page = LegalPages::PATHS[(string) parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH)] ?? null;
if ($page !== null) {
    try {
        $legalConfig = Config::load($root);
        $html = (new LegalPages($legalConfig->get('LEGAL_PUBLISHER'), $legalConfig->get('LEGAL_CONTACT_EMAIL'), $legalConfig->get('LEGAL_SOURCE_URL')))->render($page);
    } catch (Throwable) {
        $html = null;
    }
    header('Content-Type: text/html; charset=utf-8');
    if ($html === null) {
        http_response_code(503);
        $html = '<!DOCTYPE html><html lang="fr"><meta charset="utf-8"><title>Cavalier Émeraude</title><p>Page en préparation.</p></html>';
    } else {
        header('Cache-Control: public, max-age=3600');
        header("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'");
    }
    echo $html;
    exit;
}

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');

try {
    $config = Config::load($root);
    $db = new Database($config->get('DATABASE_DSN'), $config->get('DATABASE_USER') ?: null, $config->get('DATABASE_PASSWORD') ?: null);
    // E-mails : « mail » (fonction mail() de PHP, production), « file » (fichiers dans var/mail, développement), « none ».
    $mailer = match ($config->get('MAIL_TRANSPORT', $config->isDebug() ? 'file' : 'none')) {
        'mail' => filter_var($config->get('MAIL_FROM'), FILTER_VALIDATE_EMAIL) !== false
            ? new PhpMailer($config->get('MAIL_FROM'))
            : new NullMailer(), // adresse d'expédition absente : fonctions par e-mail fermées, le reste du service tourne
        'file' => new FileMailer($root . '/var/mail'),
        default => new NullMailer(),
    };
    $clock = new SystemClock();
    // Connexion avec Google : ouverte seulement si au moins un identifiant client OAuth est renseigné.
    $googleClientIds = array_values(array_filter(array_map('trim', explode(',', $config->get('GOOGLE_CLIENT_IDS')))));
    $keyCache = static fn (string $provider): string => "$root/var/keys/$provider.json";
    $google = OidcIdTokenVerifier::google($googleClientIds, OidcIdTokenVerifier::remoteKeys(OidcIdTokenVerifier::GOOGLE_KEYS_URL, $keyCache('google'), $clock), $clock);
    // « Se connecter avec Apple » : ouverte si l'identifiant de bundle de l'application est renseigné.
    $appleClientIds = array_values(array_filter(array_map('trim', explode(',', $config->get('APPLE_CLIENT_IDS')))));
    $apple = OidcIdTokenVerifier::apple($appleClientIds, OidcIdTokenVerifier::remoteKeys(OidcIdTokenVerifier::APPLE_KEYS_URL, $keyCache('apple'), $clock), $clock);
    // Révocation des jetons Apple à la suppression d'un compte : demande la clé privée de l'équipe (fichier .p8 hors du dossier public).
    $appleKeyFile = $config->get('APPLE_PRIVATE_KEY_FILE');
    $appleTokens = new AppleTokenClient(
        $appleClientIds[0] ?? '',
        $config->get('APPLE_TEAM_ID'),
        $config->get('APPLE_KEY_ID'),
        $appleKeyFile !== '' && is_readable($appleKeyFile) ? (string) file_get_contents($appleKeyFile) : '',
        $clock,
    );
    // Notifications distantes : chaque plate-forme reste fermée tant que ses réglages manquent (voir docs/NOTIFICATIONS.md).
    $pushCache = new CredentialCache($root . '/var/push', $clock);
    $apnsKeyFile = $config->get('APNS_PRIVATE_KEY_FILE');
    $pushSenders = [
        'ios' => new ApnsSender(
            $config->get('APNS_BUNDLE_ID') ?: ($appleClientIds[0] ?? ''),
            $config->get('APNS_TEAM_ID'),
            $config->get('APNS_KEY_ID'),
            $apnsKeyFile !== '' && is_readable($apnsKeyFile) ? (string) file_get_contents($apnsKeyFile) : '',
            $clock,
            $pushCache,
        ),
        'android' => WebPushSender::fromFile($config->get('WEB_PUSH_PRIVATE_KEY_FILE'), $config->get('LEGAL_SOURCE_URL'), $clock),
    ];
    $kernel = new Kernel($db, $clock, $config->int('LONG_POLL_SECONDS', 20), $config->isDebug(), $mailer, $google, $apple, $appleTokens, $pushSenders);
} catch (Throwable $error) {
    error_log('[ChessArena] ' . $error);
    http_response_code(503);
    echo json_encode(['error' => ['code' => 'unavailable', 'message' => 'Service momentanément indisponible.']]);
    exit;
}

$body = [];
$raw = file_get_contents('php://input');
if ($raw !== false && $raw !== '') {
    $decoded = json_decode($raw, true);
    if (is_array($decoded)) {
        $body = $decoded;
    }
}

$authorization = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
$token = preg_match('/^Bearer\s+(\S+)$/i', $authorization, $match) === 1 ? $match[1] : null;

// Une interrogation longue ne doit pas survivre au client qui l'a abandonnée.
ignore_user_abort(false);
set_time_limit(60);

[$status, $payload] = $kernel->handle(
    $_SERVER['REQUEST_METHOD'] ?? 'GET',
    (string) parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH),
    $_GET,
    $body,
    $token,
    $_SERVER['REMOTE_ADDR'] ?? '',
);

http_response_code($status);
echo json_encode($payload, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);

// Les notifications partent une fois la réponse rendue : Apple ou Google lents ne font pas attendre le joueur.
if ($kernel->hasPendingNotifications()) {
    ignore_user_abort(true);
    if (function_exists('fastcgi_finish_request')) {
        fastcgi_finish_request();
    } elseif (function_exists('litespeed_finish_request')) {
        litespeed_finish_request();
    } else {
        flush();
    }
    $kernel->deliverNotifications();
}
