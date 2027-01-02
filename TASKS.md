# Tâches ChessArena

Mis à jour le 02/01/2027. Légende : ✅ fait et vérifié · 🟡 fait, vérification partielle · ⬜ à faire.

## Phase 1 — MVP jouable

### Socle
- ✅ Projet Xcode natif iOS (SwiftUI, Swift 6, iOS 17+), paquets locaux `ChessCore` et `StockfishKit`
- ✅ Design system : thème sombre (défaut) et clair, émeraude / or, cartes, boutons, typographie
- ✅ Navigation à cinq onglets : Accueil, Jouer, Apprendre, Classement, Profil
- ⬜ Icône de l'application (emplacement prêt dans `Assets.xcassets`, image à dessiner)
- ✅ Catalogue de chaînes `ChessArena/Localizable.xcstrings` : 659 textes extraits du code, français en langue source (`Tools/Localization/sync.sh` le remet à jour après une compilation)
- ⬜ Traduction anglaise : les 658 textes du catalogue sont traduits (`Tools/Localization/en.json`, paramètres contrôlés) mais **non activés**. Essai du 28/12/2026 sur simulateur en anglais : les écrans passent en anglais, mais les sous-titres construits comme chaînes simples, le contenu des leçons et des problèmes (`ChessCore`) et les messages d'erreur du serveur restent en français. Activer avant d'avoir traité ces trois points donnerait une interface mêlée ; `Tools/Localization/merge.py en` l'injecte le moment venu

### Règles (ChessCore) — tests unitaires : 38 (57 avec la phase 3, 70 avec la phase 4, 89 avec la phase 5)
- ✅ Déplacements, roque, prise en passant, promotion (perft sur 6 positions de référence)
- ✅ Échec, mat, pat, matériel insuffisant
- ✅ Triple répétition et 50 coups (réclamables), quintuple répétition et 75 coups (automatiques)
- ✅ Fins au temps, abandon, nulle par accord
- ✅ FEN, SAN, PGN (export et relecture)
- ✅ Pendule avec incrément

### Échiquier — vérifié au simulateur
- ✅ Glisser-déposer et toucher-toucher
- ✅ Coups possibles, dernier coup, menaces, flèche d'indice
- ✅ Choix de la pièce de promotion (sous-promotion testée)
- ✅ Pièces capturées et avantage matériel
- ✅ Coordonnées, retournement automatique
- ✅ Historique des coups en notation française, navigation dans les coups
- ✅ 4 thèmes d'échiquier, 3 jeux de pièces (2 originaux vectoriels + glyphes Unicode)
- ✅ Mise en évidence du roi en échec, roque, prise en passant, promotion et sous-promotion : observés à l'écran dans la leçon des coups spéciaux
- ✅ Prémouvements contre l'ordinateur : trois coups préparés contre Nyx, joués 0,01 à 0,02 s après la réponse (temps enregistrés dans la partie)
- 🟡 Sons (synthétisés) : lecture déclenchée sans erreur, non écoutés
- 🟡 Retours haptiques : invérifiables sur simulateur, à tester sur un iPhone

### Jeu contre l'ordinateur — vérifié au simulateur
- ✅ Stockfish 17.1 embarqué, hors connexion (tests moteur : 6/6)
- ✅ 10 adversaires originaux (nom, avatar, niveau, personnalité, style, messages)
- ✅ Choix de la couleur, cadences prédéfinies, sans pendule
- ✅ Aides : indice, annulation, menaces, explication chiffrée des erreurs
- ✅ Abandon, défaite au temps
- ✅ Cadence personnalisée (partie 19+6 lancée, incrément de 6 s constaté) et proposition de nulle à l'ordinateur (refus affiché) : testées à l'écran
- 🟡 Force réelle des 10 niveaux : réglages progressifs, Elo affichés non étalonnés par des matchs

### Partie locale — vérifiée au simulateur
- ✅ Deux joueurs, noms, cadence, retournement automatique optionnel
- ✅ Mat, nulle par accord, pendule Fischer

### Accueil, historique, profil — vérifiés au simulateur
- ✅ « Jouer maintenant » en un geste (reprend le dernier réglage)
- ✅ Reprise de la partie en cours après fermeture de l'application
- ✅ Dernières parties, progression hebdomadaire, série de victoires
- ✅ Relecture coup par coup, export PGN (feuille de partage)
- ✅ Profil : pseudo, avatar, statistiques locales, réglages persistants
- ✅ Apprendre : écran d'attente en phase 1, remplacé par le contenu de la phase 3

### Documentation
- ✅ README, ROADMAP, TASKS, docs/ARCHITECTURE.md

## Phase 2 — Multijoueur

### Serveur (`server/`) — tests : 37/37 sur SQLite et sur MariaDB 11.4
- ✅ API PHP 8.2 sans dépendance, schéma commun SQLite / MariaDB, migration relançable sans Composer
- ✅ Règles complètes côté serveur (perft sur les positions de référence)
- ✅ Pendule côté serveur avec incrément, chute du drapeau, annulation sans premier coup
- ✅ Comptes : inscription, connexion, déconnexion, profil, suppression ; limitation de débit
- ✅ Appariement classé par cadence et par classement
- ✅ Invitations par code (parties amicales), choix de la couleur
- ✅ Nulle proposée / acceptée / refusée, abandon, revanche avec inversion des couleurs
- ✅ Glicko-2 par cadence (vérifié sur l'exemple de l'article de Glickman), classement général
- ✅ Temps réel par interrogation longue, repli en interrogation courte
- ✅ Déploiement sur o2switch, le 28/12/2026 : `https://chessarena.matthieu-lebihan.fr` → `~/sites/chessarena-server/public`, certificat Let's Encrypt, PHP 8.4.29, MariaDB 11.4.14, base `<compte>_chessarena`, `.env` en 600 (mot de passe tiré au hasard sur le serveur, jamais affiché). `migrate.php` puis `check.php` : installation prête, 18 tables. `smoke.php` depuis le Mac : 13/13. Fichiers hors `public/` injoignables (`/.env` 403, `/schema.sql` 404)
- ⬜ E-mails fermés sur le serveur installé (`MAIL_TRANSPORT=none`) : il faut créer une adresse d'expédition dans cPanel, puis passer à `MAIL_TRANSPORT=mail` et `MAIL_FROM`
- ✅ Mot de passe oublié et vérification de l'adresse par code à 6 chiffres envoyé par e-mail (15 min, 5 essais, demandes limitées par compte, adresse et IP ; sessions révoquées au changement de mot de passe). Essayé sur simulateur avec le serveur local le 28/12/2026 : mauvais code refusé, bon code accepté, « Adresse vérifiée » affichée ; mot de passe changé depuis « Mot de passe oublié ? » puis connexion par l'API avec le nouveau
- ✅ Envoi par `mail()` essayé le 31/12/2026 en local avec un faux `sendmail` : messages bien formés (expéditeur, objet, accents), code d'inscription puis code de mot de passe oublié acceptés. SPF, DKIM et DMARC de `matthieu-lebihan.fr` publiés. Marche à suivre : `docs/DEPLOIEMENT-O2SWITCH.md`, « Ouvrir les e-mails »
- ⬜ Remise réelle des e-mails par `mail()` chez o2switch : non essayée (en local les messages sont écrits dans `server/var/mail/`). Sans `MAIL_TRANSPORT=mail` et `MAIL_FROM`, les deux fonctions sont fermées et l'application le dit
- ⬜ Purge périodique des jetons et invitations expirés (tâche cron)

### Application — vérifié au simulateur contre le serveur local, second joueur piloté par l'API
- ✅ Création de compte, connexion, message d'erreur d'identifiants, session conservée au relancement
- ✅ Déconnexion, suppression de compte (mot de passe erroné refusé, puis suppression effective)
- ✅ Recherche d'adversaire classée, annulation de la recherche
- ✅ Partie en ligne : coups dans les deux sens, pendules et incrément, échiquier retourné avec les Noirs
- ✅ Mat, abandon de l'adversaire, nulle par accord (proposée et reçue), partie annulée
- ✅ Variation de classement affichée en fin de partie ; aucune variation en partie amicale
- ✅ Revanche
- ✅ Coupure du serveur en cours de partie : bandeau « Connexion perdue », coup conservé puis transmis au retour
- ✅ Reprise de la partie en cours depuis l'accueil
- ✅ Invitation : création du code depuis l'application, acceptation par lien `chessarena://invite/CODE`
- ✅ Classement par cadence avec son propre rang, classements provisoires marqués « ? »
- ✅ Profil en ligne : classements par cadence, avatar synchronisé
- ✅ Parties en ligne dans l'historique local, relecture
- ✅ Thème clair sur l'onglet Jouer
- ✅ Saisie manuelle d'un code (« J'ai un code ») : code saisi en minuscules accepté, invitation affichée avec cadence et couleur
- ✅ Bouton « Partager le lien » : la feuille de partage système s'ouvre avec le lien chessarena://invite/CODE ; ce lien ouvre bien l'invitation dans l'app
- ✅ Prémouvement en ligne (joué seul dès le coup adverse) et défaite au temps (panneau « Défaite · Au temps ») : vus à l'écran sur une partie amicale 1+0
- ✅ Thème clair des écrans de partie en ligne, du classement, du compte, des amis et des tournois : relus un à un, lisibles
- ⬜ Essai à deux appareils réels sur Internet (latence réelle, bullet)
- ✅ Connexion avec Google (28/12/2026) : développée côté serveur (`POST /auth/google`, table `user_identities`, vérification RS256 sans bibliothèque) et côté application (bouton « Continuer avec Google », suppression de compte sans mot de passe pour ces comptes). 9 tests automatiques, serveur mis à jour chez o2switch (19 tables, `smoke.php` 13/13). **Fermée et jamais essayée avec Google** : il manque l'ID client OAuth iOS à créer dans Google Cloud (`CHESSARENA_GOOGLE_CLIENT_ID` et `GOOGLE_CLIENT_IDS`)
  - 28/12/2026 (suite) : projet Google Cloud « ChessArena » créé (écran de consentement externe, mode Test, un utilisateur de test), ID client iOS créé et renseigné (application + `.env` o2switch). Vérifié : `/health` → `google: true`, bouton affiché sur simulateur, annulation sans erreur, Google accepte l'ID et l'adresse de retour. Application réinstallée sur l'iPhone ; connexion complète confirmée sur l'iPhone par le titulaire du compte le 28/12/2026.
- ✅ Sign in with Apple : développé depuis (voir plus bas). Notifications push : voir « Notifications distantes (31/12/2026) » en fin de fichier

## Phase 3 — Progression

### Logique (ChessCore/Training) — tests unitaires : 57/57 pour le paquet
- ✅ Lignes d'entraînement (coup attendu, réponse adverse, variantes acceptées, tout coup matant accepté au dernier coup)
- ✅ Bilan d'analyse : score attendu, mentions, perte moyenne en centipions, coups clés
- ✅ Répertoire de 53 ouvertures nommées en français, reconnaissance par plus long préfixe
- ✅ Progression : problèmes résolus, niveau adaptatif 1 à 5, leçons terminées
- ✅ Validation de chaque problème et de chaque exercice de leçon (coups légaux, mat réel quand il est annoncé)

### Contenu
- ✅ 160 problèmes générés par `Tools/PuzzleForge` (30 mats en 1, 45 en 2, 20 en 3, 65 gains décisifs), unicité de la solution confirmée à profondeur 18
- ✅ 11 leçons originales en français ; exercices contrôlés par `PuzzleForge verify-lessons` (profondeur 22) : tous confirmés
- 🟡 Deux exercices de règles (capture simple de la tour, promotion) ont plusieurs bons coups : marqués non contrôlés par le moteur, un seul coup est accepté

### Application — vérifié au simulateur
- ✅ Onglet Apprendre : accès aux problèmes, à l'analyse, aux statistiques, liste des leçons avec avancement
- ✅ Problèmes : coup faux refusé, indice, solution fléchée, réponse de l'adversaire, compteur, filtre par thème
- ✅ Leçons : étapes d'explication avec flèches, exercice de roque, exercice de capture, écran de fin, coche et compteur « 1 / 6 »
- ✅ Analyse : lancement, courbe, carte du coup avec la préférence et la variante de Stockfish, bilan, coups clés
- ✅ Toucher un coup clé ou la courbe déplace l'échiquier ; analyse rechargée depuis le cache au relancement
- ✅ Statistiques : filtre Toutes / Ordinateur / En ligne, synthèse, graphique hebdomadaire, par couleur, cadence, ouverture, adversaire ; accès depuis Profil et Apprendre
- ✅ Bouton « Arrêter l'analyse » : arrêt à la position 6 sur 57, retour à « Analyser la partie », aucune analyse partielle enregistrée
- ✅ Exercices de prise en passant et de promotion joués à l'écran ; niveau des problèmes : montée au niveau 2 après trois réussites du premier coup, retour au niveau 1 après deux solutions révélées
- ✅ Thème clair des nouveaux écrans (problèmes, statistiques, coach) : relu, lisible
- 🟡 Analyse d'une longue partie (durée, batterie) : non mesurée sur appareil
- ✅ Évolution du classement en ligne dans les statistiques : courbe par cadence relue dans les parties classées (`GET /me/ratings/history`), lecture d'un point au toucher, état vide par cadence. Essayé sur simulateur le 28/12/2026 après 7 parties classées jouées entre comptes d'essai
- ⬜ Étalonnage du niveau des problèmes sur des joueurs réels

## Phase 4 — Engagement

### Logique (ChessCore/Engagement) — tests unitaires : 70/70 pour le paquet
- ✅ 19 succès (jeu, en ligne, entraînement) calculés à partir d'un relevé du joueur, avec progression
- ✅ Trois missions par jour (jouer, tactique, étude), tirées de façon déterministe selon le jour
- ✅ État du jour : compteurs, changement de jour, série de jours complets, succès déjà obtenus conservés

### Serveur — tests : 69/69 sur SQLite (60/60 sur MariaDB 11.4 avant la connexion Google, non relancé depuis ; la version installée chez o2switch tourne sur MariaDB 11.4.14 et passe `smoke.php`) (51/51 sur MySQL 9.1 avant l'ajout des e-mails, non relancé depuis)
- ✅ Amis : recherche, demande, acceptation, refus, retrait (efface la conversation), plafond de 200 amis, 30 demandes par heure
- ✅ Présence : en ligne si le compte a interrogé le serveur dans les 60 dernières secondes
- ✅ Messages entre amis : 1 à 500 caractères, 30 par minute, 100 derniers messages, marqués lus à la lecture
- ✅ Défis entre amis : cadence au choix, valables 5 minutes, partie amicale aux couleurs tirées au sort
- ✅ Boîte de réception `GET /inbox` : demandes, messages non lus, défis, partie active
- ✅ Tournois toutes rondes : création, inscription, désinscription, lancement à partir de 3 joueurs, exempt à 1 point, forfait, Sonneborn-Berger, pas de revanche
- ✅ Suite de la phase 4 relancée sur MariaDB 11.4 le 28/12/2026 (51/51)

### Application — vérifié au simulateur contre le serveur local, autres joueurs pilotés par l'API
- ✅ Amis : demande reçue (pastille sur l'onglet et sur le bouton), acceptation, recherche et envoi d'une demande, présence, retrait avec confirmation
- ✅ Messagerie : bannière à la réception, ouverture de la conversation en touchant la bannière, envoi, accusé « Lu », pastille de non-lus remise à zéro
- ✅ Défi envoyé (attente puis ouverture de la partie à l'acceptation) et défi reçu (alerte Accepter / Refuser, partie jouée jusqu'à l'abandon adverse)
- ✅ Tournoi rejoint : inscription, ouverture automatique de ma partie, victoire, nulle par accord, classement final et départage
- ✅ Tournoi créé depuis l'application : création, lancement à 3 joueurs, défaite par forfait faute de premier coup
- ✅ Fin de partie de tournoi : pas de bouton de revanche, texte d'explication
- ✅ Missions du jour : progression après une victoire et après une analyse ; bannière et écran des succès (8 sur 19 obtenus pendant l'essai)
- ✅ Rappel quotidien : l'interrupteur déclenche bien la demande d'autorisation d'iOS
- 🟡 Rappel quotidien après autorisation (heure, planification, notification reçue) : non vérifié, l'autorisation revient à l'utilisateur
- ✅ Défi reçu refusé, annulé par l'expéditeur ou expiré pendant l'alerte ; défi envoyé refusé, annulé ou expiré : joués à l'écran
- ✅ Mission « problèmes » : jouée à l'écran (2 / 2 du premier coup, mission cochée sur l'accueil)
- ✅ Succès d'entraînement : « Œil tactique » affiché à l'écran au dixième problème résolu
- ✅ Tournoi à 4 joueurs joué à l'écran sur trois rondes (inscription, ouverture des parties, victoire par forfait, classement final avec départage) ; un second tournoi a servi à vérifier le passage à la ronde suivante
- ✅ Thème clair : Apprendre, Coach, Amis regardés au simulateur
- ✅ Blocage : depuis la conversation (via le signalement) et par appui long dans la liste d'amis ; l'ami disparaît, « Joueurs bloqués » le liste, déblocage
- ✅ Signalement depuis la conversation : motif, envoi, signalement lu côté serveur avec les messages joints (`php bin/reports.php`)
- ✅ Signalement depuis la fin d'une partie en ligne : joué à l'écran, signalement enregistré avec l'identifiant de la partie, blocage effectif
- ✅ Écran de confirmation du signalement dans la conversation : revu après correction, le message signalé est joint comme preuve
- ✅ Correction : la revanche est refusée entre deux joueurs dont l'un a bloqué l'autre (serveur : 403 ; application : bouton masqué après un blocage), couverte par un test
- ✅ Ajout : à la fin d'une partie de tournoi, si la ronde suivante a déjà commencé, le panneau de résultat l'annonce et propose « Jouer la ronde suivante »
- 🟡 Limite connue : le forfait au premier coup d'une partie de tournoi n'est constaté que lorsqu'un joueur consulte la partie ou sa boîte de réception
- ⬜ Modération : lecture manuelle des signalements seulement, ni filtre automatique ni sanction
- 🟡 Notifications distantes : écrites le 31/12/2026, pas en service (voir la section en fin de fichier)

Corrigé pendant la vérification :
- La relecture d'une partie ouverte depuis l'historique se refermait aussitôt : lien direct au lieu d'un lien par valeur
- La partie de la ronde suivante ne s'ouvrait pas seule si le panneau de fin de la précédente était encore affiché
- En tournoi, l'écran annonçait une « annulation » là où le serveur applique un forfait ou un abandon

## Phase 5 — Intelligence artificielle

### Logique (ChessCore/Coach) — tests unitaires : 89/89 pour le paquet
- ✅ Phase de jeu d'une position, relevé par coup (perte d'espérance, pièce en prise, prise ou mat manqué, roi exposé, temps)
- ✅ Diagnostic : dix faiblesses, chacune avec seuil, décompte, gravité et exemples ; rien en dessous de trois parties
- ✅ Séance du jour : 12 minutes, erreurs à rejouer, leçon et problèmes choisis selon la faiblesse, programme général sinon

### Application — vérifié au simulateur
- ✅ Temps de réflexion par coup enregistré (ordinateur, local, en ligne) : code relu et compilé, **non contrôlé sur une partie réellement jouée**
- ✅ Carte « Coach personnel » sur Accueil et Apprendre, avec l'avancement de la séance
- ✅ Message d'attente tant qu'il manque des parties analysées ; analyse groupée des parties récentes (4 parties en moins de 45 s)
- ✅ Diagnostic affiché : ouverture, coups précipités, roi au centre ; pertes par phase ; renvoi d'un exemple vers la relecture au bon coup
- ✅ Rejouer ses erreurs : mauvais coup refusé, indice, solution avec flèche et variante de Stockfish, coup trouvé du premier coup, reprise à 2 / 4 après fermeture, écran de fin
- ✅ Étape « problèmes » : 3 problèmes du thème, compteur, écran de fin ; étapes cochées à 4 / 4 et 3 / 3
- ✅ Étape « leçon » du coach : leçon jouée jusqu'au bout à l'écran, étape cochée (bouton de fin renommé « Retour »)
- ✅ Arrêt de l'analyse groupée, changement de séance au jour suivant (une séance entamée n'est plus bloquée d'un jour sur l'autre), effet d'un effacement de l'historique (le coach se recalcule aussitôt) : essayés, deux défauts corrigés
- ✅ Faiblesses liées au temps contrôlées sur une partie réelle contre Nyx : l'erreur jouée en 13,8 s s'ajoute aux erreurs chronométrées (36) sans s'ajouter aux erreurs précipitées (35)
- ✅ Séance du coach menée à son terme : message « Séance terminée. Une nouvelle séance t'attend demain. »
- ✅ Correction : un coup coûteux joué dans une partie déjà décidée n'est plus décrit comme « presque aussi fort » que le meilleur ; le retour indique la perte en pions et « Partie déjà décidée »

Corrigé pendant la vérification :
- La liste des erreurs à rejouer se réordonnait dès qu'une erreur était revue : l'écran sautait à une autre position
- Une séance reprise reproposait quatre erreurs au lieu des seules restantes

## Préparation de l'App Store (28/12/2026)

- ✅ « Se connecter avec Apple » : `POST /auth/apple`, table `apple_tokens`, révocation à la suppression du compte, bouton dans l'écran de compte — 8 tests serveur ; application compilée. 🟡 Jamais essayé contre les serveurs d'Apple
- ✅ Vérificateur de jetons commun à Google et Apple (`OidcIdTokenVerifier`)
- ✅ Icône 1024 px (`Tools/AppIcon/make-icon.swift`), version 1.0.0, iPhone seulement, manifeste de confidentialité, déclaration de chiffrement, capacité « Sign in with Apple »
- ✅ Pages publiques de confidentialité et d'assistance servies par le serveur (3 tests ; essayées sur un serveur local : 200 une fois configurées, 503 sinon), liens dans Profil → À propos
- ✅ Fichier `LICENSE` (GPL-3.0)
- ✅ Compilation Release pour iPhone sans signature : réussie, paquet inspecté (version, icône, manifeste, arm64)
- ✅ Cinq captures 1320 × 2868 dans `docs/app-store/captures/` (données d'essai)
- ✅ Fiche, questionnaires et étapes : `docs/APP-STORE.md`
- ✅ Serveur : 80 tests / 1215 assertions sur SQLite (non relancés sur MariaDB) ; archive `dist/chessarena-server.zip` reconstruite (51 fichiers)
- ✅ Identifiant de bundle changé en `fr.matthieu-lebihan.echecs` (projet, trousseau, journal, schéma d'invitation) ; compilé pour le simulateur. L'iPhone garde l'ancienne version sous l'ancien identifiant
- ✅ ID client Google : « ID du bundle » passé à `fr.matthieu-lebihan.echecs` (28/12/2026, relu après rechargement). 🟡 Connexion Google non réessayée avec la nouvelle application
- ✅ Nom « Cavalier Émeraude » reporté dans l'application, les e-mails, les pages publiques et la fiche ; vu au simulateur (titre de l'accueil, nom sous l'icône) ; capture d'accueil refaite ; 80 tests serveur verts. Le projet et le code gardent le nom interne ChessArena
- ✅ Écran de consentement Google : nom « Cavalier Émeraude » (relu après rechargement)
- ⬜ Décisions du titulaire : dépôt public du code source, éditeur et adresse de contact
- ✅ Serveur d'o2switch mis à jour le 28/12/2026 : archive vérifiée par son empreinte, migration passée, `APPLE_CLIENT_IDS=fr.matthieu-lebihan.echecs` ; `/health` annonce `apple: true`, un faux jeton est refusé (401), `smoke.php` passe en entier. Copie de l'ancienne version dans `~/sites/chessarena-server.avant-apple`. Pages publiques fermées (503) faute d'éditeur et de contact
- ⬜ Clé « Sign in with Apple » (.p8) créée et déposée par le titulaire
- ✅ Identifiant `fr.matthieu-lebihan.echecs` enregistré dans le compte Apple par la signature automatique, avec « Sign in with Apple » ; version 1.0.0 installée et lancée sur l'iPhone le 28/12/2026 (profil valable jusqu'au 28/12/2027). L'ancienne « ChessArena » 0.2.0 est encore sur le téléphone
- ⬜ Essai réel sur iPhone : connexion Google avec la nouvelle version ; connexion Apple (après mise à jour du serveur)
- ✅ Écran de consentement Google publié le 29/12/2026 (état « En production ») ; branding complété : page d'accueil, règles de confidentialité, domaine autorisé `matthieu-lebihan.fr`
- ⬜ Fiche App Store Connect, compte de démonstration, archive signée, TestFlight, soumission
- ✅ Bouton « Continuer avec Apple » vu au simulateur contre un serveur local qui annonce `apple: true` (non touché : la connexion réelle reste à essayer)
- ⬜ Écrans en ligne non capturés

## Points ouverts
- 🟡 Licence : fichier `LICENSE` GPL-3.0 ajouté ; reste à publier le code source (voir `docs/APP-STORE.md`)
- ✅ `CHESSARENA_API_BASE_URL` = `https://chessarena.matthieu-lebihan.fr` (Debug et Release) ; vérifié sur le simulateur : l'application lit l'état du serveur installé
- ⬜ Essai sur iPhone physique (haptique, sons, performances de Stockfish, taille de l'app ≈ 80 Mo)
- ⬜ Étalonner les niveaux par des matchs entre niveaux
- ✅ Suite du serveur relancée le 28/12/2026 sur MariaDB 11.4 (image Docker déjà présente) et sur MySQL 9.1 : 51/51 sur chacune, refus de revanche entre joueurs bloqués compris
- ✅ Préparation du déploiement (28/12/2026) : `bin/package.sh` (archive de 38 fichiers, sans tests ni `.env`), `bin/check.php`, `bin/smoke.php`, `.htaccess` de protection. Répétition faite : archive extraite, base MySQL vide, migration lancée deux fois, `check.php` « Installation prête », `smoke.php` 13 contrôles sur 13 ; `check.php` signale bien un `.env` absent et des tables manquantes
- ✅ Archive installée sur MariaDB 11.4 et servie par Apache 2.4 avec PHP en CGI : `check.php` prêt, `smoke.php` 13/13 (l'en-tête `Authorization` arrive bien par la règle du `.htaccess`), fichiers sensibles en 403 même avec une racine mal réglée, `.well-known` servi
- ✅ Archive reconstruite le 28/12/2026 avec les e-mails et réinstallée sur MariaDB 11.4 : `migrate.php`, `check.php` (18 tables, alerte sur l'adresse d'exemple de `MAIL_FROM`), `smoke.php` 13/13 sans aucun envoi vers les comptes d'essai
- ✅ Voie sans terminal : import direct de `schema.sql` dans MariaDB 11.4, 16 tables et 33 index comme par `migrate.php`, réimport sans erreur
- 🟡 Constaté chez o2switch le 28/12/2026 : PHP 8.4.29 et MariaDB 11.4.14, interrogation longue de 20 s acceptée, pare-feu qui répond 429 aux requêtes sans `User-Agent` (l'application en envoie un ; `smoke.php` corrigé). Non vérifié, y compris après installation pour ce qui suit : le serveur web propre à o2switch, PHP 8.2 ou 8.3 (seul PHP 8.4 a tourné ici), le plafond de processus PHP simultanés face à l'interrogation longue (non publié par o2switch)
- ✅ Version *Release* compilée avec une adresse de serveur factice : la valeur de `CHESSARENA_API_BASE_URL` arrive bien dans l'application
- ⬜ Clé APNs pour les notifications distantes (le compte Apple Developer existe ; la clé reste à créer par l'éditeur)
- ⬜ Avant publication sur l'App Store : procédure de traitement des signalements (qui les lit, sous quel délai, quelles sanctions) et adresse de contact

### Envoi à App Store Connect (28/12/2026)

- ✅ Archive Release signée, re-signée pour la distribution et envoyée : version 1.0.0 (build 1), « Upload succeeded » ; en cours de traitement chez Apple au moment de l'écriture
- ✅ Fiche créée dans App Store Connect : « Cavalier Émeraude », iOS, français, `fr.matthieu-lebihan.echecs`, UGS `cavalier-emeraude-ios`, identifiant Apple 6853276997
- ✅ Textes enregistrés : sous-titre, texte promotionnel, description, mots-clés, URL d'assistance, version 1.0.0 ; catégorie Jeux › Jeux de société et Stratégie
- ✅ Cinq captures déposées au format 6,3" (1206 × 2622), réduites depuis les captures 6,9" : `docs/app-store/captures-6.3/`
- ✅ Déclarations enregistrées avec l'accord de l'éditeur : aucun contenu tiers ; questionnaire d'âge (messagerie et contenu d'utilisateurs : oui ; « Concours » : fréquent, à cause des classements et tournois ; le reste : aucun) → Apple calcule **13+** ; prix gratuit, 175 pays
- ✅ Confidentialité de l'app saisie : adresse e-mail, identifiant utilisateur, contenu de jeu, autre contenu utilisateur — fonctionnalité de l'app, liés à l'identité, sans suivi
- ✅ Réponses de confidentialité publiées le 28/12/2026, avec l'accord de l'éditeur
- ✅ Build 1 (1.0.0) traité par Apple et rattaché à la version
- ✅ Copyright enregistré, repris de la fiche Klubby à la demande de l'éditeur
- ✅ Pages publiques ouvertes sur o2switch le 28/12/2026 (`LEGAL_PUBLISHER`, `LEGAL_CONTACT_EMAIL` comme pour Klubby) : `/confidentialite.html` et `/assistance.html` répondent 200 avec l'éditeur et l'adresse de contact ; `.env` et sa copie `.env.avant-legal` répondent 403 ; test de fumée complet au vert
- ✅ URL de la politique de confidentialité enregistrée dans App Store Connect
- ✅ Coordonnées de contact pour la vérification enregistrées, reprises de la fiche Klubby à la demande de l'éditeur
- ✅ Code source publié le 28/12/2026 : https://github.com/matbihan/cavalier-emeraude (public, iOS + Android + serveur, GPL-3.0) ; adresse affichée sur `/assistance.html` (`LEGAL_SOURCE_URL`)
- ✅ Remarques pour la vérification saisies (en anglais : fonctionnement sans compte, signalement et blocage, suppression de compte, licence et dépôt)
- ✅ Compte de démonstration créé et saisi par l'éditeur (connexion par adresse e-mail)
- ✅ Chine continentale retirée de la disponibilité le 29/12/2026 (évaluation de sécurité et déclaration AIGC exigées, non fournies) : 174 pays
- ✅ Version 1.0.0 (build 1) envoyée pour vérification le 29/12/2026 à 11 h 07 : état « En attente de vérification »

## Version Android (28/12/2026)

Dossier `android/`. Légende : [x] fait et vérifié sur émulateur (Pixel 6, Android 15), [~] écrit et couvert par des tests unitaires mais pas essayé à la main, [ ] à faire.

Socle
- [x] Projet Gradle à huit modules, `strings.xml` en français pour tous les textes, identifiant `fr.matthieu_lebihan.echecs`
- [x] Relecture des textes en dur : en-têtes PGN du jeu local, textes des leçons et noms d'ouvertures passés en ressources (essai avec une traduction provisoire)
- [x] Port de ChessCore en Kotlin : 93 tests (les 89 d'origine, perft compris, et 4 de compatibilité JSON)
- [x] Stockfish 17.1 compilé par le NDK depuis les sources iOS inchangées (6 tests sur émulateur)
- [x] Client de l'API avec `User-Agent` et interrogation longue (14 tests)
- [x] Icône (cavalier émeraude sur fond nuit), thèmes sombre et clair, pièces Arena, Duo et Glyphes, sons synthétisés
- [x] Écran « Licences et crédits » (Stockfish, GPL-3.0, créations originales, bibliothèques)

Phase 1 — jeu local
- [x] Partie à deux sur l'appareil jusqu'au mat, retournement automatique, pendule 3+2
- [x] Partie contre l'ordinateur (dix adversaires), indice, annulation, abandon, explication du coup
- [x] Reprise de la partie après arrêt de l'application, historique, relecture
- [x] Chute du drapeau (1+0 à deux, « Victoire des Noirs / Au temps »), prémouvement contre l'ordinateur (joué seul après la réponse), export PGN, essayés le 28 et le 29/12/2026
- [x] Prémouvement devenu illégal (abandonné sans rien jouer) et nulle au temps contre un roi seul (« Temps écoulé, mais l'adversaire ne peut plus mater »), essayés le 29/12/2026
- [x] Proposition de nulle à l'ordinateur (refusée au premier coup, acceptée au 20e en position favorable) et suppression dans l'historique (bouton du mode édition et glissement, conservée après redémarrage), essayées le 29/12/2026

Phase 2 — jeu en ligne (essais contre un serveur local, comptes `@example.test`)
- [x] Création de compte, connexion, déconnexion, vérification de l'adresse par code
- [x] Partie classée par appariement, jouée jusqu'au mat, classement mis à jour
- [x] Défi reçu d'un ami, nulle par accord, invitation par lien `chessarena://invite/CODE`
- [x] Demande d'ami, messages dans les deux sens, bannière de message
- [x] Tournoi à trois joueurs créé, lancé et terminé ; succès « Joueur de tournoi »
- [x] Signalement, blocage, déblocage, suppression du compte
- [x] Mot de passe oublié (code reçu par e-mail, mauvais code refusé, ancien mot de passe refusé ensuite) et revanche (proposée puis acceptée dans les deux sens, couleurs inversées), essayés le 29/12/2026
- [x] Modification du pseudo en ligne (pseudo déjà pris refusé) et reconnexion après coupure du réseau en partie (coupure signalée, coup adverse reçu au retour, coup joué hors ligne envoyé au retour), essayés le 29/12/2026
- [ ] Connexion Google (29/12/2026) : client OAuth Android créé dans le projet Google Cloud « ChessArena » (empreinte de la clé de signature Play, schéma d'URI personnalisé activé), identifiant réglé dans `android/gradle.properties`, version passée à 2 (1.0.1), lot signé reconstruit. Vérifié : bouton « Continuer avec Google » affiché sur l'émulateur, Google accepte l'identifiant et l'adresse de retour (les 57 tests de `:feature:online` n'ont pas été relancés : code du module inchangé depuis 12:34). Serveur o2switch : identifiant ajouté à `GOOGLE_CLIENT_IDS`, `php bin/check.php` annonce 2 identifiants clients. **Reste** : connexion complète jamais menée à son terme
- [ ] Connexion Apple sur Android (identifiant de service Apple et évolution du serveur nécessaires)

Phase 3 — apprentissage
- [x] Analyse d'une partie par Stockfish : courbe, bilan, coups clés
- [x] Problèmes tactiques (résolution, indice, mauvais coup), leçons, statistiques, missions, succès
- [x] Écran du coach et séance du jour (programme général)
- [~] Diagnostic personnalisé du coach (demande trois parties analysées d'au moins dix coups), rappel quotidien par notification

Publication
- [x] Variante release réduite par R8 (code et ressources), règles pour le pont JNI et la sérialisation ; `:app:bundleRelease` produit `android/app/build/outputs/bundle/release/app-release.aab` (73 Mo, non signé faute de clé)
- [x] Signature release facultative lue dans `android/keystore.properties` ; sans ce fichier la compilation passe, le lot n'est pas signé
- [x] Variante `essai` (même code réduit, clé de développement, serveur local) essayée sur émulateur le 29/12/2026 : partie contre l'ordinateur avec indices, analyse d'une partie, leçon avec exercice, création de compte et connexion par e-mail, partie classée en ligne
- [x] Même variante `essai`, le 29/12/2026 : problèmes tactiques (mauvais coup refusé, solution, filtre par thème, mat en 2 résolu, progression conservée après redémarrage) et tournoi à 3 joueurs créé dans l'application puis joué jusqu'au classement final
- [x] Même variante `essai`, le 29/12/2026 : indice d'un problème (case de départ surlignée, sans équivalent textuel) ; tournoi d'un autre joueur rejoint, quitté puis rejoint depuis l'application, première ronde ouverte au lancement par l'organisateur, classement final
- [x] Même variante `essai`, le 29/12/2026 : tournoi annulé par l'organisateur (disparaît pour tous, sans demande de confirmation) ; nulle en tournoi proposée depuis l'application puis reçue et acceptée, comptée ½-½ au classement final
- [x] Valeurs relevées : version 1 / 1.0.0, `targetSdk` 36, arm64-v8a seul, bibliothèques natives alignées sur 16 Ko
- [~] Lot signé avec une vraie clé : jamais construit (aucune clé créée)
- [ ] Clé d'envoi (commande dans `android/README.md`), compte Google Play, fiche, essais sur de vrais appareils
- [x] Barre d'onglets : les libellés rétrécissent au lieu de se chevaucher sur écran étroit avec texte agrandi (vu sur émulateur en 320 dp à 150 % et 200 %, le 29/12/2026) ; non committé
- [x] Carte du joueur de l'accueil : le pseudo et « Série de victoires » rétrécissent au lieu d'être coupés (vu sur émulateur en 320 dp avec le texte à 200 %) ; un pseudo de 20 caractères tient sur une ligne en largeur normale et sur deux lignes en 320 dp, coupé après le trait d'union (30/12/2026) ; il reste tronqué en 320 dp avec le texte à 150 % et à 200 % ; mêmes résultats avec la variante `essai` (R8), 267 tests unitaires passés (30/12/2026) ; non committé

### Google Play (29/12/2026)

- ✅ Fiche « Cavalier Émeraude » créée dans Play Console (compte d'organisation de l'éditeur) : package `fr.matthieu_lebihan.echecs`, jeu, sans frais, langue par défaut fr-FR ; les deux déclarations cochées à la demande de l'éditeur
- ✅ Variante release (R8, signature facultative) : faite par la session Android, voir « Publication » ci-dessus ; clé de signature à créer par l'éditeur
- ✅ Enregistré dans Play Console le 29/12/2026 : URL de confidentialité ; annonces : non ; identifiant publicitaire : non ; applis gouvernementales : non ; fonctionnalités financières : aucune ; applis de santé : aucune ; catégorie « Jeux de société » ; coordonnées (adresse de contact, page d'assistance comme site web, pas de téléphone)
- ✅ Sécurité des données, enregistrée en brouillon : données chiffrées en transit ; création de compte par identifiant et mot de passe, et OAuth ; suppression du compte par `/assistance.html` ; collectées, non partagées, facultatives, pour le fonctionnement de l'appli : adresse e-mail et ID utilisateur (aussi « gestion des comptes »), autres messages, autre contenu généré par l'utilisateur, autres actions. Play Console n'accepte l'envoi du formulaire qu'après « Cible et contenu ». « OAuth » suppose la connexion Google, pas encore utilisable sur Android : à retirer si elle n'est pas livrée
- ✅ Fiche Play Store, enregistrée en brouillon : nom, brève description (73/80), description complète adaptée à Android (connexion par e-mail seule, sans nombre de problèmes)
- ✅ Classification du contenu, enregistrée le 29/12/2026 (conditions IARC acceptées à la demande de l'éditeur) : catégorie Jeu ; non à violence, peur, sexualité, jeux d'argent, propos choquants, substances, humour grossier, achats numériques, emplacement, symboles interdits, terrorisme, actes criminels ; oui aux échanges entre utilisateurs, au blocage et au signalement ; non à la modération des conversations (les signalements sont traités à la main) et non à la limitation aux amis invités (parties classées et tournois entre inconnus). Résultat : PEGI 3, ESRB Tout public, USK tous publics, avec la mention « Interactivité des utilisateurs »
- ⬜ À faire par l'éditeur : « Informations de connexion » (identifiants du compte de démonstration), puis « Cible et contenu » (verrouillée tant que la précédente manque) ; « Statut de professionnel » (Play Console propose « oui » par défaut, hérité du compte)
- ✅ Visuels créés le 29/12/2026 dans `docs/play-store/` : `icone-512.png` (réduction de l'icône de l'app) et `presentation-1024x500.png` (icône, nom et sous-titre) ; déposés dans la fiche Play Store et enregistrés en brouillon (« Vos modifications ont été enregistrées »)
- ✅ Six captures de téléphone prises sur l'émulateur Android (1080 × 2400) dans `docs/play-store/captures/` : accueil, partie contre l'ordinateur, analyse, problème tactique, coach et séance du jour, tournoi ; relues une à une, déposées dans la fiche et enregistrées en brouillon le 29/12/2026 (l'ordre d'affichage dans la fiche n'a pas été réglé : la partie vient en premier)
- ✅ Carte du joueur de l'accueil Android corrigée le 29/12/2026 (`HomeScreen.kt` : écart de 12 dp et libellé « Série de victoires » sur deux lignes, le nombre de parties ne touche plus la série) ; vérifiée sur émulateur en thèmes clair et sombre, capture `01-accueil.png` refaite et remplacée dans la fiche. Après la correction : 267 tests unitaires relancés pour de bon le 29/12/2026 à 12 h 34 (core 93, online 57, learn 44, play 40, common 17, network 14, engine 2), aucun échec — le module `app`, où se trouve la correction, n'a pas de test unitaire ; lot `app-release.aab` reconstruit à 12 h 34 (73 Mo), toujours non signé faute de clé. L'APK debug date d'avant la correction
- ✅ Clé d'envoi créée par l'éditeur le 29/12/2026 (`~/cavalier-emeraude-upload.jks`, alias `upload`, hors du dépôt ; `android/keystore.properties` ignoré par git). Lot `app-release.aab` reconstruit et signé à 13 h 38 (73 Mo), signature vérifiée avec `jarsigner -verify`. À faire par l'éditeur : copie de sauvegarde du fichier `.jks` et du mot de passe
- ✅ Lot signé déposé par l'éditeur le 29/12/2026 dans une version de production en brouillon (« 1 (1.0.0) », API 26 et plus, SDK cible 36, arm64-v8a seulement), notes de version en français saisies, brouillon enregistré. Rien n'est envoyé en vérification
- ✅ Play Console, 29/12/2026 : « Informations de connexion » remplie par l'éditeur ; « Cible et contenu » enregistrée (13-15, 16-17, 18 ans et plus) ; « Sécurité des données » enregistrée, OAuth décoché car le lot Android n'a pas de bouton Google (aucun identifiant client réglé)
- ✅ Play Console, 29/12/2026, sur accord de l'éditeur et comme pour Klubby : « Statut de professionnel » enregistré à « Oui », sans URL de conditions d'utilisation ; fiche Play Store enregistrée avec l'icône et l'image de présentation signalées comme créées avec l'IA (les six captures ne le sont pas)
- ✅ Play Console, 29/12/2026, sur accord de l'éditeur : canal de production ouvert à 177 pays et régions (tous sauf la Chine continentale), version 1 (1.0.0) confirmée (un avertissement non bloquant : symboles de débogage du code natif non importés), puis 13 modifications envoyées à Google pour examen — état « Modifications en cours d'examen », vérifications rapides de Google terminées sans problème signalé ; publication gérée désactivée, donc mise en ligne automatique après approbation
- ✅ Examen de Google terminé le 29/12/2026 : Play Console annonce « Mise à jour de l'appli publiée », canal de production « Actif », dernière release 1 (1.0.0). Présence sur la boutique publique non contrôlée
- ✅ Version 2 (1.0.1, avec la connexion Google) : lot déposé, release « 2 (1.0.1) » et notes de version enregistrées, « OAuth » coché dans la sécurité des données ; 2 modifications envoyées à Google pour examen le 29/12/2026 (« Modifications en cours d'examen », vérifications rapides de Play Console encore en cours au moment de l'envoi) ; examen terminé, constaté le 30/12/2026 : plus aucune modification en attente, canal de production « Actif », dernière release 2 (1.0.1). Présence sur la boutique publique non contrôlée
- ⬜ Clé de signature, lot signé, client OAuth Android, envoi en test puis en production

### Notifications distantes (31/12/2026)

Contrat : `docs/NOTIFICATIONS.md`. Serveur d'o2switch à jour depuis le 31/12/2026 ; rien n'est envoyé aux boutiques.

- ✅ Serveur : table `push_devices`, `PUT` et `DELETE /me/devices`, `push` dans `/health`, envoi après la réponse, déclencheurs (message, demande d'ami et acceptation, défi et acceptation, « à toi de jouer » si l'adversaire est absent depuis 60 s), familles coupées par appareil, jeton périmé oublié, appareils effacés avec le compte, `bin/check.php` et `.env.example` complétés
- ✅ Serveur vérifié : 100 tests PHPUnit (19 nouveaux dans `PushTest.php`, dont les formats APNs et FCM et les signatures ES256/RS256 contrôlées avec la clé publique) ; essai HTTP réel sur base jetable (enregistrement, refus, retrait) ; le transport réel joint Apple en HTTP/2 et Google, qui refusent une fausse clé (403 `InvalidProviderToken`, 401)
- ✅ iOS : réglages dans Profil → Notifications (interrupteur général et quatre familles, affichés seulement si le serveur annonce `push.ios`), autorisation demandée à l'activation, enregistrement de l'appareil, retrait avant déconnexion, ouverture de l'écran au toucher, dix textes `push_*`. 103 tests du paquet ChessCore (14 nouveaux), construction Debug pour simulateur réussie
- ✅ Android, première version (Firebase, remplacée le jour même, voir plus bas) : un canal par famille, mêmes réglages et mêmes règles que sur iOS
- ✅ iOS, essai du 31/12/2026 sur simulateur (iPhone 16e, iOS 26.1, serveur local, remise par `simctl push` à la place d'Apple) : réglages affichés, autorisation demandée à l'activation seulement, vrai jeton Apple enregistré en `sandbox` ; demande d'ami, message, défi, correspondance et « à toi de jouer » affichés en français ; application arrêtée, le toucher ouvre « Correspondance » ; en arrière-plan, il ouvre la partie ; au premier plan, seule la bannière interne paraît pour un message
- ✅ Deux défauts corrigés pendant l'essai : l'environnement APNs suivait la configuration de compilation (jeton refusé pour une version *Release* signée en développement), il suit maintenant le profil de signature (2 tests, 118 au total) ; une partie en ligne ouverte continuait d'interroger le serveur en arrière-plan, qui croyait le joueur présent et n'envoyait pas « à toi de jouer »
- ✅ Android, corrigé le 31/12/2026 : une partie en ligne ouverte continuait aussi d'interroger le serveur en arrière-plan. `OnlineHost` suspend la partie quand l'application n'est plus visible et la reprend au retour (1 test). Essai sur émulateur jetable (Android 15, variante `essai`, serveur local) : 0 requête en 12 s en arrière-plan contre 3 au premier plan, coup de l'adversaire affiché au retour, reprise après rotation, aucun plantage. **Absent de la 1.1.0 publiée** : partira avec la version suivante
- ✅ Capacité « Push Notifications » activée sur l'identifiant `fr.matthieu-lebihan.echecs` le 31/12/2026, à la demande de l'éditeur ; version *Release* 1.0.0 (3) signée avec `aps-environment` = `development`
- ✅ Clé APNs créée et déposée par l'éditeur sur o2switch le 31/12/2026 (`~/chessarena-secrets`, 600), `.env` complété : `check.php` « Notifications iOS » OK, curl avec HTTP/2, `/health` annonce `push.ios: true`. Apple accepte la clé en `sandbox` et en `production` (appareil fictif refusé par `BadDeviceToken`, pas par `InvalidProviderToken`)
- ✅ Vraie notification reçue sur l'iPhone 17 Pro de l'éditeur le 31/12/2026, confirmée par l'éditeur : réglage activé dans l'application, appareil enregistré en `sandbox` avec les quatre familles, envoi de test depuis o2switch accepté par Apple (200)
- 🟡 Sur un vrai iPhone, non essayé : une notification déclenchée par un autre joueur, le toucher qui ouvre l'écran, l'environnement `production` (App Store ou TestFlight). Serveur : envoi Web Push depuis o2switch
- ✅ Décidé par l'éditeur le 31/12/2026 : UnifiedPush à la place de Firebase, dont les bibliothèques `play-services-*` ne sont pas libres. `FcmSender` et `firebase-messaging` retirés, aucune dépendance Google Play dans la version release
- ✅ Serveur, Web Push : chiffrement identique à l'exemple de la RFC 8291, adresses limitées à `fcm.googleapis.com`, `bin/web-push-key.php`, `/health` publie `webPushKey` ; 102 tests, 1517 assertions sur SQLite puis sur MariaDB 11.4, schéma rejoué deux fois sans erreur ; archive `dist/chessarena-server.zip` reconstruite, non déployée
- ✅ Android, essai réel du 31/12/2026 sur émulateur (Pixel 6, Android 15, variante `essai` réduite par R8, serveur local) : autorisation demandée à l'activation seulement ; message reçu en arrière-plan puis processus arrêté ; défi et « à toi de jouer » reçus processus arrêté (0,7 à 0,8 s) ; toucher ouvrant l'alerte de défi et la partie ; silence au premier plan ; famille coupée ; appareil retiré quand tout est coupé, puis réenregistré ; retrait à la déconnexion
- ✅ Défaut corrigé pendant l'essai : sur Android, seules les notifications de message s'affichaient. `ResourceTexts` formatait les textes lus sans argument et échouait sur « %1$s », ce que les tests unitaires ne voyaient pas
- 🟡 Demande d'ami, ami accepté et défi accepté : même chemin que le défi, couverts par les tests, non vus à l'écran. Vrai téléphone Android : non essayé
- ⬜ Avec l'éditeur : clé Web Push à créer sur o2switch ; réglages sur o2switch puis `migrate` et `check` ; `aps-environment` de l'archive à contrôler ; déclarations de confidentialité des deux boutiques (identifiant de l'appareil) ; iOS 1.0.1 et Android version 3
- ✅ Une session fermée ou expirée n'est plus prévenue : corrigé le 02/01/2027, voir « Corrections de sécurité »

### Synchronisation de la progression (31/12/2026)

Règles et contrat : `docs/SYNCHRONISATION.md`. Serveur d'o2switch à jour depuis le 31/12/2026 ; rien n'est envoyé aux boutiques.

- ✅ Serveur : tables `progress` et `progress_games`, `POST /me/progress`, `progress` dans `/health`, effacement avec le compte ; 113 tests, 1619 assertions (11 tests nouveaux) sur SQLite puis sur MariaDB 11.4 ; archive `dist/chessarena-server.zip` reconstruite, non déployée
- ✅ iOS : fusion et registre dans `ChessCore/Sync` (114 tests du paquet, 11 nouveaux), `ProgressSync`, état dans Profil → Compte en ligne, construction Debug pour simulateur réussie
- ✅ Android : même logique dans `:core`, `ProgressVault`, `StoredProgress`, `ProgressSync` ; 315 tests, 0 échec (19 nouveaux)
- ✅ Essai réel du 31/12/2026 entre un simulateur iPhone 16e (iOS 26.1) et un émulateur Pixel 6 (Android 15, variante `essai` réduite par R8), même compte, serveur local : une partie jouée sur Android arrive sur l'iPhone ; problèmes, leçon et niveau de l'iPhone arrivent sur Android ; missions additionnées ; partie supprimée sur l'iPhone retirée d'Android ; partie jouée réseau coupé, « en attente », puis envoyée au retour du réseau
- ✅ Changement de compte : rien n'est envoyé au second compte sans choix (iPhone et Android) ; ajout essayé sur les deux, remplacement et suppression du compte sur Android ; plus aucune ligne sur le serveur pour le compte supprimé
- ✅ Défauts trouvés par les tests et corrigés avant l'essai : sur Android, la réponse du serveur ne se lisait pas et la comparaison des dates de niveau échouait
- 🟡 Problèmes et leçon de l'iPhone placés dans son fichier de progression pour l'essai, non résolus à l'écran. Sur iOS, remplacement par la progression du compte et suppression du compte : écrits, non essayés. Vrais téléphones, partie en ligne terminée sur deux appareils et long historique : couverts par les tests du serveur ou des applications, non vus en réel
- 🟡 Limite : un appareil ouvert ne reçoit les changements d'un autre qu'à son prochain échange (retour au premier plan ou changement local)
- ⬜ Avec l'éditeur : nouvelles versions iOS et Android, déclarations des boutiques à relire (historique et progression désormais liés au compte)

### Parties par correspondance entre amis (31/12/2026)

Règles et contrat : `docs/CORRESPONDANCE.md`. Serveur d'o2switch à jour depuis le 31/12/2026 ; rien n'est envoyé aux boutiques.

- ✅ Serveur : `CorrespondenceService`, table `correspondence_proposals`, quatre routes, `correspondence` dans `/inbox`, délai entier à chaque coup, plusieurs parties à côté d'une partie en direct, notifications `correspondence` et `correspondence_accept` ; 121 tests, 1829 assertions (8 tests nouveaux) sur SQLite puis sur MariaDB 11.4 ; archive `dist/chessarena-server.zip` reconstruite, non déployée
- ✅ iOS : liste, nouvelle partie, choix « Par correspondance » dans le défi à un ami, pastilles ; 116 tests du paquet (2 nouveaux), construction Debug pour simulateur réussie
- ✅ Android : mêmes écrans et mêmes règles ; 319 tests, 0 échec (4 nouveaux)
- ✅ Essai réel du 31/12/2026 entre un simulateur iPhone 16e (iOS 26.1) et un émulateur Android 15 (variante `essai`), serveur local : partie de 3 jours proposée sur l'iPhone et acceptée sur Android, un coup de chaque côté, délai reparti en entier ; seconde partie de 1 jour proposée depuis Amis sur Android et acceptée sur l'iPhone, les deux de front ; pastilles et liste à jour des deux côtés
- ✅ Délai dépassé (dernier coup reculé de quatre jours dans la base d'essai) : « Victoire ! Au temps » sur Android, « Défaite » dans la liste de l'iPhone, l'autre partie continue
- ✅ Défaut vu pendant l'essai et corrigé : titre de la partie coupé sur Android
- 🟡 Non vus à l'écran, couverts par les tests du serveur : refus et expiration d'une proposition, plafonds, amitié retirée, compte supprimé. Annulation par l'auteur et nulle : code commun (même route que le refus, même route que les parties en direct), sans essai ni test propre à ces parties. Notifications distantes de ces parties : écrites, jamais reçues. Vrais téléphones : non essayés
- 🟡 Limites : pas de rappel avant la fin du délai ni de notification de fin ; une partie terminée n'entre dans l'historique que lorsqu'on l'ouvre
- ⬜ Avec l'éditeur : nouvelles versions iOS et Android

### Mise à jour du serveur sur o2switch (31/12/2026)

- ✅ Version du commit `c13bcb0` installée après sauvegarde du code et de la base ; 24 tables, `check.php` « Installation prête », `/health` avec `progress: true`, routes protégées, pages publiques et fichiers interdits contrôlés de l'extérieur
- 🟡 Aucune requête avec un compte essayée en ligne sur cette version (`smoke.php` non relancé : il écrit dans la vraie base)
- ⬜ Avec l'éditeur : clés de notification, adresse d'expédition des e-mails

### Android 3 (1.1.0), préparée le 31/12/2026

Contenu : progression synchronisée et parties par correspondance. Les notifications distantes sont dans le code mais ne s'affichent pas tant que le serveur n'a pas de clé.

- ✅ `versionCode` 3, `versionName` 1.1.0 ; nouveautés dans `docs/play-store/notes/3-1.1.0.txt`
- ✅ 319 tests, 0 échec ; `lintRelease` passe (chemin sans effet retiré du retour Google dans le manifeste, le schéma ouvre toujours l'application)
- ✅ Lot signé avec la clé d'envoi, signature vérifiée : `dist/cavalier-emeraude-3-1.1.0.aab` (73 Mo, hors de git) ; adresse du vrai serveur seulement, alignement 16 Ko, aucune bibliothèque Firebase ni Google Play
- ✅ Mise à jour de la 1.0.1 (reconstruite depuis `b34a44c`) vers la 1.1.0 sur émulateur, variante `essai`, serveur local : session ouverte, historique et statistiques conservés, ancienne partie envoyée au compte
- ✅ APK de publication signé, sur émulateur avec le vrai serveur : démarrage, écran de connexion avec Google affiché, partie contre Stockfish ; aucun compte créé
- 🟡 Non vus : connexion avec un compte sur le vrai serveur, connexion Google complète, vrai téléphone ; partie contre l'ordinateur en cours pendant la mise à jour
- ✅ Envoyée à Google pour examen le 31/12/2026, sur accord de l'éditeur, qui a déposé le lot : production, 100 %, tous les pays ciblés, nouveautés en français ; état « Modifications en cours d'examen », vérifications rapides encore en cours au moment de l'envoi. Un avertissement non bloquant, déjà connu : symboles de débogage du code natif non importés
- ✅ « Sécurité des données » relue, inchangée : la progression relève de « Autres actions » et « Autre contenu généré par l'utilisateur », déjà déclarés
- ✅ Examen terminé, constaté le 31/12/2026 dans Play Console : « Mise à jour de l'appli publiée », canal de production « Actif », dernière release 3 (1.1.0), 177 pays. Présence sur la boutique publique non contrôlée
- ⬜ Ajouter « Appareil ou autres ID » à « Sécurité des données » avant d'ouvrir les notifications

### Version de travail sur l'iPhone de l'éditeur (31/12/2026)

- ✅ Code actuel (progression synchronisée, correspondance) construit en *Release* et installé par-dessus la version en place sur un iPhone 17 Pro : 1.0.0 (2), vrai serveur, application lancée et toujours active huit secondes plus tard. Signée sans `aps-environment`, la capacité Push n'étant pas activée chez Apple
- ✅ Confirmé par l'éditeur sur le téléphone le 31/12/2026 : affichage correct (points demandés : données conservées, « Progression synchronisée », bouton « Parties par correspondance »)
- ⬜ Partie par correspondance jouée entre deux vrais téléphones

### Corrections de sécurité (02/01/2027), à déployer

Serveur : pas encore en ligne. Applications : partiront avec les prochaines versions ; celles déjà publiées n'ont rien à changer.

- ✅ HTTPS forcé : `http://` renvoyé en 301 vers `https://` (lectures) ou refusé en 403 (autres requêtes), `.well-known` excepté ; en-tête `Strict-Transport-Security`. Règles essayées dans un Apache local, en clair, en TLS et derrière un relais simulé
- ✅ Notifications liées à la session : plus rien n'est envoyé après déconnexion, changement de mot de passe ou expiration
- ✅ Sessions fermées après 180 jours sans usage ; « Déconnecter mes autres appareils… » dans le profil (iOS et Android), affiché seulement si le serveur l'annonce. Essayé sur simulateur et émulateur avec un serveur local : l'autre session passe de 200 à 401, celle de l'appareil reste ouverte
- ✅ 10 mots de passe refusés par quart d'heure et par compte, quelles que soient les adresses IP ; même réponse et même durée pour une adresse inconnue (208 et 209 ms mesurées, contre 210 et 0 avant)
- ✅ Lien vers le code source dans l'écran des licences des deux applications, vu à l'écran
- ✅ Clés publiques d'Apple et de Google gardées dans `var/keys/` au lieu du dossier temporaire partagé
- ✅ Tests : serveur 130 (SQLite et MariaDB 11.4), Swift 118, Android 321 ; constructions iOS et Android
- 🟡 Non vus : comportement derrière le relais d'o2switch, notification réellement retenue par Apple ou Google (couvert par les tests avec un envoi simulé), mise en cache des clés avec une vraie connexion Google ou Apple
- ⬜ Avec l'éditeur : déploiement, puis les quatre contrôles de `docs/DEPLOIEMENT-O2SWITCH.md`
