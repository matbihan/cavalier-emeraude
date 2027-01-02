# Notifications distantes (push)

État au 31/12/2026 :

- **Android : reçues sur émulateur** (Pixel 6, Android 15, variante réduite `essai`, serveur local), application en
  arrière-plan puis processus arrêté : message, défi, « à toi de jouer », en 0,7 à 1 s ; le toucher d'un défi et d'un
  « à toi de jouer » ouvre le bon écran. Jamais essayé sur un vrai téléphone ni depuis o2switch.
- **iOS : vues sur simulateur** (iPhone 16e, iOS 26.1), contenus produits par le serveur mais remis par `simctl push`,
  sans passer par Apple : demande d'ami, message, défi, partie par correspondance, « à toi de jouer ». **Reçue sur un
  vrai iPhone** le 31/12/2026 : envoi de test depuis o2switch, version de développement (`sandbox`). Apple accepte la clé
  en `production`, mais aucune version de l'App Store ne contient encore les notifications.

L'application iOS déclare l'environnement APNs (`sandbox` ou `production`) d'après son profil de signature, pas d'après
la configuration de compilation : une version *Release* installée depuis Xcode reçoit un jeton de développement.

Tant qu'une clé n'est pas renseignée, le serveur annonce `push.ios = false` ou `push.android = false` et
l'application ne demande aucune autorisation.

Sur Android, Firebase a été écarté le 31/12/2026 (décision de l'éditeur) : `firebase-messaging` embarque des
bibliothèques `play-services-*` non libres, dans une application sous GPL-3.0. L'application utilise **UnifiedPush**
(Apache 2.0) et son distributeur embarqué, qui s'adresse directement aux services Google Play du téléphone ; le
serveur envoie du **Web Push** standard (RFC 8030, 8291 et 8292) à `fcm.googleapis.com`. Ni projet Firebase, ni
compte de service. Sur un téléphone sans services Google Play, les réglages ne sont pas affichés.

## Ce qui est signalé

| Type (`kind`)    | Déclencheur côté serveur                                   | Destinataire        |
|------------------|------------------------------------------------------------|---------------------|
| `message`        | `POST /friends/{id}/messages`                              | l'ami               |
| `friend_request` | `POST /friends` (demande créée, pas l'acceptation croisée) | le joueur demandé   |
| `friend_accept`  | `POST /friends/{id}/accept`                                | l'auteur de la demande |
| `challenge`      | `POST /friends/{id}/challenge`                             | l'ami défié         |
| `challenge_accept` | `POST /challenges/{id}/accept`                           | l'auteur du défi    |
| `your_turn`      | `POST /games/{id}/move`, partie toujours en cours          | l'adversaire, **seulement s'il n'a fait aucune requête depuis 60 s** (25 s par correspondance) |
| `correspondence` | `POST /correspondence/proposals`                             | l'ami à qui la partie est proposée |
| `correspondence_accept` | `POST /correspondence/proposals/{id}/accept`         | l'auteur de la proposition |

Réglages : quatre familles que le joueur peut couper, par appareil : `message`, `friend`
(`friend_request`, `friend_accept`), `challenge` (`challenge`, `challenge_accept`,
`correspondence`, `correspondence_accept`), `your_turn`.

## API (préfixe `/api/v1`, jeton de session requis)

`GET /health` (public) gagne `"push": {"ios": bool, "android": bool, "webPushKey": string|null}`. `webPushKey`
est la clé publique du serveur (VAPID, base64url), que l'application Android présente pour s'abonner.

`PUT /me/devices` — enregistre ou met à jour l'appareil courant (idempotent, à rappeler à chaque
lancement connecté, à chaque nouveau jeton et à chaque changement de réglage) :

```json
{
  "token": "<jeton APNs en hexadécimal, ou adresse de l'abonnement Web Push>",
  "keys": {"p256dh": "<clé publique de l'appareil>", "auth": "<secret de l'appareil>"},
  "platform": "ios" | "android",
  "environment": "production" | "sandbox",
  "families": ["message", "friend", "challenge", "your_turn"]
}
```

- L'appareil suit la session qui l'enregistre : déconnexion, « Déconnecter mes autres appareils », changement de mot de passe ou session expirée, et il n'est plus prévenu. Un appareil enregistré avant ce lien (serveur d'avant le 02/01/2027) reste prévenu jusqu'à son prochain enregistrement, ou jusqu'à la fermeture des sessions du compte.
- `environment` : iOS seulement (`sandbox` pour une construction de développement) ; ignoré sur Android.
- `keys` : Android seulement, obligatoire ; valeurs en base64url. L'adresse doit commencer par
  `https://fcm.googleapis.com/fcm/send/` ou `/wp/` : le serveur l'appelle, il n'accepte donc aucune autre destination.
- `families` : familles **activées** ; liste vide = appareil enregistré mais muet.
- Réponse `{"ok": true}`. Erreurs 422 : `invalid_device` (jeton vide, > 4096 caractères, plate-forme ou famille inconnue, abonnement Android refusé).
- Un jeton déjà enregistré pour un autre compte change de propriétaire (même téléphone, autre compte).
- Au plus 10 appareils par compte : le plus ancien est retiré.

`DELETE /me/devices` avec `{"token": "…"}` — à appeler **avant** `POST /auth/logout`. Réponse `{"ok": true}` même si le jeton est inconnu.

La suppression du compte efface ses appareils. Un jeton refusé par Apple ou Google comme périmé est effacé,
sauf s'il a été enregistré depuis moins de 10 minutes : Google répond « expiré » (410) pendant les premières secondes
d'un abonnement neuf (constaté le 31/12/2026).

## Contenu envoyé

Le texte est résolu **dans l'application** à partir de clés, pour rester traduisible.

| `kind`             | Clé du titre                  | Clé du corps                 | Arguments du corps |
|--------------------|-------------------------------|------------------------------|--------------------|
| `message`          | — (titre = pseudo de l'ami)   | — (corps = message, 140 car. au plus) | |
| `friend_request`   | `push_friend_request_title`   | `push_friend_request_body`   | pseudo |
| `friend_accept`    | `push_friend_accept_title`    | `push_friend_accept_body`    | pseudo |
| `challenge`        | `push_challenge_title`        | `push_challenge_body`        | pseudo, cadence (« 5+3 ») |
| `challenge_accept` | `push_challenge_accept_title` | `push_challenge_accept_body` | pseudo |
| `your_turn`        | `push_your_turn_title`        | `push_your_turn_body`        | pseudo de l'adversaire |
| `correspondence`   | `push_correspondence_title`   | `push_correspondence_body`   | pseudo, jours par coup |
| `correspondence_accept` | `push_correspondence_accept_title` | `push_correspondence_accept_body` | pseudo |

Textes français de référence (les applications doivent porter exactement ces clés ; `%1$s`/`%2$s` sur
Android, `%1$@`/`%2$@` sur iOS) :

- `push_friend_request_title` = « Demande d'ami » ; `push_friend_request_body` = « %1 veut t'ajouter en ami. »
- `push_friend_accept_title` = « Nouvel ami » ; `push_friend_accept_body` = « %1 a accepté ta demande. »
- `push_challenge_title` = « Défi reçu » ; `push_challenge_body` = « %1 te défie en %2. »
- `push_challenge_accept_title` = « Défi accepté » ; `push_challenge_accept_body` = « %1 a accepté ton défi : la partie commence. »
- `push_your_turn_title` = « À toi de jouer » ; `push_your_turn_body` = « %1 a joué. »
- `push_correspondence_title` = « Partie par correspondance » ; `push_correspondence_body` = « %1 te propose une partie : %2 j par coup. »
- `push_correspondence_accept_title` = « Partie acceptée » ; `push_correspondence_accept_body` = « %1 a accepté ta partie par correspondance. »

Données jointes (toutes des chaînes), pour ouvrir le bon écran au toucher :

| Champ         | Présent pour                         | Écran à ouvrir |
|---------------|--------------------------------------|----------------|
| `kind`        | toujours                             | |
| `userId`      | toujours (l'autre joueur)            | `message` → conversation ; `friend_*` → liste d'amis ; `correspondence` → liste des parties par correspondance |
| `challengeId` | `challenge`                          | liste d'amis / défis reçus |
| `gameId`      | `challenge_accept`, `correspondence_accept`, `your_turn` | la partie en ligne |

- **APNs** : `aps.alert` avec `title-loc-key`/`loc-key`/`loc-args` (ou `title`/`body` pour `message`),
  `aps.sound = "default"`, `aps.thread-id = kind`, et les données à la racine de la charge utile.
  En-têtes `apns-topic` = identifiant de bundle, `apns-push-type: alert`.
- **Web Push** : un objet JSON dont toutes les valeurs sont des chaînes (`kind`, `userId`, …, plus `titleKey`,
  `bodyKey`, `bodyArgs` — tableau JSON encodé en chaîne — ou `title`/`body` pour `message`), chiffré pour l'appareil
  (`aes128gcm`), avec `Urgency: high` et `TTL: 3600`. L'application construit elle-même la notification : c'est ce
  qui permet de la taire quand l'écran concerné est déjà ouvert.

## Quand l'application est au premier plan

Les applications signalent déjà elles-mêmes, par leur relève de la boîte de réception, les messages, les
demandes d'ami, les défis et les parties par correspondance proposées : au premier plan, pas de notification du système pour `message`,
`friend_request`, `challenge` ni `correspondence` (elle ferait doublon). `your_turn` se tait si la partie `gameId` est à
l'écran. `friend_accept`, `challenge_accept` et `correspondence_accept` s'affichent.

## Réglages du serveur (`.env`)

```
# iOS : clé APNs (.p8) du compte Apple Developer, hors du dossier public, chmod 600.
APNS_TEAM_ID=
APNS_KEY_ID=
APNS_PRIVATE_KEY_FILE=
APNS_BUNDLE_ID=            # vide : premier identifiant de APPLE_CLIENT_IDS
# Android : clé privée Web Push, créée sur le serveur par « php bin/web-push-key.php /chemin/web-push.pem ».
WEB_PUSH_PRIVATE_KEY_FILE=
```

L'envoi part **après** la réponse HTTP quand PHP le permet (`fastcgi_finish_request` ou
`litespeed_finish_request`), sinon juste avant ; chaque envoi est limité à 4 s et un échec n'est jamais
renvoyé au joueur qui a déclenché la notification.

La clé Web Push ne doit pas changer : chaque téléphone devrait alors se réabonner (prévu au lancement suivant de l'application, non essayé).
