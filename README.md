# ChessArena

> Nom public de l'application depuis le 28/12/2026 : **Cavalier Émeraude** (identifiant `fr.matthieu-lebihan.echecs`). « ChessArena » reste le nom interne du projet, du code et du serveur.

Application d'échecs native iOS (SwiftUI) et son serveur multijoueur (PHP, prévu pour o2switch).

- **Phase 1 — livrée** : MVP jouable hors connexion — règles complètes, partie locale à deux, partie contre dix adversaires Stockfish, pendules, aides, historique et relecture.
- **Phase 2 — livrée, serveur installé le 28/12/2026** (`https://chessarena.matthieu-lebihan.fr`) : comptes, parties en ligne en temps réel, appariement classé, invitations par code ou lien, revanche, classement Glicko-2 par cadence, reconnexion. Le serveur n'est pas encore installé sur o2switch : tant que l'URL de production n'est pas renseignée, l'application en version *Release* affiche « serveur non configuré » et tout le reste fonctionne hors connexion.
- **Phase 3 — livrée** : analyse complète de partie par Stockfish (courbe d'évaluation, coups clés), statistiques détaillées, 160 problèmes tactiques, 11 leçons interactives. Tout fonctionne hors connexion.
- **Phase 4 — livrée en local, pas encore déployée** : amis, messagerie, défis entre amis, tournois toutes rondes de 3 à 8 joueurs (côté serveur, donc soumis au même déploiement que la phase 2) ; succès, missions du jour et rappel quotidien (hors connexion). Blocage et signalement de joueurs, modération manuelle. Notifications distantes écrites mais pas encore en service : voir `docs/NOTIFICATIONS.md` et les limites dans `ROADMAP.md`.
- **Phase 5 — livrée** : coach personnel hors connexion. Diagnostic des points faibles sur les dix dernières parties analysées par Stockfish, séance quotidienne de 12 minutes (ses propres erreurs à rejouer, une leçon, des problèmes). Méthode et seuils dans `docs/ARCHITECTURE.md`.

## Prérequis

- macOS avec Xcode 26 ou plus récent (développé avec Xcode 27.2, Swift 6.4)
- Simulateur ou appareil iOS 17+ en **arm64** (Mac Apple Silicon pour le simulateur ; le simulateur x86_64 est exclu car Stockfish est compilé avec NEON)

- Pour le multijoueur en local : PHP 8.2+ avec `pdo_sqlite` (et Composer, uniquement pour lancer les tests du serveur)

L'application n'a aucune dépendance externe : pas de CocoaPods, pas de paquet distant. Le serveur n'a aucune dépendance en production.

## Installation

1. Ouvrir `ChessArena.xcodeproj` dans Xcode.
2. Choisir le schéma **ChessArena** et un simulateur iPhone.
3. Lancer (⌘R). La première compilation dure quelques minutes (Stockfish, C++).

En ligne de commande :

```bash
xcodebuild -project ChessArena.xcodeproj -scheme ChessArena -destination 'platform=iOS Simulator,name=iPhone 16e' -derivedDataPath build build
```

Pour un appareil physique, renseigner son équipe de signature dans la cible *ChessArena → Signing & Capabilities*.

## Multijoueur en local

Lancer le serveur de développement (SQLite, rien à configurer ; la base est créée dans `server/var/`) :

```bash
server/bin/serve.sh
```

Depuis le 28/12/2026 l'application vise le serveur installé (`https://chessarena.matthieu-lebihan.fr`) en *Debug* comme en *Release*. Pour travailler contre le serveur local, remettre `CHESSARENA_API_BASE_URL = http://localhost:8080` sur la ligne *Debug* des réglages de compilation ; le simulateur joint alors directement ce serveur. Créer un compte depuis l'onglet **Jouer** ou **Profil**, puis lancer une partie classée ou inviter un ami. Pour jouer contre soi-même, il faut un second compte sur un second simulateur (ou piloter l'API avec `curl`).

`server/tests/fixtures/dev-accounts.json` contient deux comptes d'essai réservés au serveur local ; ils n'existent que si on les a créés dans sa propre base.

Sur un iPhone physique, `localhost` désigne le téléphone : remplacer `CHESSARENA_API_BASE_URL` par l'adresse du Mac sur le réseau local et lancer `HOST=0.0.0.0 server/bin/serve.sh`.

## Connexion avec Google

Bouton « Continuer avec Google » sur l'écran de compte. Sans bibliothèque tierce : l'application ouvre la page de Google dans `ASWebAuthenticationSession` (OAuth 2.0 avec PKCE), reçoit un jeton d'identité et l'envoie à `POST /auth/google`. Le serveur vérifie lui-même la signature RS256 contre les clés publiques de Google, l'émetteur, le destinataire, l'expiration, le nonce et que Google a vérifié l'adresse. Il retrouve le compte lié à cette identité Google, sinon le compte qui porte la même adresse, sinon en crée un (sans mot de passe, adresse déjà vérifiée). Si le compte trouvé par l'adresse ne l'avait jamais vérifiée, son mot de passe est retiré et ses sessions fermées avant le rattachement.

Fermée tant que les deux réglages sont vides ; le bouton est alors masqué :

1. Google Cloud Console → *API et services* → *Identifiants* → *Créer un ID client OAuth* de type **iOS**, identifiant de bundle `fr.matthieu-lebihan.echecs` (configurer l'écran de consentement si demandé).
2. Application : réglage de compilation `CHESSARENA_GOOGLE_CLIENT_ID` = l'ID client (`….apps.googleusercontent.com`).
3. Serveur : ligne `GOOGLE_CLIENT_IDS=` du `.env` = le même ID client.

État au 28/12/2026 : ID client iOS créé dans le projet Google Cloud « ChessArena » (`chessarena-519117`), renseigné dans l'application et dans le `.env` du serveur ; le serveur annonce `google: true`, le bouton s'affiche, Google accepte l'ID et l'adresse de retour de l'application (et refuse une adresse erronée). **Connexion complète essayée sur l'iPhone par le titulaire du compte le 28/12/2026 : elle fonctionne** (constat rapporté par lui, non rejoué par un test automatique). L'écran de consentement est en mode **Test** : seuls les comptes inscrits comme utilisateurs de test (Google Auth Platform → Audience) peuvent se connecter ; le publier pour tous est à faire avant la sortie sur l'App Store. Côté code : 9 tests automatiques (jetons signés avec une clé d'essai). Le bouton est neutre, sans logo Google. Pour l'App Store, Apple demande de proposer aussi « Se connecter avec Apple » dès qu'une connexion tierce existe.

## Se connecter avec Apple

Bouton « Continuer avec Apple » au-dessus du bouton Google (Apple l'exige dès qu'une connexion tierce existe). L'application passe par `AuthenticationServices`, envoie le jeton d'identité, le nonce et le code d'autorisation à `POST /auth/apple`. Le serveur vérifie le jeton comme pour Google (même classe `OidcIdTokenVerifier`, clés publiques d'Apple), puis échange le code contre un jeton de rafraîchissement gardé dans la table `apple_tokens` : il sert uniquement à révoquer l'accès chez Apple quand le compte est supprimé.

Fermée tant que `APPLE_CLIENT_IDS` est vide ; le bouton est alors masqué. La révocation demande en plus la clé d'équipe (`APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY_FILE`) ; sans elle la connexion fonctionne mais rien n'est révoqué.

État au 28/12/2026 : code écrit, 8 tests automatiques (jetons signés avec une clé d'essai, échanges avec Apple simulés), application compilée avec la capacité « Sign in with Apple ». **Jamais essayé contre les serveurs d'Apple** : il faut d'abord que l'identifiant d'app soit enregistré avec cette capacité dans le compte développeur et que le serveur d'o2switch soit mis à jour. Le serveur en ligne tourne encore sur la version précédente.

## Publication sur l'App Store

Préparation décrite dans [docs/APP-STORE.md](docs/APP-STORE.md) : état, décisions en attente (nom et identifiant, dépôt public imposé par la GPL, éditeur et contact), textes de la fiche, réponses aux questionnaires, étapes. Version 1.0.0, iPhone seulement. Icône produite par `swift Tools/AppIcon/make-icon.swift <sortie.png>`. Captures dans `docs/app-store/captures/`.

Le serveur sert deux pages publiques, `/confidentialite.html` et `/assistance.html` (`server/src/Web/LegalPages.php`), dès que `LEGAL_PUBLISHER` et `LEGAL_CONTACT_EMAIL` sont renseignés ; sinon elles répondent 503. L'application y renvoie depuis Profil → À propos.

## Déploiement du serveur sur o2switch

**Réalisé le 28/12/2026** : le serveur tourne sur `https://chessarena.matthieu-lebihan.fr` (PHP 8.4.29, MariaDB 11.4.14, 18 tables, contrôle `check.php` et essai `smoke.php` 13/13 passés). Les e-mails y sont fermés (`MAIL_TRANSPORT=none`) tant qu'une adresse d'expédition n'existe pas. La procédure complète, pas à pas, est dans [docs/DEPLOIEMENT-O2SWITCH.md](docs/DEPLOIEMENT-O2SWITCH.md). En résumé :

1. `server/bin/package.sh` construit `dist/chessarena-server.zip` (sans tests, sans `vendor/`, sans `.env`).
2. Dans cPanel : sous-domaine dont la racine du document pointe sur `chessarena-server/public`, HTTPS, PHP 8.2 ou plus récent, base MariaDB et son utilisateur.
3. Envoyer et extraire l'archive, copier `.env.example` en `.env` et le remplir.
4. Sur l'hébergement : `php bin/migrate.php` puis `php bin/check.php` (contrôle de l'installation, ne modifie rien).
5. Depuis le Mac : `php server/bin/smoke.php https://api.mondomaine.fr` (deux comptes temporaires, une partie jusqu'au mat, nettoyage).
6. Renseigner `CHESSARENA_API_BASE_URL` pour la configuration *Release*, en HTTPS.

Si l'hébergeur limite le nombre de processus PHP simultanés, mettre `LONG_POLL_SECONDS=0` : l'application passe alors d'elle-même à une interrogation toutes les secondes.

## Tests

```bash
swift test --package-path Packages/ChessCore
```

```bash
swift test --package-path Packages/StockfishKit
```

```bash
cd server && composer install && vendor/bin/phpunit tests
```

- `ChessCore` : 116 tests — perft sur 6 positions de référence, FEN, roque, prise en passant, promotion, SAN, mat, pat, répétitions, règles des 50/75 coups, matériel insuffisant, PGN, pendule ; et pour la phase 3 : lignes d'entraînement, validité des 160 problèmes et des leçons, bilan d'analyse, ouvertures, progression ; et pour la phase 4 : succès, missions du jour, séries de jours complets ; et pour la phase 5 : phases de jeu, relevé des erreurs, faiblesses du coach, construction de la séance.
- `StockfishKit` : 6 tests — analyse des lignes UCI, mat en 1, MultiPV, niveau 0, position matée, annulation.
- `server` : 130 tests — règles côté serveur (perft sur les mêmes positions de référence), Glicko-2 (exemple de l'article de Glickman), et API de bout en bout : comptes, appariement, coups, pendule, chute du drapeau, nulles, abandon, revanche, invitations, classement, suppression de compte ; et pour la phase 4 : amis, messages, défis, boîte de réception, tournois (appariements, exempts, forfaits, départage), blocage et signalement. Les 37 tests des phases 1 à 3 passent sur SQLite et sur MariaDB 11.4 ; la suite complète passe sur SQLite et sur MySQL 9.1 (dernière relance sur MySQL avant l'ajout du refus de revanche entre joueurs bloqués, vérifié sur SQLite seulement), et de nouveau en entier sur MariaDB 11.4 le 31/12/2026 (121 tests), puis le 02/01/2027 (130 tests), synchronisation, parties par correspondance et sessions comprises. Pour MySQL ou MariaDB :

```bash
TEST_DATABASE_DSN='mysql:host=127.0.0.1;dbname=base_jetable;charset=utf8mb4' TEST_DATABASE_USER=… TEST_DATABASE_PASSWORD=… vendor/bin/phpunit tests
```

Attention : cette commande supprime toutes les tables de la base indiquée. Ne jamais la pointer sur une base réelle.

## Problèmes tactiques et leçons : outil PuzzleForge

`Tools/PuzzleForge` est un outil macOS en ligne de commande, hors de l'application. Il n'est utile que pour régénérer les problèmes ou recontrôler les leçons.

```bash
swift build -c release --package-path Tools/PuzzleForge
```

Générer des problèmes (ici 30 mats en 1, 45 en 2, 20 en 3, 65 gains décisifs ; la durée dépend de la machine et n'a pas été chronométrée) :

```bash
Tools/PuzzleForge/.build/release/PuzzleForge generate Packages/ChessCore/Sources/ChessCore/Resources/puzzles.json 30 45 20 65
```

Contrôler au moteur les exercices des leçons :

```bash
Tools/PuzzleForge/.build/release/PuzzleForge verify-lessons
```

Après une génération, relancer les tests de `ChessCore` : ils valident chaque problème. La méthode est décrite dans `docs/ARCHITECTURE.md`.

## Variables d'environnement

Aucun secret n'est présent dans le dépôt. `server/.env` n'est jamais versionné.

Serveur (`server/.env`, modèle dans `server/.env.example`) :

| Variable | Rôle | Défaut |
| --- | --- | --- |
| `APP_ENV` | `dev` : erreurs détaillées ; `prod` : messages génériques | `prod` |
| `DATABASE_DSN` | DSN PDO. SQLite en local, `mysql:host=…;dbname=…;charset=utf8mb4` sur o2switch | SQLite dans `server/var/` |
| `DATABASE_USER` | Utilisateur de la base (MySQL/MariaDB) | vide |
| `DATABASE_PASSWORD` | Mot de passe de la base | vide |
| `LONG_POLL_SECONDS` | Durée maximale d'une interrogation longue ; `0` = interrogation courte | `20` |
| `MAIL_TRANSPORT` | `mail` : envoi par la fonction `mail()` de PHP ; `file` : messages écrits dans `server/var/mail/` (développement) ; `none` : aucun envoi, « mot de passe oublié » et vérification d'adresse fermés | `file` en `dev`, `none` en `prod` |
| `MAIL_FROM` | Adresse d'expéditeur, obligatoire avec `MAIL_TRANSPORT=mail` | vide |
| `GOOGLE_CLIENT_IDS` | ID client OAuth Google acceptés, séparés par des virgules. Vide : connexion avec Google fermée | vide (renseigné chez o2switch) |
| `APPLE_CLIENT_IDS` | Identifiants de bundle acceptés pour « Se connecter avec Apple », séparés par des virgules. Vide : connexion fermée | vide |
| `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY_FILE` | Équipe, identifiant et chemin du fichier `.p8` de la clé « Sign in with Apple » (hors de `public/`, droits 600). Servent à révoquer l'accès à la suppression d'un compte | vides |
| `APNS_TEAM_ID`, `APNS_KEY_ID`, `APNS_PRIVATE_KEY_FILE`, `APNS_BUNDLE_ID` | Clé APNs des notifications sur iPhone (`docs/NOTIFICATIONS.md`). Vides : notifications iOS fermées | vides |
| `WEB_PUSH_PRIVATE_KEY_FILE` | Clé Web Push des notifications Android, créée par `php bin/web-push-key.php`. Vide : notifications Android fermées | vide |
| `LEGAL_PUBLISHER`, `LEGAL_CONTACT_EMAIL` | Éditeur et adresse de contact affichés sur les pages publiques. Vides : pages en 503 | vides |
| `LEGAL_SOURCE_URL` | Adresse `https` du dépôt public du code source, affichée sur la page d'assistance | vide |

Application (réglage de compilation Xcode, injecté dans `Config/Info.plist`) :

| Réglage | Rôle | Défaut |
| --- | --- | --- |
| `CHESSARENA_API_BASE_URL` | Adresse du serveur, sans `/api/v1` | `https://chessarena.matthieu-lebihan.fr` (les deux configurations) |
| `CHESSARENA_GOOGLE_CLIENT_ID` | ID client OAuth Google de type iOS. Vide : bouton Google masqué | ID du projet `chessarena-519117` |
| `CHESSARENA_SOURCE_URL` | Adresse `https` du dépôt public du code source, affichée dans les licences. Vide : lien masqué | `https://github.com/matbihan/cavalier-emeraude` |

## Structure

| Dossier | Rôle |
| --- | --- |
| `Packages/ChessCore` | Moteur de règles en Swift pur (aucune dépendance UI), réutilisable et testé ; `Training/` : problèmes, leçons, bilan d'analyse, ouvertures ; `Engagement/` : succès et missions ; `Coach/` : diagnostic et séance du jour |
| `Tools/PuzzleForge` | Outil de développement : génération des problèmes et contrôle des leçons par Stockfish |
| `Packages/StockfishKit` | Stockfish 17.1 embarqué + pont C + façade Swift (`actor`) |
| `ChessArena/` | Application SwiftUI : design system, échiquier, session de jeu, écrans, client en ligne (`Online/`), succès et missions (`Engagement/`), coach (`Coach/`) |
| `server/` | API multijoueur en PHP sans dépendance : règles, pendule, appariement, Glicko-2, amis, messages, tournois, blocage et signalement |
| `Config/Info.plist` | Adresse du serveur, schéma d'URL `chessarena://` |
| `docs/ARCHITECTURE.md` | Architecture, méthodes de calcul, approximations assumées |
| `ROADMAP.md`, `TASKS.md` | Phases du projet et suivi des tâches |

## Licences

- **Stockfish 17.1** — GNU GPL v3 (`Packages/StockfishKit/Sources/CStockfish/stockfish/COPYING.txt`). Les sources sont embarquées sans modification, hormis le retrait de `main.cpp` remplacé par `bridge.cpp`. **Conséquence : l'application qui lie Stockfish doit elle-même être distribuée sous GPL-3.0, sources comprises.** Ce point est à trancher avant toute publication sur l'App Store (voir `docs/ARCHITECTURE.md`, § Licences).
- **Réseaux NNUE** `nn-1c0000000000.nnue` et `nn-37f18f62d772.nnue` — fournis par le projet Stockfish (tests.stockfishchess.org), mêmes conditions.
- **Problèmes tactiques et leçons** — créations de ce projet : positions issues de parties jouées par le moteur contre lui-même, textes originaux. Aucune base de problèmes tierce n'est utilisée.
- **Pièces, sons, identité visuelle** — créations originales de ce projet (pièces dessinées en vectoriel dans `ChessArena/DesignSystem/Pieces.swift`, sons synthétisés à l'exécution).
- Icônes d'interface : SF Symbols d'Apple, utilisables dans les applications des plateformes Apple.
