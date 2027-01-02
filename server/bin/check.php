<?php

declare(strict_types=1);

// Contrôle de l'installation, à lancer sur l'hébergement avant la mise en service :
//   php bin/check.php
// Ne modifie rien. Code de sortie 0 si tout est bon, 1 sinon.
require dirname(__DIR__) . '/src/autoload.php';

use ChessArena\Push\HttpClient;
use ChessArena\Push\WebPushSender;
use ChessArena\Support\Config;
use ChessArena\Support\Database;
use ChessArena\Support\SystemClock;

$root = dirname(__DIR__);
$failures = 0;
$warnings = 0;

$report = static function (string $level, string $label, string $detail = '') use (&$failures, &$warnings): void {
    $marks = ['ok' => '[ OK ]', 'warn' => '[ATTENTION]', 'fail' => '[ÉCHEC]'];
    if ($level === 'fail') {
        $failures++;
    } elseif ($level === 'warn') {
        $warnings++;
    }
    echo $marks[$level] . ' ' . $label . ($detail !== '' ? ' — ' . $detail : '') . "\n";
};

// PHP et extensions.
$report(PHP_VERSION_ID >= 80200 ? 'ok' : 'fail', 'PHP ' . PHP_VERSION, PHP_VERSION_ID >= 80200 ? '' : 'PHP 8.2 ou plus récent est requis');
foreach (['pdo', 'json', 'mbstring'] as $extension) {
    $report(extension_loaded($extension) ? 'ok' : 'fail', "Extension $extension");
}

// Fichier de configuration.
$envFile = $root . '/.env';
if (!is_file($envFile)) {
    $report('fail', 'Fichier .env', "absent : copier .env.example en .env et le remplir");
} else {
    $report('ok', 'Fichier .env présent');
    $mode = fileperms($envFile) & 0777;
    $report(($mode & 0077) === 0 ? 'ok' : 'warn', 'Droits du fichier .env', sprintf('%o', $mode) . (($mode & 0077) === 0 ? '' : ' : restreindre avec « chmod 600 .env »'));
}

$config = Config::load($root);
$report($config->isDebug() ? 'warn' : 'ok', 'APP_ENV', $config->isDebug() ? 'dev : les erreurs détaillées seraient visibles, mettre prod' : 'prod');

$dsn = $config->get('DATABASE_DSN');
$isMysql = str_starts_with($dsn, 'mysql:');
$report($isMysql ? 'ok' : 'fail', 'Base de données', $isMysql ? 'MySQL/MariaDB' : 'DATABASE_DSN ne désigne pas une base MySQL/MariaDB (SQLite est réservé au développement)');
if ($isMysql) {
    $report(extension_loaded('pdo_mysql') ? 'ok' : 'fail', 'Extension pdo_mysql');
    $report(str_contains($dsn, 'charset=utf8mb4') ? 'ok' : 'warn', 'Jeu de caractères', str_contains($dsn, 'charset=utf8mb4') ? 'utf8mb4' : 'ajouter « ;charset=utf8mb4 » au DSN');
}

$longPoll = $config->int('LONG_POLL_SECONDS', 20);
$report($longPoll >= 0 && $longPoll <= 25 ? 'ok' : 'warn', 'LONG_POLL_SECONDS', (string) $longPoll . ($longPoll > 25 ? ' : au-delà de 25 s, des serveurs web coupent la requête' : ''));

// Envoi des e-mails (mot de passe oublié, vérification de l'adresse).
$transport = strtolower($config->get('MAIL_TRANSPORT') ?: 'none');
$from = $config->get('MAIL_FROM');
if ($transport === 'mail') {
    $validFrom = filter_var($from, FILTER_VALIDATE_EMAIL) !== false;
    $placeholder = $validFrom && str_ends_with(strtolower($from), '@mondomaine.fr');
    if (!$validFrom) {
        $report('warn', 'MAIL_FROM', "adresse absente ou invalide : aucun e-mail ne partira, « mot de passe oublié » restera fermé");
    } elseif ($placeholder) {
        $report('warn', 'MAIL_FROM', "$from est l'exemple fourni : mettre une adresse créée sur ton domaine");
    } else {
        $report('ok', 'MAIL_FROM', $from);
    }
    $report(function_exists('mail') ? 'ok' : 'warn', 'Fonction mail() de PHP', function_exists('mail') ? "disponible (la remise réelle n'est pas contrôlée ici : essayer « mot de passe oublié » depuis l'application)" : "désactivée sur cet hébergement : aucun e-mail ne partira");
} elseif ($transport === 'file') {
    $report('warn', 'MAIL_TRANSPORT', "file : les e-mails sont écrits dans var/mail au lieu d'être envoyés (réservé au développement), mettre mail");
} else {
    $report('warn', 'MAIL_TRANSPORT', "aucun envoi : « mot de passe oublié » et la vérification d'adresse sont fermés ; mettre MAIL_TRANSPORT=mail et MAIL_FROM pour les ouvrir");
}

// Connexion avec Google.
$googleIds = array_values(array_filter(array_map('trim', explode(',', $config->get('GOOGLE_CLIENT_IDS')))));
if ($googleIds === []) {
    $report('warn', 'GOOGLE_CLIENT_IDS', "vide : la connexion avec Google est fermée, l'application masque le bouton");
} elseif (array_filter($googleIds, static fn (string $id): bool => !str_ends_with($id, '.apps.googleusercontent.com')) !== []) {
    $report('warn', 'GOOGLE_CLIENT_IDS', 'un identifiant ne se termine pas par .apps.googleusercontent.com');
} else {
    $report('ok', 'GOOGLE_CLIENT_IDS', count($googleIds) . ' identifiant(s) client');
    $report(extension_loaded('openssl') ? 'ok' : 'fail', 'Extension openssl (signature des jetons Google)');
}

// « Se connecter avec Apple ».
$appleIds = array_values(array_filter(array_map('trim', explode(',', $config->get('APPLE_CLIENT_IDS')))));
if ($appleIds === []) {
    $report('warn', 'APPLE_CLIENT_IDS', "vide : la connexion avec Apple est fermée, l'application masque le bouton");
} else {
    $report('ok', 'APPLE_CLIENT_IDS', count($appleIds) . ' identifiant(s) de bundle');
    $appleKeyFile = $config->get('APPLE_PRIVATE_KEY_FILE');
    if ($config->get('APPLE_TEAM_ID') === '' || $config->get('APPLE_KEY_ID') === '' || $appleKeyFile === '') {
        $report('warn', 'Révocation Apple', "APPLE_TEAM_ID, APPLE_KEY_ID ou APPLE_PRIVATE_KEY_FILE vide : les jetons Apple ne seront pas révoqués à la suppression d'un compte (exigé pour l'App Store)");
    } elseif (!is_readable($appleKeyFile) || @openssl_pkey_get_private((string) file_get_contents($appleKeyFile)) === false) {
        $report('fail', 'Révocation Apple', 'APPLE_PRIVATE_KEY_FILE : fichier illisible ou clé privée invalide');
    } else {
        $report((fileperms($appleKeyFile) & 0o077) === 0 ? 'ok' : 'warn', 'Révocation Apple', (fileperms($appleKeyFile) & 0o077) === 0 ? 'clé privée lisible' : 'clé privée lisible par d\'autres comptes : chmod 600');
    }
}

// Notifications distantes.
$apnsFile = $config->get('APNS_PRIVATE_KEY_FILE');
if ($config->get('APNS_TEAM_ID') === '' && $config->get('APNS_KEY_ID') === '' && $apnsFile === '') {
    $report('warn', 'Notifications iOS', "APNS_TEAM_ID, APNS_KEY_ID et APNS_PRIVATE_KEY_FILE vides : aucune notification distante sur iPhone, l'application ne les propose pas");
} elseif ($config->get('APNS_TEAM_ID') === '' || $config->get('APNS_KEY_ID') === '' || $apnsFile === '') {
    $report('fail', 'Notifications iOS', 'APNS_TEAM_ID, APNS_KEY_ID et APNS_PRIVATE_KEY_FILE doivent être renseignés ensemble');
} elseif (!is_readable($apnsFile) || @openssl_pkey_get_private((string) file_get_contents($apnsFile)) === false) {
    $report('fail', 'Notifications iOS', 'APNS_PRIVATE_KEY_FILE : fichier illisible ou clé privée invalide');
} elseif (($config->get('APNS_BUNDLE_ID') ?: ($appleIds[0] ?? '')) === '') {
    $report('fail', 'Notifications iOS', 'identifiant de bundle inconnu : renseigner APNS_BUNDLE_ID ou APPLE_CLIENT_IDS');
} elseif (!HttpClient::supportsHttp2()) {
    $report('fail', 'Notifications iOS', "curl sans HTTP/2 sur cet hébergement : le service d'Apple est injoignable");
} else {
    $report((fileperms($apnsFile) & 0o077) === 0 ? 'ok' : 'warn', 'Notifications iOS', (fileperms($apnsFile) & 0o077) === 0 ? 'clé APNs lisible, curl avec HTTP/2' : 'clé APNs lisible par d\'autres comptes : chmod 600');
}
$webPushFile = $config->get('WEB_PUSH_PRIVATE_KEY_FILE');
if ($webPushFile === '') {
    $report('warn', 'Notifications Android', "WEB_PUSH_PRIVATE_KEY_FILE vide : aucune notification distante sur Android, l'application ne les propose pas");
} elseif (!function_exists('curl_init')) {
    $report('fail', 'Notifications Android', 'extension curl absente');
} elseif (!WebPushSender::fromFile($webPushFile, '', new SystemClock())->isAvailable()) {
    $report('fail', 'Notifications Android', 'WEB_PUSH_PRIVATE_KEY_FILE : fichier illisible ou clé P-256 invalide (la créer avec « php bin/web-push-key.php »)');
} else {
    $report((fileperms($webPushFile) & 0o077) === 0 ? 'ok' : 'warn', 'Notifications Android', (fileperms($webPushFile) & 0o077) === 0 ? 'clé Web Push lisible' : 'clé Web Push lisible par d\'autres comptes : chmod 600');
}
if (($apnsFile !== '' || $googleIds !== [] || $appleIds !== []) && !is_writable(is_dir($root . '/var') ? $root . '/var' : $root)) {
    $report('warn', 'Dossier var/', "non inscriptible : le jeton d'accès et les clés publiques d'Apple et de Google ne seront pas gardés d'une requête à l'autre (connexions et envois plus lents, refus possibles d'Apple)");
}

// Pages publiques (politique de confidentialité, assistance).
if (trim($config->get('LEGAL_PUBLISHER')) === '' || filter_var($config->get('LEGAL_CONTACT_EMAIL'), FILTER_VALIDATE_EMAIL) === false) {
    $report('warn', 'Pages publiques', "LEGAL_PUBLISHER ou LEGAL_CONTACT_EMAIL vide : /confidentialite.html et /assistance.html répondent 503 (obligatoires pour l'App Store)");
} else {
    $report('ok', 'Pages publiques', '/confidentialite.html et /assistance.html servies');
}

// Connexion et tables.
if ($isMysql && extension_loaded('pdo_mysql')) {
    try {
        $db = new Database($dsn, $config->get('DATABASE_USER') ?: null, $config->get('DATABASE_PASSWORD') ?: null);
        $version = (string) $db->pdo->query('SELECT VERSION()')->fetchColumn();
        $report('ok', 'Connexion à la base', $version);

        preg_match_all('/CREATE TABLE IF NOT EXISTS (\w+)/', (string) file_get_contents($root . '/schema.sql'), $matches);
        $present = array_map('strval', $db->pdo->query('SHOW TABLES')->fetchAll(PDO::FETCH_COLUMN));
        $missing = array_values(array_diff($matches[1], $present));
        $report(
            $missing === [] ? 'ok' : 'fail',
            'Tables (' . count($matches[1]) . ' attendues)',
            $missing === [] ? 'toutes présentes' : 'manquantes : ' . implode(', ', $missing) . ' — lancer « php bin/migrate.php »',
        );
    } catch (Throwable $error) {
        $report('fail', 'Connexion à la base', $error->getMessage());
    }
}

// La racine web ne doit exposer que public/.
$report(is_file($root . '/public/index.php') && is_file($root . '/public/.htaccess') ? 'ok' : 'fail', 'public/index.php et public/.htaccess');
$report(is_file($root . '/.htaccess') ? 'ok' : 'warn', 'Fichier .htaccess de protection à la racine du serveur', is_file($root . '/.htaccess') ? '' : 'absent : vérifier que seule public/ est servie');

echo "\n" . ($failures === 0
    ? "Installation prête" . ($warnings > 0 ? " ($warnings point(s) d'attention)." : '.')
    : "$failures contrôle(s) en échec : corriger avant la mise en service.") . "\n";
exit($failures === 0 ? 0 : 1);
