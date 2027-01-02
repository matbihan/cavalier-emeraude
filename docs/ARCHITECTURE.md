# Architecture de ChessArena

## Vue d'ensemble

```
ChessArena.xcodeproj          application iOS (SwiftUI, iOS 17+, Swift 6)
├── ChessArena/
│   ├── App/                  point d'entrée, AppModel, navigation à cinq onglets
│   ├── DesignSystem/         Theme (couleurs, typographie, composants), pièces vectorielles
│   ├── Board/                BoardView : échiquier interactif
│   ├── Game/                 GameSession (déroulement d'une partie), MoveFeedback
│   ├── Models/               GameSetup, SavedGame, Opponent
│   ├── Services/             AppSettings, GameStore, FeedbackPlayer
│   └── Screens/              Accueil, Jouer, Partie, Relecture, Profil, rubriques à venir
└── Packages/
    ├── ChessCore/            règles du jeu, Swift pur, sans UI
    └── StockfishKit/         Stockfish 17.1 + pont C + façade Swift
```

Les dépendances vont dans un seul sens : `Screens → Game/Board → Services/Models → ChessCore / StockfishKit`. `ChessCore` ne dépend de rien et pourra être réutilisé tel quel (validation côté client du multijoueur, tests).

## ChessCore

- `Position` : échiquier de 64 cases, trait, droits de roque, case en passant, compteurs. Génération pseudo-légale puis filtrage de légalité. Import/export FEN avec validation.
- `Game` : suite de coups, issue de la partie, annulation, répétitions, nulles réclamables et automatiques, abandon, accord, chute du drapeau.
- `SAN`, `PGN` : notation algébrique (génération et lecture), export/import PGN.
- `ChessClock` : pendule déterministe ; l'heure est fournie par l'appelant, ce qui la rend testable et réutilisable côté serveur.

Validation : perft sur six positions de référence (nombre de nœuds identique aux valeurs publiées), plus des tests ciblés par règle.

### Règles : choix et approximations assumés

- Triple répétition et règle des 50 coups : **réclamables** par le joueur au trait (bouton « Nulle »). Quintuple répétition et règle des 75 coups : **automatiques**, conformément aux règles FIDE.
- Réclamation simplifiée : la nulle se réclame quand la position est déjà apparue trois fois, pas en annonçant le coup qui la produirait.
- Position morte : détectée par le matériel (roi seul, roi + pièce mineure, fous de même couleur). Les positions bloquées par les pions ne sont pas détectées.
- Chute du drapeau : nulle si l'adversaire n'a plus que son roi ou un matériel insuffisant, défaite sinon. C'est l'approximation usuelle des serveurs de jeu, pas l'analyse exhaustive « aucune suite de coups légaux ne mène au mat ».

## StockfishKit

Stockfish s'exécute dans le processus de l'application : `bridge.cpp` remplace les flux `std::cin`/`std::cout` par des tampons en mémoire et expose `sf_start`, `sf_send`, `sf_read_line`. L'acteur `StockfishEngine` sérialise les recherches (une à la fois), gère l'annulation (`stop`) et traduit les lignes `info` en `EngineLine`.

Les réseaux NNUE sont des ressources du paquet (≈ 78 Mo), chargées au démarrage du moteur. Compilation arm64 uniquement (NEON).

## Niveaux de l'ordinateur

Chaque adversaire combine quatre réglages réels :

| Réglage | Effet |
| --- | --- |
| `Skill Level` UCI (0–20) | affaiblissement interne de Stockfish |
| Limite de recherche | profondeur ou temps par coup |
| `deviationChance` | probabilité de jouer une autre ligne MultiPV que la meilleure |
| Répertoire d'ouvertures | lignes SAN propres à l'adversaire, jouées tant que la partie les suit |

Les Elo affichés sont des **estimations indicatives** fixées à la main, non mesurées par des matchs d'étalonnage. L'interface les présente comme « environ … Elo (estimation) ».

## Explication des coups

Aucun texte d'analyse n'est inventé. Pour chaque coup du joueur (aide « Explication des erreurs ») :

1. Stockfish analyse la position avant le coup et après le coup, profondeur 12.
2. Les évaluations sont converties en score attendu : `E = 1 / (1 + 10^(−cp/400))`.
3. La perte `E(meilleur) − E(joué)` donne la mention : < 0,02 Excellent, < 0,05 Bon, < 0,10 Imprécision, < 0,20 Erreur, sinon Erreur majeure.
4. Le message cite la perte en pions, le coup préféré du moteur et sa variante principale telle que renvoyée, avec la profondeur.

La profondeur 12 est rapide mais limitée : une analyse plus profonde peut contredire la mention. L'analyse complète de partie (phase 3) emploie les mêmes seuils.

## Persistance

- Parties terminées : `Application Support/…/games.json` (PGN + métadonnées).
- Partie en cours : `current.json`, réécrit après chaque coup, proposé à la reprise sur l'accueil.
- Réglages : `UserDefaults` (`chessarena.settings.v1`).

Aucune donnée ne quitte l'appareil en phase 1.

## Concurrence

Swift 6, isolation par défaut sur l'acteur principal pour l'application. Seul le moteur vit hors du fil principal (acteur `StockfishEngine` + fil de lecture UCI). Attention : SwiftUI résout certaines valeurs sur son fil de rendu ; les fermetures passées à UIKit/SwiftUI pour cela (`Shape.path`, couleurs dynamiques) sont non isolées.

## Internationalisation

Interface en français. Les libellés passent par `Text`/`LocalizedStringKey`/`String(localized:)`, donc extractibles vers un catalogue de chaînes pour ajouter des langues ; la notation des coups est francisée par `frenchSAN` (R D T F C), le PGN exporté reste en notation anglaise standard.

## Multijoueur (phase 2)

### Choix imposés par l'hébergement

o2switch est un hébergement mutualisé : PHP et MariaDB sont disponibles, mais ni processus longue durée garanti, ni WebSocket, ni Redis acquis. Le serveur est donc écrit en **PHP 8.2 sans aucune dépendance** (PDO seul), et le temps réel repose sur l'**interrogation longue** : `GET /games/{id}?since=version&wait=20` ne répond que lorsque la partie a changé ou au bout du délai. Chaque partie porte un numéro de version incrémenté à chaque événement. Si l'hébergeur limite les processus PHP, `LONG_POLL_SECONDS=0` bascule en interrogation courte et l'application espace alors ses requêtes d'une seconde.

Conséquence assumée : la latence d'un coup est celle d'un aller-retour HTTP (typiquement 100 à 300 ms), suffisante pour le blitz, limite pour le bullet. Un passage aux WebSockets demanderait un autre hébergement ; seul `OnlineGameSession` côté application et la route de lecture côté serveur seraient à remplacer.

### Serveur (`server/`)

| Élément | Rôle |
| --- | --- |
| `public/index.php` | Point d'entrée unique ; seul dossier exposé au web |
| `src/Kernel.php` | Routage sous `/api/v1`, traduction des erreurs en JSON |
| `src/Chess/Position.php` | Règles complètes en PHP, validées par perft sur les positions de référence de `ChessCore` |
| `src/Service/GameService.php` | Coups, pendule, fins de partie, nulles, abandon, revanche |
| `src/Service/MatchmakingService.php` | File d'appariement en base |
| `src/Service/InvitationService.php` | Invitations par code de 6 caractères |
| `src/Service/RatingService.php`, `src/Rating/Glicko2.php` | Classements |
| `src/Service/AuthService.php`, `RateLimiter.php` | Comptes, jetons, limitation de débit |
| `schema.sql` | Schéma commun SQLite / MariaDB |

**Le serveur fait autorité** sur les règles et sur le temps : l'application n'envoie qu'un coup au format UCI avec le numéro de demi-coup attendu ; le serveur le valide, décompte le temps écoulé à sa propre horloge et renvoie l'état complet. Toute écriture sur une partie se fait dans une transaction avec verrou de ligne.

Règles de partie en ligne :

- La pendule de chaque camp démarre après son premier coup. Sans premier coup au bout de 60 s, la partie est annulée ; un abandon avant le deuxième demi-coup l'annule aussi. Une partie annulée ne modifie aucun classement. Exception : une partie de tournoi n'est jamais annulée (voir § Tournois).
- Chute du drapeau constatée par le serveur : défaite, ou nulle si l'adversaire n'a pas le matériel pour mater.
- Un joueur n'a qu'une partie active à la fois. La revanche inverse les couleurs.
- Présence de l'adversaire : il est « en ligne » s'il a interrogé la partie dans les 30 dernières secondes.

Approximations assumées, différentes des règles strictes de la FIDE ou des grands sites :

- La triple répétition et la règle des 50 coups sont appliquées **automatiquement** en ligne (hors ligne elles restent réclamables) : cela évite un échange de réclamations sur un canal lent.
- **Pas de compensation de latence** : le temps de transit réseau est décompté au joueur.
- **Pas de défaite pour déconnexion** : un joueur déconnecté perd seulement à la chute de son drapeau.
- Pas de détection de triche ni d'assistance moteur.

### Classement

Glicko-2 (Glickman, 2012), τ = 0,5, classement initial 1500, déviation 350, volatilité 0,06, calculé séparément pour bullet (moins de 3 min estimées), blitz (moins de 10), rapide (moins de 60) et classique, la durée estimée étant *temps initial + 40 × incrément*. La mise à jour est faite **après chaque partie** (période d'une partie), comme le font les sites en ligne, et non par période de plusieurs parties comme dans l'article d'origine. Un classement est affiché provisoire (« ? ») tant que sa déviation dépasse 110. Seules les parties issues de l'appariement sont classées ; les invitations sont amicales.

L'appariement réunit deux demandes de même cadence dont l'écart de classement est inférieur à une fenêtre qui s'élargit avec l'attente.

### Comptes et sécurité

- Codes par e-mail (`EmailCodeService`) : mot de passe oublié et vérification d'adresse reposent sur un code à 6 chiffres, valable 15 minutes, dont seul le SHA-256 est stocké, abandonné après 5 essais faux. Les demandes sont limitées par compte, par adresse et par IP ; la réponse à « mot de passe oublié » est la même que le compte existe ou non. Changer le mot de passe ferme toutes les sessions et oublie leurs appareils. Le transport (`Mail/`) est une interface : `mail()` en production, fichier en développement, tableau en test ; sans transport, `/health` annonce `email: false` et l'application retire les deux fonctions au lieu de montrer un bouton sans effet.
- Évolution du classement (`GET /me/ratings/history`) : relue dans la table `games` (classement après chaque partie classée), sans table dédiée, donc valable aussi pour les parties jouées avant l'ajout de la courbe.
- Mots de passe hachés par `password_hash` (algorithme par défaut de PHP). Jetons de session aléatoires de 256 bits, dont seul le SHA-256 est stocké ; côté application le jeton est dans le Trousseau.
- Sessions (`SessionService`) : fermées après 180 jours sans requête. `POST /auth/logout-others` ferme toutes celles du compte sauf la session courante ; annoncé par `"sessions": true` dans `/health`, sans quoi les applications ne montrent pas le bouton. Un appareil enregistré pour les notifications est lié à la session qui l'a enregistré (`push_device_sessions`) et oublié avec elle.
- Limitation de débit en base : 10 inscriptions par heure et 20 connexions par 10 minutes par adresse IP, et 10 mots de passe refusés par quart d'heure pour un même compte, toutes adresses IP confondues (remis à zéro par une connexion réussie). Le message d'échec, la limite et le temps de réponse sont les mêmes que l'adresse soit connue ou non. Contrepartie : qui connaît l'adresse d'un joueur peut l'empêcher d'ouvrir une nouvelle session par mot de passe pendant un quart d'heure ; ses sessions ouvertes et la connexion Apple ou Google ne sont pas touchées.
- Suppression de compte depuis l'application (exigence de l'App Store), confirmée par le mot de passe : adresse et classements sont effacés, les parties restent chez les adversaires sous le nom « Compte supprimé ».
- HTTP n'est accepté par l'application que vers le réseau local (développement). La production est en HTTPS : `public/.htaccess` renvoie les lectures en `http://` vers `https://` et refuse les autres requêtes, `index.php` envoie `Strict-Transport-Security`.

Connexion avec Google : `Online/GoogleSignIn.swift` (OAuth 2.0 avec PKCE dans `ASWebAuthenticationSession`, sans SDK) et `server/src/Auth/GoogleIdTokenVerifier.php` (signature RS256, émetteur, destinataire, expiration, nonce ; clés de Google gardées 6 h dans `var/keys/`). Les identités externes sont dans `user_identities` ; un compte ainsi créé n'a pas de mot de passe (`hasPassword` faux).

Non réalisé : réinitialisation du mot de passe et vérification de l'adresse (il faut un envoi d'e-mails), Sign in with Apple. Notifications distantes : voir « Notifications ». Blocage et signalement : voir « Blocage et signalement » plus bas.

### Application (`ChessArena/Online/`)

- `APIClient` : requêtes JSON, erreurs typées ; `ServerConfig` lit l'adresse du serveur dans `Info.plist`.
- `AccountModel` : session, profil, classements ; se déconnecte seul sur une réponse 401.
- `OnlineGameSession` : boucle d'interrogation longue, coup affiché immédiatement puis confirmé par le serveur (annulé s'il est refusé), prémouvements, pendule interpolée localement entre deux états serveur.

**Reconnexion** : en cas de coupure, la session passe en état « reconnexion », réessaie avec une attente croissante et renvoie le coup en attente jusqu'à sa prise en compte ; le serveur ignore un coup déjà reçu grâce au numéro de demi-coup. Au retour au premier plan ou au relancement, l'application redemande la partie active du compte et propose de la reprendre.

Les parties en ligne terminées sont archivées dans l'historique local avec leur PGN ; les statistiques « contre l'ordinateur » ne les comptent pas.

## Progression (phase 3)

Toute la logique est dans `ChessCore/Training`, sans interface ni moteur, donc testable seule. L'application y ajoute le moteur (`ChessArena/Analysis`), le stockage (`ChessArena/Training`, `ChessArena/Stats`) et les écrans (`Screens/Analysis`, `Screens/Learn`, `StatsView`).

### Analyse de partie

1. Chaque position de la partie reçoit une recherche Stockfish à profondeur 12 (une seule par position : l'évaluation après un coup sert aussi d'évaluation avant le suivant). Les positions terminales (mat, pat) ne sont pas envoyées au moteur.
2. Les évaluations sont ramenées au point de vue des Blancs, puis converties en score attendu `E = 1 / (1 + 10^(−cp/400))`, centipions bornés à ±2000.
3. Mention d'un coup : perte de score attendu pour le camp qui joue, mêmes seuils que l'explication des coups. Un coup identique au premier choix du moteur a une perte nulle.
4. Perte moyenne en centipions : évaluations bornées à ±1000 pour qu'un mat manqué n'écrase pas la moyenne.
5. Coups clés : au plus cinq erreurs ou erreurs majeures, les plus coûteuses, présentées dans l'ordre de la partie.
6. La variante affichée est celle renvoyée par le moteur pour la position, convertie en notation française, sans ajout.

Le résultat est mis en cache par partie (`Application Support/ChessArena/analyses/<id>.json`) et supprimé avec la partie.

Limites : la profondeur 12 est rapide (environ 2 s au simulateur pour une partie de 17 coups ; non mesuré sur appareil ni sur longue partie) mais une analyse plus profonde peut contredire une mention ; la courbe est bornée à ±10 pions.

### Problèmes tactiques

Les 160 problèmes de `Resources/puzzles.json` sont produits par `Tools/PuzzleForge`, sans base tierce :

1. Stockfish joue contre lui-même à faible niveau (skill 0 à 6, profondeur 2 à 5, ouvertures variées) pour obtenir des positions où des fautes sont commises.
2. Chaque position est examinée à profondeur 12 avec deux variantes, puis confirmée à profondeur 18.
3. Mats en 1, 2 ou 3 : retenus si aucun second coup ne mate aussi vite. Au dernier coup plusieurs mats peuvent exister ; l'application accepte tout coup qui mate.
4. Gain décisif : meilleur coup à +3 pions au moins, second coup à +1,5 au plus, écart d'au moins 2,5.

Le **niveau** (1 à 5) est une estimation tirée de la longueur de la solution et du caractère discret du premier coup. Ce n'est pas un classement Elo et il n'est pas présenté comme tel.

Niveau adaptatif : +1 après trois réussites du premier coup à la suite, −1 après deux échecs ou solutions affichées à la suite ; le problème suivant est le non-résolu le plus proche du niveau courant.

### Leçons

Onze leçons écrites pour le projet (`LessonCatalog.swift`). Chaque exercice marqué `checked` est contrôlé par `PuzzleForge verify-lessons` à profondeur 22 : le coup attendu doit être le premier choix du moteur ou à moins de 0,3 pion, et aucun coup refusé ne doit le valoir à moins d'un pion (ni mater aussi vite). Deux exercices de règles pures ne sont pas contrôlés, plusieurs coups y étant bons. Les tests unitaires vérifient en plus que tous les coups sont légaux et que les mats annoncés en sont.

### Statistiques

`DetailedStats` est calculé à la demande sur l'historique local : par couleur, cadence, adversaire, ouverture, et par semaine sur huit semaines. Les parties à deux sur le même appareil sont exclues. L'ouverture est reconnue par le plus long préfixe commun avec un répertoire de 53 lignes ; une partie non reconnue est rangée sous « Autre ouverture ». Les parties en ligne jouées sur un autre appareil n'apparaissent pas : il n'existe pas encore d'historique côté serveur.

## Engagement (phase 4)

### Amis, messages, défis

Côté serveur, `SocialService` porte les amitiés, la présence, les messages et les défis ; l'application les lit par interrogation périodique, comme le reste du multijoueur (pas de WebSocket sur l'hébergement mutualisé).

| Route | Rôle |
| --- | --- |
| `GET /users?q=` | Recherche de joueurs par début de pseudo |
| `GET /inbox` | Demandes reçues, messages non lus par ami, défis en attente, partie active |
| `GET /friends`, `POST /friends` | Liste (amis, demandes reçues et envoyées), envoi d'une demande |
| `POST /friends/{id}/accept`, `DELETE /friends/{id}` | Acceptation ; refus, annulation ou retrait |
| `GET /friends/{id}/messages`, `POST /friends/{id}/messages` | Conversation (la lecture marque les messages comme lus), envoi |
| `POST /friends/{id}/challenge` | Défi d'un ami à une cadence donnée |
| `GET /challenges/{id}`, `POST /challenges/{id}/accept`, `DELETE /challenges/{id}` | Suivi, acceptation, refus ou annulation |

- On ne peut écrire qu'à un ami et ne défier qu'un ami. Retirer un ami efface la conversation.
- Limites : 200 amis, 30 demandes par heure, messages de 1 à 500 caractères, 30 messages par minute, 100 derniers messages affichés.
- Présence : un compte est « en ligne » s'il a interrogé le serveur dans les 60 dernières secondes.
- Un défi vaut 5 minutes ; accepté, il crée une partie amicale (non classée) aux couleurs tirées au sort.

Dans l'application, `SocialModel` relève `/inbox` toutes les 8 secondes tant qu'un compte est connecté et que l'application est au premier plan. Il en tire la pastille de l'onglet Jouer, les bannières (nouveau message, nouvelle demande) et l'alerte « Défi reçu ». La conversation ouverte se relève toutes les 4 secondes. Quand l'application est fermée, seules les notifications distantes peuvent prévenir le joueur : voir « Notifications ».

### Tournois

`TournamentService` gère des tournois **toutes rondes** de 3 à 8 joueurs : chacun rencontre tous les autres une fois.

| Route | Rôle |
| --- | --- |
| `GET /tournaments`, `POST /tournaments` | Mes tournois et tournois ouverts ; création (nom, cadence, nombre maximal de joueurs) |
| `GET /tournaments/{id}` | État complet : inscrits, classement, rondes, identifiant de ma partie en cours |
| `POST /tournaments/{id}/join`, `/leave`, `/start` | Inscription, désinscription (annulation si c'est l'organisateur), lancement par l'organisateur |

- Appariements par la méthode du cercle. Avec un nombre impair de joueurs, un joueur est exempt à chaque ronde et marque 1 point.
- Victoire 1 point, nulle ½, défaite 0. Départage : Sonneborn-Berger (somme des points des adversaires battus, plus la moitié de ceux des adversaires contre qui la partie est nulle ; un exempt n'y compte pas).
- Une partie de tournoi n'est jamais annulée : sans premier coup au bout de 60 s, le joueur au trait perd par forfait ; un abandon, même avant le deuxième demi-coup, est une défaite. Un joueur encore pris par une autre partie au début d'une ronde perd la sienne par forfait sans qu'elle soit créée ; si les deux le sont, elle est notée 0-0 (aucun point).
- Les parties de tournoi ne sont pas classées et ne proposent pas de revanche.
- **Avancement paresseux** : il n'y a pas de tâche planifiée sur le serveur. La ronde suivante est créée lorsqu'un participant consulte le tournoi et que toutes les parties de la ronde sont finies. L'écran du tournoi se relève toutes les 4 secondes et ouvre de lui-même la partie du joueur.
- Pas de retrait en cours de tournoi : un joueur parti perd ses parties restantes par forfait.

### Succès et missions

La logique est dans `ChessCore/Engagement`, sans interface ni réseau :

- `PlayerRecord` est un relevé chiffré du joueur (parties, victoires, meilleure série, adversaire le plus fort battu, mat le plus rapide, parties en ligne, problèmes, leçons, analyses, jours complets, tournois). `Achievement.all` décrit les 19 succès, chacun avec une cible et une progression lue dans ce relevé.
- `DailyMissions.missions(forDay:)` donne trois missions (jouer, tactique, étude) choisies de façon déterministe selon le numéro du jour : deux appareils affichent les mêmes missions le même jour, sans serveur.
- `EngagementState` (enregistré dans `engagement.json`) garde les compteurs du jour, la série de jours complets et la liste des succès obtenus. Un succès obtenu le reste, même si l'historique est effacé ensuite.

`EngagementStore` reconstruit le relevé à partir de l'historique local et de la progression d'entraînement, et reçoit quatre événements : partie terminée, problème résolu, leçon terminée, analyse terminée. Les succès sont calculés sur l'appareil ; avec un compte, la progression réunie de tous ses appareils y contribue.

### Synchronisation de la progression

Avec un compte, problèmes, leçons, missions, succès et historique suivent le joueur d'un appareil à l'autre. `ProgressService` fusionne sous verrou ce qu'envoie chaque appareil (`POST /me/progress`, tables `progress` et `progress_games`) ; `SyncLedger` (`ChessCore/Sync`, `:core`) retient ce qui a déjà été échangé, et `ProgressSync` conduit l'échange dans chaque application. Toutes les fusions sont idempotentes : unions, compteurs par appareil, date la plus récente, suppression définitive. Règles, contrat et limites : `docs/SYNCHRONISATION.md`.

### Parties par correspondance

Une partie par correspondance est une partie ordinaire de `games` dont `initial_ms` porte le délai par coup et dont la catégorie est `correspondence` : `GameService` y applique le délai entier à chaque coup et ne la compte pas comme partie en cours, d'où plusieurs parties de front. `CorrespondenceService` gère les propositions (table `correspondence_proposals`) et la liste. Les applications l'affichent si `/inbox` contient `correspondence`. Règles, contrat et limites : `docs/CORRESPONDANCE.md`.

### Notifications

`ReminderScheduler` planifie un **rappel local** quotidien (19 h par défaut, heure réglable) par sept notifications à usage unique, une par jour à venir ; celle du jour est omise si les missions sont déjà faites. La planification est refaite à chaque ouverture de l'application : sans ouverture pendant sept jours, les rappels s'arrêtent. L'autorisation d'iOS n'est demandée que lorsque l'utilisateur active le rappel.

**Notifications distantes** (message, demande d'ami, défi, « à toi de jouer », application fermée) : écrites le 31/12/2026 ; reçues sur émulateur Android, jamais envoyées à un vrai iPhone faute de clé APNs. Côté serveur, les services métier déposent la notification dans `PushService::queue()` ; rien ne part avant la fin de la requête (`Kernel::deliverNotifications()`, appelé par `public/index.php` une fois la réponse rendue), donc une requête refusée n'envoie rien et un service lent ne fait pas attendre le joueur. `ApnsSender` (HTTP/2, jeton ES256) et `WebPushSender` (Web Push chiffré, clé VAPID ; UnifiedPush côté Android, sans Firebase) implémentent `PushSender` ; chacun reste fermé tant que ses réglages manquent, et `/health` l'annonce aux applications. Contrat complet : `docs/NOTIFICATIONS.md`.

### Blocage et signalement

`ModerationService`, tables `blocks` et `reports`. Routes : `GET /blocks`, `POST /blocks {userId}`, `DELETE /blocks/{id}`, `POST /reports {userId, reason, details?, gameId?}`.

- Un blocage vaut dans les deux sens : le joueur disparaît de la recherche, la demande d'ami est refusée (409 pour celui qui a bloqué, 404 « introuvable » pour celui qui est bloqué, afin de ne pas révéler le blocage), l'appariement classé saute la paire, l'invitation par code est refusée (403). Bloquer rompt l'amitié : conversation et défis en attente sont effacés. Messages et défis exigent déjà d'être amis.
- Non couvert : deux joueurs qui se sont bloqués peuvent être opposés dans un tournoi ; une partie déjà commencée continue.
- Signalement : motifs `cheating`, `insults`, `username`, `other` ; précision de 500 caractères au plus ; `gameId` accepté seulement si la partie a opposé les deux joueurs ; 5 signalements par heure. Pour `insults`, les 20 derniers messages reçus du joueur signalé sont copiés dans le signalement, car le blocage qui suit souvent efface la conversation. L'application envoie donc le signalement avant le blocage.
- Modération : manuelle. `php bin/reports.php` liste les signalements ouverts, `php bin/reports.php close <id>` en clôt un. Aucun filtre automatique, aucune sanction, aucun écran d'administration.
- La suppression d'un compte efface ses blocages et les signalements qui le concernent, dans les deux sens.

## Coach (phase 5)

Logique dans `ChessCore/Coach` (pure, testée), état et textes dans `ChessArena/Coach/CoachStore.swift`, écrans dans `ChessArena/Screens/Coach`. Tout se calcule sur l'appareil à partir des analyses Stockfish déjà en cache : pas de serveur, pas de modèle de langage, aucun texte ni variante inventés. Chaque phrase du coach est un gabarit rempli par un décompte.

### Données

- Parties retenues : les 10 dernières parties terminées d'au moins 20 demi-coups, hors parties locales à deux joueurs. Une partie n'entre dans le diagnostic qu'une fois analysée (profondeur 12) ; l'écran propose de les analyser en série.
- Par coup du joueur : perte d'espérance de gain (même échelle que l'analyse de la phase 3), mention, phase, temps de réflexion, et quatre indicateurs relevés uniquement sur les coups classés au moins « erreur » : pièce laissée en prise (le premier choix adverse la capture avec gain de matériel), prise gagnante manquée, mat forcé manqué, échec immédiat sur un roi resté au centre.
- Phases : ouverture = demi-coups 0 à 19 ; finale = au plus 13 points de pièces (hors pions) par camp à partir du 12e demi-coup ; milieu de partie sinon.
- Temps de réflexion : `SavedGame.moveTimes`, enregistré par `GameSession` (temps en arrière-plan exclu, coups annulés retirés) et `OnlineGameSession` (écart entre deux états reçus du serveur, donc délai du réseau compris ; absent si la partie est rejointe en cours ou si plusieurs coups arrivent d'un bloc). Les parties antérieures n'en ont pas.

### Faiblesses

Aucune n'est annoncée en dessous de 3 parties analysées. Seuils (`CoachReport`) :

| Faiblesse | Condition |
|---|---|
| Pièces en prise | au moins 2 cas, et au moins 1 pour 2 parties |
| Tactiques manquées | au moins 2 prises ou mats manqués, et au moins 1 pour 2 parties |
| Roi au centre | pas de roque au 12e coup dans au moins 2 parties et la moitié des parties assez longues |
| Positions gagnantes gâchées | au moins 2 parties non gagnées après une espérance de gain d'au moins 90 %, et 40 % de ces parties |
| Ouverture, milieu, finale | phase d'au moins 15 coups dont la perte moyenne atteint 3 % et 1,4 fois la moyenne générale |
| Finales de pions | au moins 6 coups, 2 erreurs et 5 % de perte moyenne |
| Erreurs précipitées | au moins 3 erreurs jouées en moins de 3 s, et la moitié des erreurs chronométrées |
| Temps en ouverture | en moyenne 30 % de la pendule dépensés dans les dix premiers coups, sur au moins 2 parties à pendule |

Les faiblesses sont classées par gravité (0 à 1) ; l'écran montre les trois premières avec leurs exemples, qui ouvrent la relecture au coup concerné.

### Séance du jour

`TrainingPlan` : toujours 12 minutes (dans la fourchette de 10 à 15 demandée). Jusqu'à 4 erreurs du joueur à rejouer (1 minute chacune, celles de la faiblesse principale d'abord, jamais revues d'abord), une leçon de 5 minutes choisie selon la faiblesse parmi celles qui ne sont pas terminées, puis des problèmes du thème lié (au moins 3) pour compléter. Sans faiblesse établie, le programme est un entraînement général et l'écran le dit. La séance est figée pour la journée dès qu'elle est entamée ; avancement dans `coach.json`.

Rejouer une erreur : la position avant le coup fautif, le coup joué et la chute d'évaluation sont montrés ; seul le premier choix de Stockfish est accepté, ce que l'écran précise. La variante affichée est celle que le moteur a calculée lors de l'analyse, convertie en notation française.

### Limites

- Échantillon petit : dix parties au plus. Les constats sont des indications, et l'écran le rappelle.
- Les indicateurs s'appuient sur le seul premier choix du moteur à profondeur 12 ; une pièce « en prise » défendue tactiquement à plus grande profondeur peut être comptée à tort.
- Pas d'explication en langage naturel au-delà des gabarits ; pas de suivi de l'évolution des faiblesses dans le temps.

## Licences

Stockfish est sous GPL-3.0. Lier Stockfish dans l'application impose de distribuer l'application sous GPL-3.0 avec ses sources. Des applications GPL existent sur l'App Store, mais la compatibilité entre la GPL et les conditions de l'App Store est débattue. Options avant publication :

1. publier ChessArena en open source sous GPL-3.0 ;
2. déporter Stockfish sur un serveur (perte du jeu hors connexion contre l'ordinateur) — la GPL ne s'applique alors qu'au service moteur ;
3. remplacer Stockfish par un moteur sous licence permissive (plus faible).

La décision appartient au porteur du projet ; rien n'est publié en phase 1.
