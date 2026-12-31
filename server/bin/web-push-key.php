<?php

declare(strict_types=1);

// Crée la clé privée des notifications Android (Web Push, VAPID) :
//   php bin/web-push-key.php /chemin/hors/de/public/web-push.pem
// La clé n'est jamais affichée et un fichier existant n'est jamais remplacé : changer de clé oblige
// chaque téléphone à se réenregistrer.
$file = $argv[1] ?? '';
if ($file === '' || $file[0] !== '/') {
    fwrite(STDERR, "Usage : php bin/web-push-key.php /chemin/absolu/web-push.pem\n");
    exit(1);
}
$public = realpath(dirname(__DIR__) . '/public');
$directory = realpath(dirname($file));
if ($directory === false || ($public !== false && str_starts_with($directory . '/', $public . '/'))) {
    fwrite(STDERR, "Dossier absent, ou servi par le web : choisir un dossier existant hors de public/.\n");
    exit(1);
}
$key = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_EC, 'curve_name' => 'prime256v1']);
if ($key === false || !openssl_pkey_export($key, $pem)) {
    fwrite(STDERR, "openssl n'a pas pu créer la clé.\n");
    exit(1);
}
umask(0o077);
$handle = @fopen($file, 'x');
if ($handle === false) {
    fwrite(STDERR, "Le fichier existe déjà ou ne peut pas être créé : rien n'a été modifié.\n");
    exit(1);
}
fwrite($handle, $pem);
fclose($handle);
echo "Clé créée : $file (droits 600)\nRenseigner WEB_PUSH_PRIVATE_KEY_FILE=$file dans .env\n";
