# Notifications distantes (push)

État au 31/12/2026 : **écrit et testé en local, jamais envoyé à un vrai appareil.** Il manque la clé APNs
(iOS) et le projet Firebase (Android) ; tant qu'ils ne sont pas renseignés, le serveur annonce
`push.ios = false` / `push.android = false` et les applications ne demandent aucune autorisation.

## Ce qui est signalé

| Type (`kind`)    | Déclencheur côté serveur                                   | Destinataire        |
|------------------|------------------------------------------------------------|---------------------|
| `message`        | `POST /friends/{id}/messages`                              | l'ami               |
| `friend_request` | `POST /friends` (demande créée, pas l'acceptation croisée) | le joueur demandé   |
| `friend_accept`  | `POST /friends/{id}/accept`                                | l'auteur de la demande |
| `challenge`      | `POST /friends/{id}/challenge`                             | l'ami défié         |
| `challenge_accept` | `POST /challenges/{id}/accept`                           | l'auteur du défi    |
| `your_turn`      | `POST /games/{id}/move`, partie toujours en cours          | l'adversaire, **seulement s'il n'a fait aucune requête depuis 60 s** |

Réglages : quatre familles que le joueur peut couper, par appareil : `message`, `friend`
(`friend_request`, `friend_accept`), `challenge` (`challenge`, `challenge_accept`), `your_turn`.

## API (préfixe `/api/v1`, jeton de session requis)

`GET /health` (public) gagne `"push": {"ios": bool, "android": bool}`.

`PUT /me/devices` — enregistre ou met à jour l'appareil courant (idempotent, à rappeler à chaque
lancement connecté, à chaque nouveau jeton et à chaque changement de réglage) :

```json
{
  "token": "<jeton APNs en hexadécimal, ou jeton d'enregistrement FCM>",
  "platform": "ios" | "android",
  "environment": "production" | "sandbox",
  "families": ["message", "friend", "challenge", "your_turn"]
}
```

- `environment` : iOS seulement (`sandbox` pour une construction de développement) ; ignoré sur Android.
- `families` : familles **activées** ; liste vide = appareil enregistré mais muet.
- Réponse `{"ok": true}`. Erreurs 422 : `invalid_device` (jeton vide, > 4096 caractères, plate-forme ou famille inconnue).
- Un jeton déjà enregistré pour un autre compte change de propriétaire (même téléphone, autre compte).
- Au plus 10 appareils par compte : le plus ancien est retiré.

`DELETE /me/devices` avec `{"token": "…"}` — à appeler **avant** `POST /auth/logout`. Réponse `{"ok": true}` même si le jeton est inconnu.

La suppression du compte efface ses appareils. Un jeton refusé par Apple ou Google comme périmé est effacé.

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

Textes français de référence (les applications doivent porter exactement ces clés ; `%1$s`/`%2$s` sur
Android, `%1$@`/`%2$@` sur iOS) :

- `push_friend_request_title` = « Demande d'ami » ; `push_friend_request_body` = « %1 veut t'ajouter en ami. »
- `push_friend_accept_title` = « Nouvel ami » ; `push_friend_accept_body` = « %1 a accepté ta demande. »
- `push_challenge_title` = « Défi reçu » ; `push_challenge_body` = « %1 te défie en %2. »
- `push_challenge_accept_title` = « Défi accepté » ; `push_challenge_accept_body` = « %1 a accepté ton défi : la partie commence. »
- `push_your_turn_title` = « À toi de jouer » ; `push_your_turn_body` = « %1 a joué. »

Données jointes (toutes des chaînes), pour ouvrir le bon écran au toucher :

| Champ         | Présent pour                         | Écran à ouvrir |
|---------------|--------------------------------------|----------------|
| `kind`        | toujours                             | |
| `userId`      | toujours (l'autre joueur)            | `message` → conversation ; `friend_*` → liste d'amis |
| `challengeId` | `challenge`                          | liste d'amis / défis reçus |
| `gameId`      | `challenge_accept`, `your_turn`      | la partie en ligne |

- **APNs** : `aps.alert` avec `title-loc-key`/`loc-key`/`loc-args` (ou `title`/`body` pour `message`),
  `aps.sound = "default"`, `aps.thread-id = kind`, et les données à la racine de la charge utile.
  En-têtes `apns-topic` = identifiant de bundle, `apns-push-type: alert`.
- **FCM (HTTP v1)** : `message.notification` absent ; tout passe par `message.data` (`kind`, `userId`, …,
  plus `titleKey`, `bodyKey`, `bodyArgs` — tableau JSON encodé en chaîne — ou `title`/`body` pour
  `message`) avec `android.priority = "high"`. L'application construit elle-même la notification :
  c'est ce qui permet de la taire quand l'écran concerné est déjà ouvert.

## Quand l'application est au premier plan

Les applications signalent déjà elles-mêmes, par leur relève de la boîte de réception, les messages, les
demandes d'ami et les défis reçus : au premier plan, pas de notification du système pour `message`,
`friend_request` ni `challenge` (elle ferait doublon). `your_turn` se tait si la partie `gameId` est à
l'écran. `friend_accept` et `challenge_accept` s'affichent.

## Réglages du serveur (`.env`)

```
# iOS : clé APNs (.p8) du compte Apple Developer, hors du dossier public, chmod 600.
APNS_TEAM_ID=
APNS_KEY_ID=
APNS_PRIVATE_KEY_FILE=
APNS_BUNDLE_ID=            # vide : premier identifiant de APPLE_CLIENT_IDS
# Android : fichier JSON du compte de service Firebase (rôle « Firebase Cloud Messaging API »), chmod 600.
FCM_SERVICE_ACCOUNT_FILE=
```

L'envoi part **après** la réponse HTTP quand PHP le permet (`fastcgi_finish_request` ou
`litespeed_finish_request`), sinon juste avant ; chaque envoi est limité à 4 s et un échec n'est jamais
renvoyé au joueur qui a déclenché la notification.
