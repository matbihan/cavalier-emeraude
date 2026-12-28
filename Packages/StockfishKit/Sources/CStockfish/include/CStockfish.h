#ifndef CSTOCKFISH_H
#define CSTOCKFISH_H

#ifdef __cplusplus
extern "C" {
#endif

/// Démarre le moteur Stockfish dans un fil dédié. Sans effet s'il tourne déjà.
void sf_start(void);

/// Envoie une ligne de commande UCI au moteur (sûr depuis n'importe quel fil).
void sf_send(const char *line);

/// Attend la prochaine ligne produite par le moteur. La chaîne est allouée avec malloc
/// et doit être libérée par l'appelant. Renvoie NULL quand le moteur s'est arrêté.
char *sf_read_line(void);

#ifdef __cplusplus
}
#endif

#endif
