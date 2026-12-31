# Parties par correspondance

Écrit le 31/12/2026. Contrat entre le serveur (`CorrespondenceService`, `GameService`), iOS
(`ChessArena/Online/Correspondence.swift`, `CorrespondenceView`) et Android (`CorrespondenceScreen`,
`CorrespondenceList` dans `:network`).

## Règles

- Entre **amis** seulement, partie amicale : le classement ne change pas. Couleurs tirées au sort.
- Délai de 1 à 14 jours **par coup** (les applications proposent 1, 2, 3, 5, 7 et 14). Il repart en entier à chaque
  coup, premier coup compris.
- Délai dépassé : défaite. Avant le premier coup de chaque camp, la partie est annulée. Le constat est fait quand l'un
  des deux joueurs consulte la partie, la liste ou sa boîte de réception.
- Jusqu'à 20 parties en cours par joueur, à côté d'une éventuelle partie en direct (elles ne comptent pas dans
  `activeGameId`).
- Une proposition dure 7 jours ; 10 en attente au plus par auteur. Elle disparaît si l'amitié est retirée ou l'un des
  deux joueurs bloqué. Les parties en cours, elles, continuent.
- Nulle, abandon et annulation comme dans une partie en direct. Pas de revanche ni de coup anticipé.
- Compte supprimé : ses propositions disparaissent et ses parties en cours sont abandonnées.

## API (préfixe `/api/v1`, jeton de session requis)

| Requête | Réponse |
| --- | --- |
| `GET /correspondence` | `{games, received, sent}` : parties en cours et dix dernières terminées depuis 30 jours |
| `POST /correspondence/proposals` `{userId, daysPerMove}` | `{proposal}` |
| `POST /correspondence/proposals/{id}/accept` | `{gameId}` |
| `DELETE /correspondence/proposals/{id}` | refuse une proposition reçue, ou annule une proposition envoyée |

`proposal` = `{id, from, to, daysPerMove, expiresAt}`. Les coups, la nulle et l'abandon passent par les routes
ordinaires `/games/{id}/…`. `daysPerMove` accompagne chaque partie (`null` à la pendule). `POST /games/{id}/rematch`
répond 409 `correspondence_game`.

`GET /inbox` ajoute `correspondence: {yourTurn, received}`. **Sa présence annonce la fonction** : sans elle (serveur
plus ancien), les applications n'affichent rien.

## Stockage et compatibilité

Une partie est une ligne de `games` : `category = 'correspondence'`, `initial_ms` = le délai, `increment_ms = 0`. Aucune
colonne ajoutée. Les propositions ont leur table, `correspondence_proposals`, créée par `migrate.php`.

Les versions déjà publiées des applications ignorent les nouveaux champs et ne voient pas les propositions : elles
continuent de fonctionner, et leur joueur ne peut pas être engagé dans une partie qu'il ne saurait pas ouvrir.

## Dans les applications

- **Jouer → Parties par correspondance** : propositions reçues, « À toi de jouer » (la plus pressée d'abord), « Au tour
  de l'adversaire », propositions envoyées, terminées récemment. Relue toutes les 10 s à l'écran.
- Proposer : bouton « + » de cette liste, ou **Amis → Défier → Par correspondance**.
- Pastille : parties où l'on a le trait et propositions reçues.
- PGN : `TimeControl "1/259200"` pour trois jours par coup, sans classement.
- Notifications distantes : `correspondence`, `correspondence_accept` et `your_turn` (`docs/NOTIFICATIONS.md`).

## Limites

- Aucun rappel quand le délai va expirer, aucune notification de fin de partie.
- Une partie terminée n'entre dans l'historique et les statistiques de l'appareil que lorsque le joueur l'ouvre.
- Pas de mode vacances, pas d'analyse pendant la partie, pas d'adversaire inconnu.
