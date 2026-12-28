<?php

declare(strict_types=1);

// Modération manuelle : liste les signalements ouverts, ou en clôt un.
//   php bin/reports.php              signalements ouverts
//   php bin/reports.php close <id>   marque un signalement comme traité
require dirname(__DIR__) . '/src/autoload.php';

use ChessArena\Support\Config;
use ChessArena\Support\Database;

$root = dirname(__DIR__);
$config = Config::load($root);
$db = new Database($config->get('DATABASE_DSN'), $config->get('DATABASE_USER') ?: null, $config->get('DATABASE_PASSWORD') ?: null);

if (($argv[1] ?? '') === 'close' && isset($argv[2])) {
    $db->run("UPDATE reports SET status = 'closed' WHERE id = ?", [$argv[2]]);
    echo "Signalement {$argv[2]} clos.\n";
    exit(0);
}

$rows = $db->all(
    "SELECT r.*, a.username AS reporter, b.username AS reported FROM reports r
     LEFT JOIN users a ON a.id = r.reporter_id LEFT JOIN users b ON b.id = r.reported_id
     WHERE r.status = 'open' ORDER BY r.created_at"
);
if ($rows === []) {
    echo "Aucun signalement ouvert.\n";
    exit(0);
}
foreach ($rows as $row) {
    printf(
        "%s  %s  %s signale %s (%s)  motif : %s%s\n",
        $row['id'],
        date('Y-m-d H:i', intdiv((int) $row['created_at'], 1000)),
        $row['reporter'] ?? '?',
        $row['reported'] ?? '?',
        $row['reported_id'],
        $row['reason'],
        $row['game_id'] !== null ? "  partie : {$row['game_id']}" : '',
    );
    if ($row['details'] !== '') {
        echo "    précision : {$row['details']}\n";
    }
    foreach (json_decode((string) ($row['evidence'] ?? '[]'), true) ?: [] as $message) {
        echo '    message : ' . $message['body'] . "\n";
    }
}
