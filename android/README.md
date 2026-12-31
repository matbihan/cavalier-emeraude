# Cavalier Émeraude — application Android

Version Android native de l'application d'échecs « Cavalier Émeraude » (nom interne ChessArena) :
Kotlin, Jetpack Compose, Material 3. Elle reprend les fonctions de l'application iOS et parle au même
serveur (`/api/v1`). Identifiant d'application : `fr.matthieu_lebihan.echecs`.

L'application embarque le moteur Stockfish 17.1 (GPL-3.0) : elle est donc distribuée sous GPL-3.0, comme le
reste du projet (`../LICENSE`). L'écran Profil → « Licences et crédits » le mentionne.

## État au 28/12/2026

L'application se compile, passe ses tests et tourne sur émulateur (Pixel 6, Android 15, arm64).
Elle n'est **pas publiée** : aucune clé de signature de publication, aucun compte Google Play, aucun
client OAuth n'a été créé. Voir « Ce qu'il reste pour publier ».

## Outillage

| Outil | Version utilisée |
|---|---|
| JDK | 17 |
| Android SDK | plateforme 36 (`compileSdk` 36, `minSdk` 26, `targetSdk` 36) |
| NDK | 27.1.12297006 |
| CMake | 3.22.1 |
| Gradle | 8.14.3 (wrapper fourni), plugin Android 8.13.2, Kotlin 2.3.21 |
| PHP | 8.x, seulement pour lancer le serveur local pendant les essais en ligne |

`local.properties` (non versionné) doit contenir `sdk.dir=/chemin/vers/Android/sdk`. Les bibliothèques sont
téléchargées par Gradle depuis Google Maven et Maven Central à la première compilation.

## Modules

| Module | Rôle |
|---|---|
| `:core` | Règles du jeu (port de `Packages/ChessCore`) : positions, coups légaux, SAN, PGN, pendule, problèmes, leçons, coach, missions. Kotlin pur, sans Android. Lit `puzzles.json` du projet iOS, sans le copier. |
| `:engine` | Stockfish 17.1 compilé par le NDK à partir des sources du projet iOS (`ChessArena/Engine/Stockfish`), inchangées, avec son réseau NNUE embarqué. arm64-v8a seulement. |
| `:network` | Client de l'API (OkHttp, kotlinx.serialization), interrogation longue, en-tête `User-Agent`. Kotlin pur. |
| `:common` | Thème, composants, pièces dessinées, échiquier, sons synthétisés, réglages, historique local, contrat de navigation entre modules. |
| `:feature:play` | Partie contre l'ordinateur et à deux sur l'appareil, pendules, historique, relecture, export PGN. |
| `:feature:online` | Compte, appariement classé, invitations, amis, messages, défis, tournois, signalement, blocage, suppression de compte, classement. |
| `:feature:learn` | Analyse des parties, problèmes tactiques, leçons, statistiques, missions, succès, coach, rappel quotidien. |
| `:app` | Application : onglets, navigation, accueil, profil et réglages, licences. |

Les modules de fonctionnalités ne se connaissent pas : ils passent par `AppNavigator`, `BannerCenter` et
`AppEvents` (dans `:common`), câblés par `:app`. Tous les textes sont dans les `strings.xml` (français par
défaut, prêts pour la traduction ; préfixes `play_`, `online_`, `learn_`, `app_`).

Cas particuliers de la traduction :
- Les textes des onze leçons et les 52 noms d'ouvertures restent écrits dans le catalogue de `:core` (repris de
  l'application iOS), mais l'écran les lit dans `feature/learn/src/main/res/values/content.xml`, sous des noms
  calculés (`ContentTexts.kt`). `ContentTextsTest` échoue si ce fichier ne suit plus le catalogue ; il écrit la
  version attendue dans `feature/learn/build/content.xml`, à recopier.
- Les énoncés de `puzzles.json` ne contiennent pas de texte ; les thèmes sont traduits par `strings.xml`.
- Restent en dur, volontairement : les prénoms des adversaires virtuels, les noms propres (« Stockfish ») et les
  messages d'erreur internes écrits dans le journal.

## Compiler et installer

```bash
cd android
./gradlew :app:assembleDebug            # APK : app/build/outputs/apk/debug/app-debug.apk (≈ 110 Mo, réseau NNUE compris)
./gradlew :app:installDebug             # sur l'émulateur ou l'appareil arm64 branché
```

La première compilation construit Stockfish (quelques minutes).

## Variante de publication (release)

La variante `release` est réduite par R8 (code et ressources). Règles : `app/proguard-rules.pro` et
`engine/consumer-rules.pro` (pont JNI de Stockfish).

```bash
./gradlew :app:bundleRelease     # app/build/outputs/bundle/release/app-release.aab (≈ 73 Mo)
```

Sans `android/keystore.properties`, le lot se compile mais **n'est pas signé** : Google Play le refusera.
Le fichier de correspondance R8 (pour décoder les traces d'erreur) est dans
`app/build/outputs/mapping/release/mapping.txt` ; il est aussi inclus dans le lot.

### Clé d'envoi (à créer par le titulaire)

Aucune clé n'existe dans le projet. Pour en créer une, **hors du dépôt** (keytool demande les mots de passe
et l'identité ; les conserver précieusement, avec une copie du fichier) :

```bash
keytool -genkeypair -v -keystore "$HOME/cavalier-emeraude-upload.jks" -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Puis créer `android/keystore.properties` (exclu par `.gitignore`, à ne jamais committer), avec ces quatre
lignes à compléter :

```properties
storeFile=
storePassword=
keyAlias=
keyPassword=
```

`storeFile` est le chemin absolu du fichier `.jks`, `keyAlias` l'alias donné à keytool (`upload` ci-dessus).
Avec ce fichier, `:app:bundleRelease` produit un lot signé. Dans Play Console, activer la signature
d'application par Google Play : cette clé ne sert alors qu'à l'envoi.

### Essayer la variante réduite

La variante `essai` contient le même code réduit que `release`, mais elle est signée avec la clé de
développement et peut joindre un serveur local en HTTP (`app/src/essai`). Elle n'est jamais publiée.

```bash
./gradlew :app:installEssai -Pchessarena.apiBaseUrl=http://10.0.2.2:8090
```

### Valeurs vérifiées pour Google Play (29/12/2026)

| Point | Valeur |
|---|---|
| `versionCode` / `versionName` | 1 / 1.0.0 (augmenter `versionCode` à chaque envoi) |
| `targetSdk` / `minSdk` | 36 / 26 |
| ABI | arm64-v8a seulement (les appareils 32 bits ne verront pas l'application) |
| Pages mémoire de 16 Ko | les trois bibliothèques natives sont alignées sur 16 Ko |
| Autorisations | INTERNET, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, VIBRATE ; depuis l'ajout de Firebase Cloud Messaging (31/12/2026) : ACCESS_NETWORK_STATE, WAKE_LOCK, `com.google.android.c2dm.permission.RECEIVE` |
| Taille | AAB 73 Mo, dont Stockfish et son réseau NNUE : 88 Mo avant compression |

## Variables

Aucun secret dans le code ni dans le dépôt. Les réglages se passent en `-Pnom=valeur`, dans
`gradle.properties` ou dans `local.properties` :

| Propriété | Défaut | Rôle |
|---|---|---|
| `chessarena.apiBaseUrl` | `https://chessarena.matthieu-lebihan.fr` | Adresse du serveur. Vide : le jeu en ligne affiche « serveur non configuré ». |
| `chessarena.googleClientId` | réglé dans `gradle.properties` | Identifiant client OAuth Google pour Android (valeur publique). Vide : pas de bouton Google. |
| `chessarena.sourceUrl` | vide | Adresse du dépôt public du code source, affichée dans l'écran des licences. |
| `chessarena.firebaseProjectId`, `chessarena.firebaseAppId`, `chessarena.firebaseApiKey`, `chessarena.firebaseSenderId` | vides | Projet Firebase des notifications distantes (valeurs publiques). Si l'une est vide : Firebase n'est pas initialisé, aucun réglage de notification distante n'est affiché. |

Essai contre un serveur local (l'émulateur joint la machine hôte par `10.0.2.2` ; le HTTP en clair n'est
autorisé que dans la variante debug) :

```bash
cd server && PORT=8090 sh bin/serve.sh
cd android && ./gradlew :app:installDebug -Pchessarena.apiBaseUrl=http://10.0.2.2:8090
```

En développement, le serveur écrit les e-mails (codes de vérification) dans `server/var/mail`.

## Notifications distantes (push)

Contrat commun avec le serveur et iOS : `../docs/NOTIFICATIONS.md`. État au 31/12/2026 : **écrit et testé
par des tests unitaires, jamais reçu sur un appareil** : il n'existe ni projet Firebase ni réglage serveur.

- Code : `feature/online/.../push/` (`PushMessage.kt` : logique pure ; `PushModel.kt` : réglages et
  `PUT`/`DELETE /me/devices` ; `FirebasePush.kt` : Firebase, service de réception, notification) et
  `ui/PushSettingsSection.kt` (carte « Notifications en ligne » de l'onglet Profil).
- Firebase est initialisé **à la main** (`FirebaseOptions`) à partir des quatre propriétés
  `chessarena.firebase*` : pas de `google-services.json`, pas de plugin `com.google.gms.google-services`.
  Les valeurs se lisent dans le `google-services.json` que donne la console Firebase : `project_id`,
  `mobilesdk_app_id`, `current_key`, `project_number`.
- La carte de réglages n'apparaît que si les quatre propriétés sont renseignées, que le joueur est connecté
  et que `/health` annonce `push.android`. L'autorisation POST_NOTIFICATIONS n'est demandée qu'à
  l'activation de l'interrupteur « Notifications », jamais au lancement.
- Le serveur n'envoie que des données ; l'application construit la notification (un canal par famille) et
  un appui ouvre la conversation, la liste d'amis ou la partie. Au premier plan, messages, demandes d'ami
  et défis ne font pas de notification du système (bannières et alerte de l'application) ; exception
  Android : pendant une partie en ligne, où l'alerte « Défi reçu » est retenue, le défi garde sa notification.
- L'appareil est retiré du serveur (`DELETE`) à la déconnexion, quand tout est coupé (interrupteur général
  ou les quatre familles) et quand le système refuse les notifications ; `families` n'est jamais envoyé vide.
- Licences : `firebase-messaging` est sous Apache 2.0, mais il embarque les bibliothèques
  `play-services-*` (base, basement, tasks, cloud-messaging, stats), sous « Android Software Development
  Kit License », non libre. **À trancher par le titulaire** au regard de la GPL-3.0 de l'application.
- Google Play, « Sécurité des données » : FCM traite un identifiant d'installation Firebase et le jeton
  d'enregistrement ; à déclarer quand les notifications seront activées.

## Tests

```bash
./gradlew test                                  # tous les tests unitaires (JVM)
./gradlew :engine:connectedDebugAndroidTest     # Stockfish réel, sur émulateur ou appareil arm64
```

Résultats du 31/12/2026 (296 tests, 0 échec) :

| Module | Tests | Contenu |
|---|---|---|
| `:core` | 93 | les 89 tests de ChessCore portés (perft sur six positions compris) + 4 de compatibilité avec le format JSON de l'application iOS |
| `:network` | 14 | requêtes, erreurs, `User-Agent`, interrogation longue (serveur simulé) |
| `:engine` | 2 + 6 sur appareil | analyse des réponses UCI ; sur appareil : recherche, mat, MultiPV, niveau, arrêt |
| `:common` | 17 | suivi des pièces de l'échiquier, pendule affichée, notation française, sons, réglages, historique |
| `:feature:play` | 40 | déroulement d'une partie, ordinateur (répertoire, déviation), annulation, nulle, drapeau, reprise, explication des coups |
| `:feature:online` | 86 | compte, session de partie en ligne, boîte de réception, connexion Google (PKCE), messages d'erreur, liens d'invitation, notifications distantes (message reçu → texte et écran, sourdine, enregistrement de l'appareil) |
| `:feature:learn` | 44 | progression, missions et succès, analyse, coach, statistiques, rappels, concordance des textes de leçons avec les ressources |

Il n'y a pas de tests d'interface automatisés : les écrans ont été vérifiés à la main sur l'émulateur (voir
la section Android de `../TASKS.md` pour le détail de ce qui a été vérifié ou non).

## Connexions Google et Apple

- **Google** : code d'autorisation + PKCE dans un onglet personnalisé, puis `POST /auth/google`.
  Le bouton n'apparaît que si `chessarena.googleClientId` est renseigné **et** si le serveur annonce Google.
  L'identifiant est réglé dans `gradle.properties` (valeur publique) : client OAuth de type Android du projet
  Google Cloud « ChessArena », paquet `fr.matthieu_lebihan.echecs`, empreinte SHA-1 de la clé de signature
  d'application de Google Play, schéma d'URI personnalisé activé (paramètres avancés du client).
  Le serveur doit accepter cet identifiant comme audience (`GOOGLE_CLIENT_IDS`, séparés par des virgules) : fait sur o2switch le 29/12/2026.
  Vérifié le 29/12/2026 : bouton affiché sur l'émulateur, Google accepte l'identifiant et l'adresse de retour
  et refuse une adresse fausse. Connexion complète jamais menée à son terme sur Android.
- **Apple** : pas de bouton. Sur Android, « Se connecter avec Apple » passe par le Web et demande un
  identifiant de service Apple, une adresse de retour https et une évolution du serveur. Un compte créé avec
  Apple sur iPhone ne peut donc pas encore se connecter sur Android.

## Ce qu'il reste pour publier sur Google Play

1. Décisions du titulaire, communes avec l'App Store : dépôt public du code (GPL-3.0), contact d'assistance.
2. Compte développeur Google Play (payant, vérification d'identité).
3. Clé d'envoi à créer par le titulaire et `keystore.properties` (voir « Variante de publication ») ; la
   configuration de signature et la réduction du code (R8) sont en place et essayées sur émulateur.
4. Client OAuth Google pour Android, puis essai réel de la connexion ; décision sur la connexion Apple.
5. Liens d'invitation en https (App Links) : aujourd'hui seul `chessarena://invite/CODE` ouvre l'application.
6. Essais sur de vrais téléphones (tailles d'écran, Android 8 à 16, TalkBack, sons, vibrations, notifications).
7. Fiche Play Store : captures, description, classification du contenu, formulaire « Sécurité des données »
   (compte, e-mail, messages entre amis, suppression de compte dans l'application et page web de suppression).
8. Envoi du lot `app-release.aab` signé ; l'ABI x86_64 n'est pas compilée (inutile sur
   téléphone, nécessaire seulement pour un émulateur Intel).
