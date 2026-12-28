<?php

declare(strict_types=1);

// Chargeur de classes minimal : le serveur fonctionne sans Composer en production.
spl_autoload_register(static function (string $class): void {
    if (str_starts_with($class, 'ChessArena\\')) {
        $file = __DIR__ . '/' . str_replace('\\', '/', substr($class, 11)) . '.php';
        if (is_file($file)) {
            require $file;
        }
    }
});
