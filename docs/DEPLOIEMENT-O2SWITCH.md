# Déployer le serveur ChessArena sur o2switch

État au 28/12/2026 : **le serveur est installé** sur `https://chessarena.matthieu-lebihan.fr`.

| Élément | Valeur |
|---|---|
| Sous-domaine | `chessarena.matthieu-lebihan.fr`, certificat Let's Encrypt (extension cPanel « Let's Encrypt SSL ») |
| Dossier | `~/sites/chessarena-server/`, racine web `public/` |
| PHP / base | PHP 8.4.29, MariaDB 11.4.14, base `<compte>_chessarena`, utilisateur `<compte>_chess` |
| `.env` | droits 600 ; mot de passe de la base tiré au hasard sur le serveur, présent uniquement dans ce fichier |
| E-mails | fermés (`MAIL_TRANSPORT=none`) : créer une adresse d'expédition, puis `MAIL_TRANSPORT=mail` et `MAIL_FROM` |
| Connexion Google | ouverte : `GOOGLE_CLIENT_IDS` du `.env` = ID clients iOS et Android (séparés par une virgule, Android ajouté le 29/12/2026 ; copie d'avant dans `.env.avant-google-android`) du projet Google Cloud `chessarena-519117` ; `/health` renvoie `google: true` |
| Contrôles | `check.php` : installation prête, 19 tables depuis l'ajout de la connexion Google ; `smoke.php` depuis le Mac : 13/13 |

**Mis à jour le 28/12/2026** avec « Se connecter avec Apple » et les pages publiques : 20 tables, `APPLE_CLIENT_IDS=fr.matthieu-lebihan.echecs`, `/health` renvoie `apple: true`, `smoke.php` passe en entier. Pages publiques ouvertes le même jour : `LEGAL_PUBLISHER` et `LEGAL_CONTACT_EMAIL` renseignés, `/confidentialite.html` et `/assistance.html` répondent 200 (copie du `.env` d'avant : `.env.avant-legal`, droits 600, 403 de l'extérieur). `check.php` : installation prête, deux points d'attention (e-mails fermés, révocation Apple sans clé). `LEGAL_SOURCE_URL` pointe vers le dépôt public GitHub. Restent à renseigner dans le `.env` : `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY_FILE` une fois la clé `.p8` déposée hors de `public/` (droits 600). La version précédente est conservée dans `~/sites/chessarena-server.avant-apple` (retour arrière : échanger les deux dossiers ; à supprimer quand la nouvelle est éprouvée).

**Mis à jour le 31/12/2026** avec les notifications distantes, la synchronisation de la progression et les parties par correspondance (commit `c13bcb0`) : 24 tables, `.env` inchangé, `/health` renvoie `progress: true` et `push` fermé (aucune clé). `check.php` : installation prête, quatre points d'attention (e-mails, révocation Apple, clés de notification iOS et Android). Contrôlé de l'extérieur sans rien écrire : routes protégées en 401, pages publiques en 200, `.env` en 403. `smoke.php` n'a pas été relancé (il laisse deux comptes et une partie en base) : aucune requête avec un compte n'a donc été essayée sur cette version en ligne. Retour arrière : dossier `~/sites/chessarena-server.avant-correspondance` ; base d'avant dans `~/chessarena-sauvegardes/base-2026-12-31.sql` (dossier en 700, contient des données de joueurs : à supprimer quand la version est éprouvée).

**À déployer** (corrections de sécurité du 02/01/2027, pas encore en ligne) : 25 tables (`push_device_sessions` ajoutée par `migrate.php`), `/health` renverra `sessions: true`. Aussitôt après :

1. `curl -sI https://chessarena.matthieu-lebihan.fr/api/v1/health` doit répondre 200 avec `strict-transport-security`. Un 301 vers la même adresse est une boucle : le relais de l'hébergeur n'annonce pas HTTPS au `.htaccess` ; retirer les règles « HTTPS obligatoire » et activer la redirection dans cPanel.
2. `curl -sI http://chessarena.matthieu-lebihan.fr/assistance.html` doit répondre 301 vers `https://`.
3. Vérifier que PHP voit l'adresse du joueur et non celle d'un relais (`REMOTE_ADDR`) : sinon la limite de 20 connexions par 10 minutes est partagée par tous les joueurs.
4. Après une connexion Google ou Apple, `var/keys/` contient le fichier du fournisseur.

À savoir : le pare-feu d'o2switch répond 429 à toute requête sans en-tête `User-Agent`. L'application et `smoke.php` en envoient un.

Mettre à jour : reconstruire l'archive (`server/bin/package.sh`), l'envoyer dans `~/sites/`, `unzip -o` (le `.env` n'est pas dans l'archive, il est conservé), puis `php bin/migrate.php && php bin/check.php`.

La suite décrit la procédure d'origine, valable pour une réinstallation ailleurs.

Ce qui a été vérifié ici, le 28/12/2026 :

- L'archive installée sur **MariaDB 11.4** vide, servie par **Apache 2.4 avec PHP en CGI** (le mode qui retire l'en-tête `Authorization`, comme sur certains mutualisés) : `check.php` et `smoke.php` passent.
- Les `.htaccess` sur ce même Apache : `.env`, `.htaccess`, `schema.sql`, `src/` et `bin/` répondent 403, y compris quand la racine du document est mal réglée sur le dossier entier ; un fichier sous `.well-known/` reste servi.
- Les tests du serveur sur MariaDB 11.4, MySQL 9.1 et SQLite (voir `TASKS.md` pour le décompte à jour).
- Mot de passe oublié et vérification d'adresse : essayés de bout en bout sur le simulateur avec le serveur local, les messages étant écrits dans un fichier. **L'envoi réel par la fonction `mail()` de PHP n'a pas été essayé** : il dépend de l'hébergement.
- L'import direct de `schema.sql` dans MariaDB 11.4 (voie sans terminal), deux fois de suite.

Ce qui ne l'a pas été : la remise réelle des e-mails, le serveur web propre à o2switch (les règles sont du mod_rewrite courant, mais seul Apache a tourné ici), PHP 8.2 et 8.3 (seul PHP 8.4 a tourné), et le nombre de processus PHP simultanés que l'hébergement accepte. Les étapes 6 et 7 lèvent les deux premiers doutes.

## Ce qu'il te faut

- Un accès cPanel o2switch.
- Un nom de domaine ou sous-domaine pour l'API, par exemple `api.mondomaine.fr`.
- Un terminal sur l'hébergement. D'après la FAQ d'o2switch, l'outil « Terminal » de cPanel fonctionne sans réglage ; une connexion SSH depuis le Mac demande d'abord d'autoriser ton adresse IP dans l'outil « Autorisation SSH ». Sans terminal, voir « Sans terminal » plus bas.

## Étapes

### 1. Construire l'archive (sur le Mac)

```bash
server/bin/package.sh
```

Le script produit `dist/chessarena-server.zip` et son empreinte SHA-256. L'archive contient `public/`, `src/`, `bin/` (migration, contrôle, modération), `schema.sql`, `.env.example` et les `.htaccess`. Elle ne contient ni tests, ni `vendor/`, ni base locale, ni `.env`. Aucune dépendance Composer n'est nécessaire en production.

### 2. Créer le sous-domaine

Dans cPanel, section des domaines : créer `api.mondomaine.fr` avec pour **racine du document** `chessarena-server/public` (chemin relatif à ton dossier personnel). Seul `public/` doit être servi ; le reste du dossier reste hors du web.

### 3. HTTPS et version de PHP

- Vérifier que le certificat du sous-domaine est émis (outil SSL/TLS de cPanel) et activer la redirection forcée vers HTTPS pour ce domaine.
- Dans « Sélectionner une version de PHP », choisir **PHP 8.2 ou plus récent** et vérifier que les extensions `pdo_mysql` et `mbstring` sont cochées. Ce réglage peut s'appliquer à tout l'hébergement : si d'autres sites y tournent, vérifier qu'ils acceptent cette version.

Le code a été écrit pour PHP 8.2 mais n'a tourné ici que sous PHP 8.4 ; `check.php` (étape 6) refuse une version trop ancienne.

### 4. Créer la base

Dans « Bases de données MySQL » : créer une base, un utilisateur avec un mot de passe long fait de lettres et de chiffres, puis donner à cet utilisateur tous les privilèges sur cette base. Noter les noms complets : cPanel les préfixe par ton identifiant (`identifiant_chessarena`).

### 5. Envoyer et configurer

1. Envoyer `chessarena-server.zip` dans ton dossier personnel (gestionnaire de fichiers de cPanel) et l'extraire : on obtient `chessarena-server/`.
2. Dans ce dossier, copier `.env.example` en `.env` et renseigner :

```
APP_ENV=prod
DATABASE_DSN=mysql:host=localhost;dbname=identifiant_chessarena;charset=utf8mb4
DATABASE_USER=identifiant_utilisateur
DATABASE_PASSWORD=le_mot_de_passe
LONG_POLL_SECONDS=20
MAIL_TRANSPORT=mail
MAIL_FROM=ne-pas-repondre@mondomaine.fr
```

`MAIL_FROM` doit être une adresse de ton domaine, créée au préalable dans cPanel (« Comptes de messagerie ») : c'est l'expéditeur des codes de « mot de passe oublié » et de vérification d'adresse. Sans `MAIL_TRANSPORT=mail` ou avec une adresse invalide, le serveur fonctionne mais ces deux fonctions sont fermées, et l'application l'indique au lieu de proposer un bouton sans effet.

3. Restreindre le fichier : droits `600` (clic droit → permissions, ou `chmod 600 .env`).

Le mot de passe ne doit ni commencer ni finir par une espace ou un guillemet : ils seraient retirés à la lecture.

### 6. Créer les tables et contrôler

Dans le terminal de l'hébergement :

```bash
cd ~/chessarena-server && php bin/migrate.php && php bin/check.php
```

`migrate.php` peut être relancé sans risque. `check.php` ne modifie rien : il contrôle PHP, les extensions, le `.env`, la connexion et la présence des tables du schéma (24 au 31/12/2026), le réglage des e-mails, et doit finir par « Installation prête ». Si la commande `php` du terminal n'est pas la bonne version, `check.php` le dira ; utiliser alors le chemin du PHP choisi à l'étape 3.

### 7. Essai de bout en bout (depuis le Mac)

```bash
php server/bin/smoke.php https://api.mondomaine.fr
```

Le script crée deux comptes temporaires, joue une partie amicale jusqu'au mat, lit le classement, puis supprime les deux comptes. Il vérifie au passage que l'en-tête `Authorization` arrive jusqu'à PHP et que l'interrogation longue attend bien. Il doit finir par « Tous les contrôles passent ».

Trace laissée en base : deux comptes anonymisés (« Compte supprimé », sans e-mail ni mot de passe) et une partie amicale. Pour repartir d'une base vierge avant l'ouverture, vider la base dans phpMyAdmin puis relancer `php bin/migrate.php`.

Le script crée deux comptes d'essai sur un domaine réservé (`example.invalid`) puis les supprime ; le serveur n'envoie rien à ces adresses. Il indique si les e-mails sont ouverts, sans en envoyer : pour contrôler la remise, crée un compte avec ta propre adresse depuis l'application, puis utilise « Mot de passe oublié ? ».

### 8. Brancher l'application

Dans Xcode, cible ChessArena → *Build Settings* → `CHESSARENA_API_BASE_URL`, ligne *Release* : `https://api.mondomaine.fr`. Ou en ligne de commande :

```bash
xcodebuild -project ChessArena.xcodeproj -scheme ChessArena -configuration Release CHESSARENA_API_BASE_URL='https://api.mondomaine.fr' build
```

Vérifié ici avec une adresse factice : la valeur arrive bien dans l'application compilée. L'adresse doit être en HTTPS, iOS refuse le HTTP hors réseau local.

## Sans terminal

- Tables : dans phpMyAdmin, importer `schema.sql` dans la base. Essayé ici sur MariaDB 11.4 avec le client en ligne de commande (16 tables à ce moment-là, mêmes index que par `migrate.php`, réimport sans erreur ; le schéma en compte 18 depuis, les deux nouvelles sont de la même forme) ; l'écran d'import de phpMyAdmin lui-même n'a pas été essayé. Ne fonctionne pas sur MySQL, qui refuse `CREATE INDEX IF NOT EXISTS`.
- `check.php` ne peut pas être lancé : passer directement à l'étape 7, qui révèle les mêmes problèmes de l'extérieur.

## Processus PHP simultanés

Avec `LONG_POLL_SECONDS=20`, chaque joueur en partie occupe un processus PHP presque en permanence. Les hébergements mutualisés plafonnent le nombre de processus par compte ; o2switch publie ses quotas de processeur, de mémoire et de disque par offre, mais pas, à ma connaissance, le nombre de processus simultanés : le demander au support, ou surveiller l'outil de suivi des ressources de cPanel.

Signe que le plafond est atteint : erreurs 503 ou 508, ou site lent dès quelques joueurs. Dans ce cas, mettre `LONG_POLL_SECONDS=0` dans `.env` : l'application passe d'elle-même à une interrogation par seconde, plus bavarde mais qui ne retient aucun processus. Le changement est immédiat, sans recompiler l'application.

## Dépannage

| Symptôme | Cause probable | Remède |
| --- | --- | --- |
| 404 sur `/api/v1/health` | La racine du document ne pointe pas sur `public/`, ou la réécriture d'URL est inactive | Corriger la racine (étape 2) ; vérifier que `public/.htaccess` est bien présent (fichier caché) |
| 403 partout | Droits des dossiers, ou règle d'un `.htaccess` refusée par le serveur web | Dossiers en 755, fichiers en 644 ; lire le journal d'erreurs de cPanel |
| 500 dès la première requête | Directive `.htaccess` non acceptée | Journal d'erreurs de cPanel ; retirer la ligne signalée |
| Redirection sans fin vers `https://` | Le relais de l'hébergeur ne transmet ni `HTTPS` ni `X-Forwarded-Proto` | Retirer les règles « HTTPS obligatoire » de `public/.htaccess` et activer la redirection dans cPanel |
| 503 « Service momentanément indisponible » | `.env` absent ou base injoignable | `php bin/check.php` |
| 401 sur toutes les requêtes authentifiées | En-tête `Authorization` non transmis | Vérifier la ligne `HTTP_AUTHORIZATION` de `public/.htaccess` ; sinon demander au support |
| Certificat HTTPS non renouvelé | Dossier `.well-known` bloqué | `public/.htaccess` le laisse déjà passer ; vérifier qu'il n'a pas été modifié |

Les erreurs PHP sont écrites dans le journal d'erreurs de l'hébergement, préfixées par `[ChessArena]`. En `APP_ENV=prod`, aucun détail n'est renvoyé aux clients.

## Mettre à jour plus tard

1. Sauvegarder la base (ci-dessous).
2. `server/bin/package.sh`, envoyer l'archive, l'extraire par-dessus `chessarena-server/`. Le `.env` n'est pas dans l'archive : il est conservé.
3. `php bin/migrate.php && php bin/check.php`, puis `smoke.php` depuis le Mac.

`migrate.php` ne fait que créer ce qui manque (tables, index). Une évolution qui modifierait une table existante demandera un script dédié ; il n'y en a aucune à ce jour.

## Sauvegarde et retour arrière

- Base : export depuis phpMyAdmin, ou dans le terminal `mysqldump -u identifiant_utilisateur -p identifiant_chessarena > sauvegarde.sql` (le mot de passe est demandé, il n'apparaît pas dans la commande).
- Code : garder l'archive précédente ; revenir en arrière consiste à la ré-extraire.
- Arrêt d'urgence : renommer `public/index.php`. L'application affiche alors une erreur de connexion et tout le jeu hors ligne continue de fonctionner.

## Modération

Les signalements se traitent à la main, dans le terminal :

```bash
cd ~/chessarena-server && php bin/reports.php
```

`php bin/reports.php close <id>` clôt un signalement.

## Notifications distantes

Écrites et testées en local le 31/12/2026, reçues sur un émulateur Android, reçues sur un vrai iPhone le même jour (envoi de test), jamais sur un vrai téléphone Android ; code installé sur o2switch le 31/12/2026. iPhone : ouvertes le jour même (`push.ios: true`). Android : fermées faute de clé. Contrat et format : `docs/NOTIFICATIONS.md`. Tant que les réglages ci-dessous sont vides, `/health` annonce `push.ios` et `push.android` à `false` et les applications ne proposent rien.

1. Mettre à jour le serveur (« Mettre à jour plus tard ») puis `php bin/migrate.php` : la table `push_devices` est créée. Fait le 31/12/2026.
2. **iPhone** — dans le compte Apple Developer, activer « Push Notifications » sur l'identifiant de l'application et créer une clé « Apple Push Notifications service (APNs) » (fichier `.p8`, téléchargeable une seule fois). La déposer hors de `public/`, `chmod 600`, puis renseigner `APNS_TEAM_ID`, `APNS_KEY_ID`, `APNS_PRIVATE_KEY_FILE` dans `.env`. Fait le 31/12/2026 : clé dans `~/chessarena-secrets/`, `.env` précédent gardé au même endroit (`env.avant-apns`).
3. **Android** — sur l'hébergement, créer la clé hors de `public/` : `mkdir -p -m 700 ~/chessarena-secrets && php bin/web-push-key.php ~/chessarena-secrets/web-push.pem`, puis renseigner `WEB_PUSH_PRIVATE_KEY_FILE` (chemin absolu) dans `.env`. Aucun projet Firebase n'est nécessaire. La clé n'est pas affichée et n'est jamais remplacée ; en garder une copie.
4. `php bin/check.php` : les lignes « Notifications iOS » et « Notifications Android » doivent passer à `[ OK ]`. Le contrôle signale notamment un curl sans HTTP/2 (indispensable pour Apple) : présent sur o2switch, vérifié le 31/12/2026.
5. Le dossier `var/` doit être inscriptible : le jeton d'accès d'Apple y est gardé (`var/push`, fichiers en 600).

## Ouvrir les e-mails

État au 31/12/2026 : fermés sur le serveur en ligne (`/api/v1/health` : `email: false`). La version installée sait déjà envoyer : seul le `.env` change, sans nouvelle archive.

1. cPanel › « Comptes de messagerie » : créer `ne-pas-repondre@matthieu-lebihan.fr`. Prendre le domaine principal, pas `chessarena.matthieu-lebihan.fr`, dont le SPF n'autorise pas le relais `spf.jabatus.fr`. Le serveur n'a pas besoin du mot de passe de la boîte.
2. Dans `~/chessarena-server/.env` : `MAIL_TRANSPORT=mail` et `MAIL_FROM=ne-pas-repondre@matthieu-lebihan.fr`.
3. `php bin/check.php` : lignes `MAIL_FROM` et « Fonction mail() de PHP » à `[ OK ]`.
4. Remise réelle : dans l'application, « Mot de passe oublié ? » avec l'adresse d'un compte existant, une fois vers Gmail et une fois vers un autre fournisseur (3 demandes par heure et par adresse, 5 par adresse IP). L'application répond la même chose que l'adresse existe ou non, et même si l'envoi échoue : seule l'arrivée du message fait foi.
5. Dans Gmail, « Afficher l'original » : SPF, DKIM et DMARC doivent indiquer `PASS`.

DNS public relevé le 31/12/2026 pour `matthieu-lebihan.fr` : SPF (serveur et `spf.jabatus.fr`), DKIM (`default._domainkey`) et DMARC (`p=none`) sont publiés. Rien à ajouter a priori ; si l'étape 5 montre un échec, cPanel › « Délivrabilité des e-mails » › « Réparer » pour ce domaine seulement. Si rien n'arrive : cPanel › « Suivre la livraison », puis le journal d'erreurs PHP (lignes `[ChessArena]`).

Pour refermer : `MAIL_TRANSPORT=none`.

## Hors du périmètre de cette procédure

- Publication sur l'App Store (compte Apple Developer, décision sur la licence GPL de Stockfish : voir `ROADMAP.md`).
- Sign in with Apple : non développé (demande un compte Apple Developer payant).
