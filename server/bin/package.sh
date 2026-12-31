#!/bin/sh
# Construit l'archive à envoyer sur l'hébergement : dist/chessarena-server.zip (à la racine du dépôt).
# N'y entrent ni les tests, ni vendor/, ni var/, ni le fichier .env, ni les outils de développement.
set -eu
cd "$(dirname "$0")/.."
ROOT=$(pwd)
DIST="$ROOT/../dist"
STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT

for file in $(find src bin public -name '*.php'); do
    php -l "$file" >/dev/null || { echo "Erreur de syntaxe : $file" >&2; exit 1; }
done

OUT="$STAGE/chessarena-server"
mkdir -p "$OUT/bin"
cp -R src public "$OUT/"
cp bin/migrate.php bin/check.php bin/reports.php bin/web-push-key.php bin/.htaccess "$OUT/bin/"
cp schema.sql .env.example .htaccess "$OUT/"
date -u '+Archive construite le %Y-%m-%d à %H:%M UTC' > "$OUT/VERSION"

if find "$OUT" -name '.env' -o -name '*.sqlite*' -o -name 'tests' -o -name 'vendor' | grep -q .; then
    echo "Fichier interdit dans l'archive." >&2
    exit 1
fi

mkdir -p "$DIST"
rm -f "$DIST/chessarena-server.zip"
(cd "$STAGE" && zip -qr -X "$DIST/chessarena-server.zip" chessarena-server)
(cd "$DIST" && shasum -a 256 chessarena-server.zip > chessarena-server.zip.sha256)
echo "Archive : $DIST/chessarena-server.zip"
unzip -l "$DIST/chessarena-server.zip" | tail -1
cat "$DIST/chessarena-server.zip.sha256"
