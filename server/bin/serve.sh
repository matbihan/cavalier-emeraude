#!/bin/sh
# Serveur de développement : http://127.0.0.1:8080
# Plusieurs processus sont nécessaires, car une interrogation longue occupe un processus.
cd "$(dirname "$0")/.." || exit 1
php bin/migrate.php || exit 1
APP_ENV=dev PHP_CLI_SERVER_WORKERS=${WORKERS:-12} exec php -S "${HOST:-127.0.0.1}:${PORT:-8080}" -t public public/index.php
