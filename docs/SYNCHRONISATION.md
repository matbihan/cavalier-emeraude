# Synchronisation de la progression

Écrit le 31/12/2026. Contrat entre le serveur (`server/src/Service/ProgressService.php`), iOS
(`ChessCore/Sync`, `ChessArena/Sync`) et Android (`:core` `sync/`, `:common` `ProgressVault`, `:feature:learn`
`StoredProgress`, `:feature:online` `ProgressSync`).

## Ce qui suit le compte

| Suit le compte | Reste sur l'appareil |
| --- | --- |
| problèmes résolus, leçons terminées, niveau des problèmes | partie en cours |
| missions du jour, jours complets, succès, tournois terminés | analyses de parties (recalculables) |
| historique des parties terminées, y compris à deux sur l'appareil | diagnostic et séance du coach (recalculés) |
| nombre d'analyses menées | réglages, pseudo local, avatar |

Sans compte, rien n'est envoyé et rien ne change. Il n'y a pas d'interrupteur : la synchronisation est active pour tout
compte ouvert, si le serveur l'annonce par `"progress": true` dans `GET /health`. Avec un serveur plus ancien,
l'application n'affiche rien et n'envoie rien ; une application plus ancienne ignore ce champ.

## Règles de fusion

La fusion est faite par le serveur, sous verrou, et refaite à l'identique par l'appareil. Elle est idempotente : une
requête renvoyée après une coupure ne change rien.

| Donnée | Deux appareils en désaccord |
| --- | --- |
| problèmes, leçons, jours complets, tournois | union des deux |
| niveau et série des problèmes | le changement le plus récent (`levelAt`) ; à date égale ou inconnue, le niveau le plus haut. Une date dans le futur est ramenée à l'heure du serveur |
| succès | union ; la date la plus ancienne. Un succès venu d'un autre appareil n'est pas annoncé une seconde fois |
| missions du jour, analyses | un compteur par appareil, additionnés. Un appareil n'augmente que le sien : rien n'est compté deux fois |
| parties | une partie terminée ne change plus : union par clé |
| suppression d'une partie | elle l'emporte toujours, même si un autre appareil renvoie la partie |

Une partie a pour clé son identifiant, ou `online-<id>` pour une partie en ligne : la même partie enregistrée par deux
appareils n'apparaît qu'une fois. « Effacer l'historique » avec un compte lié efface donc aussi le compte et les autres
appareils ; la confirmation le dit.

## Changement de compte

La progression d'un appareil appartient au premier compte synchronisé (`owner`, dans `sync.json`).

- **Première connexion** : la progression faite sans compte rejoint celle du compte. Son niveau part sans date, pour ne
  pas écraser celui du compte.
- **Déconnexion** : dernier envoi, puis tout reste sur l'appareil.
- **Autre compte** : rien n'est envoyé. Profil → Compte en ligne propose de l'ajouter à ce compte, ou de la remplacer par
  celle de ce compte (avec confirmation).
- **Compte supprimé** : effacé du serveur ; la progression reste sur l'appareil, sans propriétaire.

## Quand

À la connexion, au lancement et au retour au premier plan, avant la déconnexion, et deux secondes après une partie
terminée, un problème, une leçon, une analyse, un tournoi ou une suppression. Hors connexion, l'envoi attend la prochaine
de ces occasions. Un autre appareil ouvert au même moment ne reçoit le changement qu'à son prochain échange.

## Échange

`POST /me/progress`, authentifié, 600 par heure et par compte.

```json
{
  "device": "identifiant tiré au hasard à l'installation",
  "day": 364,
  "since": 12,
  "training": {"solved": ["p001"], "solvedFirstTry": [], "completedLessons": ["pieces"], "level": 3, "streak": 1, "levelAt": 1798700000000},
  "engagement": {"perfectDays": [363], "tournaments": [], "unlocked": {"first-game": 360}, "analyses": 2, "counters": {"playGame": 1}},
  "games": [],
  "deleted": ["clé"]
}
```

`day` : jour calendaire local compté depuis le 1er janvier 2026. `since` : dernière `revision` reçue. Au plus 50 parties
et 500 suppressions par requête.

Réponse : `revision` (à renvoyer comme `since`), `more` (il reste des parties : redemander), `training`, `engagement`
(`perfectDays`, `tournaments`, `unlocked`, et `otherAnalyses`, `otherCounters` : totaux des **autres** appareils), `games`,
`deleted`, `rejected` (parties refusées, à ne pas renvoyer). Une partie que l'appareil vient d'envoyer ne lui est pas rendue.

Une partie :

```json
{
  "key": "online-abc", "id": "uuid en minuscules", "startedAt": 1798700000000, "endedAt": 1798700300000,
  "mode": "ai | local | online", "opponent": 3, "gameId": "abc", "color": "white | black",
  "white": "Élodie", "black": "Séraphine", "pgn": "…", "plies": 42,
  "outcome": {"winner": "white | black", "reason": "checkmate"},
  "clock": {"initial": 180, "increment": 2}, "moveTimes": [1.5],
  "assists": {"hints": true, "undo": true, "threats": true, "explanations": true}
}
```

`opponent` pour `ai`, `gameId` pour `online` ; `winner` absent pour une nulle ; `endedAt`, `clock`, `moveTimes` et
`assists` facultatifs. Le serveur contrôle chaque champ et ne garde que ceux-ci. Les parties sont déclarées par
l'appareil : elles ne comptent dans aucun classement.

## Limites

- 5 000 parties par compte (suppressions comprises), 60 000 octets de PGN par partie, 200 appareils par compte.
- Les compteurs des missions ne sont gardés que deux jours de part et d'autre de la date du serveur.
- Un historique illisible sur l'appareil n'est pas pris pour une suppression : seules les suppressions faites par le
  joueur sont transmises.
- Ajouter la progression d'un appareil à un compte qui en a déjà reçu une copie peut compter deux fois les missions du
  jour et les analyses ; parties, problèmes et leçons ne sont jamais doublés.
