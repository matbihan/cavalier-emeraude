<?php

declare(strict_types=1);

// Crée ou met à jour les tables : php bin/migrate.php
require dirname(__DIR__) . '/src/autoload.php';

use ChessArena\Support\Config;
use ChessArena\Support\Database;

$root = dirname(__DIR__);
$config = Config::load($root);
$db = new Database($config->get('DATABASE_DSN'), $config->get('DATABASE_USER') ?: null, $config->get('DATABASE_PASSWORD') ?: null);
$db->migrate($root . '/schema.sql');
echo "Schéma à jour.\n";
