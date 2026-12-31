# Publication sur l'App Store

État au 28/12/2026. Ce document dit ce qui est prêt, ce qui bloque encore, les textes de la fiche, les réponses aux questionnaires d'Apple et les étapes à suivre dans l'ordre.

## Où on en est

| Élément | État |
| --- | --- |
| Version | 1.0.0 (build 1), iPhone seulement, iOS 17 ou plus |
| Icône 1024 px | faite (`Tools/AppIcon/make-icon.swift`, dessin original, sans transparence) |
| Compilation Release pour iPhone | vérifiée sans signature le 28/12/2026 (arm64, ≈ 86 Mo avant compression de l'App Store) |
| Manifeste de confidentialité | `ChessArena/PrivacyInfo.xcprivacy` présent dans le paquet |
| Chiffrement | `ITSAppUsesNonExemptEncryption = false` (HTTPS du système uniquement) |
| Se connecter avec Apple | développé (application et serveur, 8 tests) ; **jamais essayé contre les serveurs d'Apple** |
| Suppression de compte dans l'application | en place ; révoque aussi l'accès Apple quand la clé d'équipe est installée |
| Signalement et blocage des joueurs | en place (exigés pour les contenus entre utilisateurs) |
| Pages de confidentialité et d'assistance | écrites dans le serveur, **pas encore en ligne** |
| Captures d'écran 6,9" (1320 × 2868) | cinq dans `docs/app-store/captures/` |
| Archive signée et envoi à Apple | **pas faits** : dépendent des décisions ci-dessous |

## Ce qui bloque, et qui dépend de toi

1. **Nom : « Cavalier Émeraude »**, choisi le 28/12/2026 à la place de « ChessArena », nom d'un service d'échecs existant (chessarena.com, World Chess). Reporté dans l'application (nom sous l'icône, titre de l'accueil, textes, en-têtes PGN), les e-mails, les pages publiques et cette fiche. Une recherche web n'a trouvé aucune application d'échecs de ce nom, ce qui ne prouve ni qu'il est libre sur l'App Store ni qu'aucune marque n'existe : la création de la fiche dans App Store Connect le confirmera, et une recherche sur la base de l'INPI est conseillée. Le nom du projet Xcode, du code et du dossier du serveur reste « ChessArena » : invisible pour l'utilisateur. L'identifiant de bundle est `fr.matthieu-lebihan.echecs`. Dans Google Cloud, l'ID client iOS porte ce nouvel identifiant et l'écran de consentement le nouveau nom (modifiés le 28/12/2026 ; Google annonce un délai d'application de cinq minutes à quelques heures). La connexion Google n'a pas été réessayée depuis : à refaire sur l'iPhone avec la nouvelle version. Le projet Google Cloud et le client gardent leur nom interne « ChessArena ».
2. **Code source public** (fait le 28/12/2026 : https://github.com/matbihan/cavalier-emeraude). L'application embarque Stockfish, sous licence GPL-3.0 : elle doit être distribuée sous la même licence (fichier `LICENSE` ajouté) et son code source complet doit être accessible à quiconque la reçoit. Il faut donc un dépôt public, dont l'adresse va dans `CHESSARENA_SOURCE_URL` (application) et `LEGAL_SOURCE_URL` (serveur). À savoir : la compatibilité entre la GPL et les conditions de l'App Store est discutée depuis longtemps ; des applications GPL qui embarquent Stockfish y sont publiées, mais ce n'est pas une garantie, et ce document n'est pas un avis juridique. L'autre voie est de remplacer Stockfish par un moteur sous licence permissive.
3. **Éditeur et adresse de contact** affichés sur les pages publiques : `LEGAL_PUBLISHER` et `LEGAL_CONTACT_EMAIL` dans le `.env` du serveur. Relis le texte de `server/src/Web/LegalPages.php` avant la mise en ligne : il t'engage.
4. **Programme Apple Developer** payant actif sur ton compte (99 $ par an), nécessaire pour App Store Connect et pour « Se connecter avec Apple ».

## Fiche de l'application (français)

| Champ | Texte |
| --- | --- |
| Nom (30 car. max) | Cavalier Émeraude |
| Sous-titre (30 max) | Échecs, analyse et coach |
| Catégorie | Jeux › Jeux de société ; secondaire : Jeux › Stratégie |
| Prix | Gratuit, sans achat intégré, sans publicité |
| Texte promotionnel (170 max) | Joue contre dix adversaires propulsés par Stockfish, analyse tes parties coup par coup et progresse avec un coach qui part de tes propres erreurs. Sans publicité. |
| Mots-clés (100 max) | échecs,chess,stockfish,tactique,problèmes,analyse,coach,blitz,elo,tournoi,pendule,mat,leçons |
| URL d'assistance | `https://chessarena.matthieu-lebihan.fr/assistance.html` |
| URL de confidentialité | `https://chessarena.matthieu-lebihan.fr/confidentialite.html` |
| Copyright | 2026 suivi de ton nom |

Description :

```
Cavalier Émeraude réunit le jeu, l'analyse et l'entraînement aux échecs dans une application sans publicité.

JOUER
• Dix adversaires propulsés par Stockfish, du grand débutant au niveau moteur, chacun avec son style.
• Parties à deux sur le même appareil.
• Toutes les cadences : bullet, blitz, rapide, classique, personnalisée ou sans pendule.
• Aides au choix : suggestion de coup, annulation, affichage des menaces, explication des erreurs.
• Fonctionne hors connexion.

JOUER EN LIGNE (compte gratuit)
• Parties classées et classement par cadence.
• Amis, défis, messages privés et tournois.
• Connexion par e-mail, avec Apple ou avec Google.
• Signalement et blocage des joueurs.

COMPRENDRE
• Analyse de chaque partie par Stockfish : courbe d'évaluation, imprécisions, erreurs et gaffes, meilleure variante du moteur.
• Statistiques par ouverture et par cadence.

PROGRESSER
• 160 problèmes tactiques classés par niveau.
• Leçons pour débuter : déplacements, coups spéciaux, mats à connaître.
• Coach personnel : il repère tes faiblesses dans tes parties analysées et propose une séance du jour qui te fait rejouer tes propres erreurs.
• Missions quotidiennes et séries de victoires.

VIE PRIVÉE
Le jeu hors ligne ne transmet aucune donnée. Aucun traceur, aucune publicité. Le compte en ligne se supprime depuis l'application.

Cavalier Émeraude est un logiciel libre sous licence GNU GPL version 3 et utilise le moteur Stockfish.
```

Avant d'envoyer : vérifie chaque ligne contre l'application (le nombre de problèmes et de leçons change si le contenu évolue). Au lancement il y aura peu de joueurs en ligne : ne rien promettre sur l'affluence.

Nouveautés de la version : `Première version.`

## Captures d'écran

Dans `docs/app-store/captures/`, prises sur le simulateur iPhone 17 Pro Max (1320 × 2868, format 6,9" demandé par Apple ; les autres tailles d'iPhone en sont déduites) :

1. `01-accueil.png` — accueil, missions du jour, coach
2. `02-jouer.png` — choix de l'adversaire
3. `03-partie.png` — partie contre l'ordinateur avec explication d'une imprécision
4. `04-apprendre.png` — problèmes, analyse, statistiques, leçons
5. `05-analyse.png` — relecture avec courbe d'évaluation

Limite : elles viennent de données d'essai. La capture 5 montre un joueur nommé « Adversaire d'essai » et l'accueil un profil nommé « Joueur ». Seule la capture 1 affiche le nom de l'application ; elle a été refaite après le changement de nom, les quatre autres écrans sont inchangés. À refaire avec de vraies parties si tu veux une vitrine plus soignée ; aucun écran en ligne (classement, amis, tournoi) n'est capturé.

## Confidentialité de l'app (questionnaire App Store Connect)

Suivi publicitaire : **non**. Données collectées, toutes **liées à l'utilisateur**, finalité **fonctionnalité de l'app** uniquement :

| Type | Détail |
| --- | --- |
| Coordonnées › Adresse e-mail | compte en ligne |
| Identifiants › Identifiant utilisateur | identifiant de compte, pseudo |
| Identifiants › Identifiant de l'appareil | jeton de notification, seulement si le joueur active les notifications en ligne (à partir de la version 1.0.1 ; **à ajouter dans App Store Connect**) |
| Contenu utilisateur › Contenu de jeu | parties en ligne, classements, tournois |
| Contenu utilisateur › Autre contenu utilisateur | messages privés, signalements |

Rien d'autre : pas de localisation, de contacts, ni de données de diagnostic. Ces réponses reprennent `PrivacyInfo.xcprivacy` ; si l'un change, changer l'autre.

## Classification par âge

Réponses à donner : aucune violence, aucun contenu sexuel, aucun jeu d'argent, aucune publicité, pas de navigation web libre. **Oui** à la messagerie entre utilisateurs et au contenu généré par les utilisateurs (messages privés), avec signalement et blocage. « Concours » (classements, tournois) : **fréquent**. Saisi le 28/12/2026 : Apple calcule **13+** ; la politique de confidentialité réserve le compte en ligne aux 15 ans et plus, ou avec l'accord d'un parent.

## Conformité à l'exportation

L'application n'utilise que le chiffrement du système (HTTPS, hachage SHA-256 pour PKCE et le nonce). `ITSAppUsesNonExemptEncryption = false` est déclaré : App Store Connect ne posera pas la question à chaque envoi.

## Notes pour la vérification d'Apple

À coller dans « Informations pour la vérification de l'app », en complétant les crochets :

```
Compte de démonstration : [e-mail] / [mot de passe]. Il sert au jeu en ligne ; tout le reste de l'application fonctionne sans compte.

Contenu entre utilisateurs (messages privés entre amis) : chaque joueur peut signaler et bloquer un autre joueur (appui long sur un ami, menu d'une conversation, fin de partie en ligne). Les signalements sont traités par l'éditeur sous 24 heures ; contact : [adresse].

Suppression de compte : Profil > Compte en ligne > Supprimer mon compte.

Connexion : e-mail et mot de passe, Se connecter avec Apple, ou Google.

Licence : l'application embarque le moteur d'échecs Stockfish (GPL-3.0). Code source complet : [adresse du dépôt].
```

Le compte de démonstration : crée-le toi-même dans l'application et choisis son mot de passe. Il doit rester valide pendant toute la vérification. Pour que l'examinateur voie le jeu en ligne, il faut que quelqu'un (ou un second appareil) puisse accepter une partie, ou qu'un ami et quelques messages existent déjà sur ce compte.

Apple exige aussi, pour les contenus entre utilisateurs, que l'éditeur agisse vite sur les signalements : la procédure est dans `docs/DEPLOIEMENT-O2SWITCH.md`, section « Modération ». Elle repose aujourd'hui sur une lecture manuelle de la table `reports`.

## Étapes, dans l'ordre

Ce que je peux faire dès ton accord est marqué (moi) ; le reste demande ton compte Apple, un mot de passe ou une signature.

1. Décider du nom, de l'identifiant et du dépôt public (toi). Je reporte ensuite l'identifiant dans le projet, l'ID client Google et la documentation (moi).
2. Mettre le serveur à jour chez o2switch : archive `dist/chessarena-server.zip`, `php bin/migrate.php` (table `apple_tokens`), puis dans le `.env` : `APPLE_CLIENT_IDS=<identifiant de l'app>`, `LEGAL_PUBLISHER`, `LEGAL_CONTACT_EMAIL`, `LEGAL_SOURCE_URL` (moi, après ta relecture des pages).
3. Compte développeur → Certificates, Identifiers & Profiles → Keys : créer une clé avec « Sign in with Apple », télécharger le fichier `.p8` (une seule fois possible), le déposer sur le serveur hors de `public/` avec les droits 600, et renseigner `APPLE_TEAM_ID`, `APPLE_KEY_ID`, `APPLE_PRIVATE_KEY_FILE` (toi : c'est un secret). Sans elle, la connexion Apple fonctionne mais l'accès n'est pas révoqué à la suppression du compte, ce qu'Apple demande.
4. Laisser Xcode enregistrer l'identifiant d'app avec la capacité « Sign in with Apple » (signature automatique), installer sur l'iPhone et essayer la connexion Apple pour de bon, puis la suppression du compte (moi pour la compilation et l'installation, toi pour la connexion).
5. Google Auth Platform → Audience → publier l'application (fait le 29/12/2026), sinon seuls les testeurs inscrits peuvent se connecter avec Google (toi ou moi avec ton accord).
6. App Store Connect → Apps → Nouvelle app : plateforme iOS, langue principale français, identifiant de bundle, SKU libre (toi).
7. Xcode → Product → Archive → Distribute App → App Store Connect (toi, ou moi en ligne de commande une fois l'étape 4 faite).
8. Remplir la fiche avec les textes ci-dessus, déposer les captures, répondre aux questionnaires, ajouter le compte de démonstration (toi ; je peux te guider écran par écran).
9. Essai par TestFlight sur ton iPhone, puis « Soumettre pour vérification » (toi).

## Non couvert

- iPad : retiré de la 1.0, la mise en page n'y a jamais été essayée.
- Notifications distantes (APNs) : écrites le 31/12/2026, absentes de la version 1.0.0 envoyée à Apple. Avant de les livrer : capacité « Push Notifications » sur l'identifiant de l'application, clé APNs sur le serveur, `aps-environment` à `production` dans l'archive signée (à contrôler au premier archivage), et mise à jour des réponses de confidentialité (identifiant de l'appareil).
- Traductions de la fiche : français seulement.
- Version Android : pas commencée.
