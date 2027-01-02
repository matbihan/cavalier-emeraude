# Feuille de route ChessArena

Plateforme : application iOS native (SwiftUI) d'abord. Back-end, à partir de la phase 2, hébergé sur o2switch.

## Phase 1 — MVP jouable ✅ (livrée le 28/12/2026)

Projet, architecture, design system, accueil, échiquier interactif, toutes les règles, partie locale, partie contre l'ordinateur (10 niveaux Stockfish, hors connexion), pendules, aides, historique local, relecture et export PGN.

## Phase 2 — Multijoueur 🟡 (développée et vérifiée en local le 28/12/2026, déploiement à faire)

Livré : serveur PHP sans dépendance (règles et pendule côté serveur), comptes et profils en ligne, parties en temps réel par interrogation longue, appariement classé, invitations par code ou lien `chessarena://invite/CODE`, revanche, classement Glicko-2 par cadence, reconnexion après coupure, suppression de compte.

Reste pour clore la phase :

- Serveur déployé sur o2switch le 28/12/2026 (`https://chessarena.matthieu-lebihan.fr`), URL renseignée dans l'application
- Essai à deux iPhone sur le réseau réel (latence, bullet)
- Réinitialisation du mot de passe par e-mail : faite (reste à constater la remise réelle chez o2switch)
- Décision de licence Stockfish avant toute publication
- Corrections de sécurité du 02/01/2027 (HTTPS forcé, sessions, limite par compte) : faites, à déployer sur o2switch

## Phase 3 — Progression ✅ (livrée le 28/12/2026)

Livré, entièrement hors connexion :

- Analyse complète de partie par Stockfish : courbe d'évaluation, mention de chaque coup, bilan par joueur, coups clés, variante du moteur
- Statistiques détaillées : par couleur, cadence, ouverture, adversaire, évolution sur huit semaines
- 160 problèmes tactiques générés et vérifiés par le moteur, niveau adaptatif, indice et solution
- 11 leçons interactives originales, exercices contrôlés par le moteur

Limites connues : statistiques calculées sur l'historique de l'appareil seulement (pas d'historique de classement en ligne) ; niveau des problèmes estimé, non étalonné en Elo ; analyse à profondeur 12.

## Phase 4 — Engagement 🟡 (développée et vérifiée en local le 28/12/2026, déploiement à faire)

Livré :

- Amis : recherche par pseudo, demandes, présence en ligne, retrait
- Messagerie entre amis : texte seul, 500 caractères, accusé de lecture
- Défi d'un ami en partie amicale, à la cadence choisie
- Tournois toutes rondes de 3 à 8 joueurs : inscription, rondes enchaînées, exempts, forfaits, classement avec départage Sonneborn-Berger
- 19 succès et 3 missions renouvelées chaque jour, calculés sur l'appareil, hors connexion
- Notifications : rappel quotidien local des missions ; pastilles et bannières dans l'application pour les messages, demandes d'ami, défis et succès

Limites connues :

- **Notifications distantes écrites le 31/12/2026, ouvertes sur le serveur pour l'iPhone, absentes des versions publiées.** Message, demande d'ami, défi et « à toi de jouer » (`docs/NOTIFICATIONS.md`). Android : reçues sur émulateur avec un serveur local, par UnifiedPush, sans Firebase. iOS : envoi de test reçu sur un vrai iPhone le 31/12/2026 ; reste à livrer une nouvelle version sur l'App Store. Android : clé d'envoi à créer. En attendant, ces événements ne sont signalés que si l'application est ouverte (relève toutes les 8 s).
- Blocage et signalement : ajoutés après coup (voir plus bas). **La modération reste manuelle** : les signalements sont enregistrés et se lisent avec `php bin/reports.php` ; il n'y a ni filtre automatique des messages, ni sanction, ni écran d'administration.
- Tournois : pas de retrait en cours de tournoi (un joueur absent perd ses parties par forfait) ; la ronde suivante n'est créée que lorsqu'un participant consulte le tournoi ; parties non classées ; pas de tournoi programmé à heure fixe ; le forfait au premier coup n'est constaté que lorsqu'un joueur consulte la partie ou sa boîte de réception. À la fin d'une partie, le panneau de résultat signale la ronde suivante dès qu'elle a commencé.
- **Progression synchronisée avec le compte, écrite le 31/12/2026, pas encore en service** (`docs/SYNCHRONISATION.md`) : essayée entre un simulateur iPhone et un émulateur Android sur un serveur local. Le serveur d'o2switch l'a depuis le 31/12/2026, pas les applications publiées. Effacer l'historique ne retire pas un succès déjà obtenu.
- **Parties par correspondance entre amis, écrites le 31/12/2026, pas encore en service** (`docs/CORRESPONDANCE.md`) : 1 à 14 jours par coup, plusieurs parties à la fois, liste. Essayées entre un simulateur iPhone et un émulateur Android sur un serveur local ; serveur d'o2switch à jour, applications publiées non. Pas de rappel avant la fin du délai.
- Serveur installé sur o2switch le 28/12/2026 (voir `docs/DEPLOIEMENT-O2SWITCH.md`) ; reste à ouvrir les e-mails (adresse d'expédition à créer).
- Connexion avec Google : ouverte (ID client iOS du projet Google Cloud `chessarena-519117`, mode Test, un utilisateur de test) ; connexion réelle confirmée sur l'iPhone par le titulaire du compte le 28/12/2026 ; publier l'écran de consentement avant l'App Store.
- Pistes demandées le 28/12/2026, non commencées : publication sur l'App Store (compte Apple Developer payant, « Se connecter avec Apple », décision sur la licence GPL de Stockfish) et version Android (réécriture complète, même serveur).

Ajouté le 28/12/2026 : blocage d'un joueur (plus de recherche, de demande d'ami, de message, de défi, d'invitation ni d'appariement entre les deux, dans les deux sens) et signalement (triche, propos déplacés, pseudo, autre) depuis la liste d'amis, la conversation et la fin d'une partie en ligne. La revanche est refusée entre deux joueurs dont l'un a bloqué l'autre. Deux joueurs qui se sont bloqués peuvent encore être opposés dans un tournoi.

## Phase 5 — Intelligence artificielle ✅ (livrée le 28/12/2026)

Livré, entièrement hors connexion :

- Coach personnel : diagnostic sur les dix dernières parties analysées par Stockfish, jusqu'à trois points faibles affichés, chacun avec son décompte et des renvois vers les coups concernés
- Dix faiblesses reconnues : pièces en prise, tactiques manquées, roi au centre, positions gagnantes gâchées, ouverture, milieu de partie, finale, finales de pions, erreurs précipitées, temps dépensé en début de partie
- Séance du jour de 12 minutes : jusqu'à quatre de ses propres erreurs à rejouer, une leçon, des problèmes du thème lié à la faiblesse
- Temps de réflexion enregistré coup par coup pour les nouvelles parties

Limites connues :

- Le coach ne dit rien tant que trois parties d'au moins dix coups n'ont pas été analysées ; sur peu de parties, un constat reste une indication.
- Tout repose sur des décomptes et sur le premier choix de Stockfish à profondeur 12 : pas de texte généré, pas d'explication du « pourquoi » d'un coup au-delà de la variante du moteur.
- En rejouant une erreur, seul le premier choix du moteur est accepté, alors que d'autres coups peuvent être presque aussi bons.
- Les temps de réflexion manquent pour les parties jouées avant cette phase ; en ligne ils incluent le délai du réseau.
- Diagnostic et séance sont propres à l'appareil : ils ne suivent pas le compte, contrairement aux problèmes, aux leçons et à l'historique.
- Vérifié au simulateur sur quatre parties d'essai fabriquées (joueur faible contre adversaire glouton, temps artificiels) en plus des parties jouées pendant les essais : les faiblesses liées au temps n'ont donc pas été observées sur de vraies parties chronométrées.

## Publication sur l'App Store 🟡 (préparée le 28/12/2026)

Fait : « Se connecter avec Apple » (code et tests, non essayé contre Apple), icône, version 1.0.0 pour iPhone, manifeste de confidentialité, pages de confidentialité et d'assistance, licence GPL-3.0, compilation Release vérifiée, captures, fiche rédigée (`docs/APP-STORE.md`).

Reste, dans l'ordre : décisions du titulaire (nom, identifiant, dépôt public, contact) → mise à jour du serveur → clé Apple → essai réel de la connexion Apple → publication de l'écran de consentement Google → fiche App Store Connect, archive signée, TestFlight, soumission.

## Version Android ✅ (développée le 28/12/2026, 1.0.1 publiée le 29/12/2026, 1.1.0 publiée le 31/12/2026)

Application native dans `android/` (Kotlin, Jetpack Compose, Material 3, huit modules Gradle), même serveur et mêmes contenus que l'application iOS. Détail, compilation et variables : `android/README.md`.

Fait et vérifié sur émulateur (Pixel 6, Android 15) :
- Phase 1 : règles complètes (port de ChessCore, 93 tests dont perft), échiquier, partie à deux sur l'appareil, partie contre Stockfish 17.1 compilé par le NDK, pendules et cadences, historique, relecture, reprise après fermeture.
- Phase 2, contre un serveur local : compte par e-mail, vérification d'adresse, appariement classé, invitation par lien, amis, messages, défis, tournoi complet, signalement, blocage, suppression de compte, classement.
- Phase 3 : analyse d'une partie par Stockfish, problèmes tactiques, leçons, statistiques, missions, succès, écran du coach.

Reste :
- Non essayé : connexion Google menée à son terme, diagnostic personnalisé du coach sur de vraies parties analysées, notification de rappel, vrais téléphones, TalkBack.
- Connexion Apple absente sur Android (demande un identifiant de service Apple et une évolution du serveur).
- Version 3 (1.1.0) publiée sur Google Play le 31/12/2026.
