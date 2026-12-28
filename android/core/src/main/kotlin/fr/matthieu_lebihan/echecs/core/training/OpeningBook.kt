package fr.matthieu_lebihan.echecs.core

/**
 * Petit répertoire d'ouvertures : nom français d'après les premiers coups (notation SAN).
 * Le nom retenu est celui de la plus longue suite connue qui commence la partie.
 */
object OpeningBook {
    data class Entry(val name: String, val moves: List<String>)

    private val table: List<Pair<String, String>> = listOf(
        "Ouverture du pion roi" to "e4",
        "Partie ouverte" to "e4 e5",
        "Partie du cavalier roi" to "e4 e5 Nf3",
        "Partie espagnole" to "e4 e5 Nf3 Nc6 Bb5",
        "Espagnole, défense Morphy" to "e4 e5 Nf3 Nc6 Bb5 a6",
        "Espagnole, défense berlinoise" to "e4 e5 Nf3 Nc6 Bb5 Nf6",
        "Partie italienne" to "e4 e5 Nf3 Nc6 Bc4",
        "Italienne, Giuoco Piano" to "e4 e5 Nf3 Nc6 Bc4 Bc5",
        "Défense des deux cavaliers" to "e4 e5 Nf3 Nc6 Bc4 Nf6",
        "Partie écossaise" to "e4 e5 Nf3 Nc6 d4",
        "Partie des quatre cavaliers" to "e4 e5 Nf3 Nc6 Nc3 Nf6",
        "Défense Petrov" to "e4 e5 Nf3 Nf6",
        "Défense Philidor" to "e4 e5 Nf3 d6",
        "Gambit du roi" to "e4 e5 f4",
        "Partie viennoise" to "e4 e5 Nc3",
        "Ouverture du fou" to "e4 e5 Bc4",
        "Partie du centre" to "e4 e5 d4",
        "Défense sicilienne" to "e4 c5",
        "Sicilienne, variante Alapine" to "e4 c5 c3",
        "Sicilienne fermée" to "e4 c5 Nc3",
        "Sicilienne ouverte" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4",
        "Sicilienne, variante Najdorf" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6",
        "Sicilienne, variante du dragon" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 g6",
        "Défense française" to "e4 e6",
        "Française, variante d'avance" to "e4 e6 d4 d5 e5",
        "Française, variante d'échange" to "e4 e6 d4 d5 exd5",
        "Défense Caro-Kann" to "e4 c6",
        "Caro-Kann, variante d'avance" to "e4 c6 d4 d5 e5",
        "Défense scandinave" to "e4 d5",
        "Défense Alekhine" to "e4 Nf6",
        "Défense Pirc" to "e4 d6 d4 Nf6",
        "Défense moderne" to "e4 g6",
        "Défense Nimzowitsch" to "e4 Nc6",
        "Ouverture du pion dame" to "d4",
        "Jeu du pion dame" to "d4 d5",
        "Gambit dame" to "d4 d5 c4",
        "Gambit dame accepté" to "d4 d5 c4 dxc4",
        "Gambit dame refusé" to "d4 d5 c4 e6",
        "Défense slave" to "d4 d5 c4 c6",
        "Système de Londres" to "d4 d5 Bf4",
        "Système de Londres" to "d4 Nf6 Bf4",
        "Défense indienne" to "d4 Nf6",
        "Attaque Trompowsky" to "d4 Nf6 Bg5",
        "Défense est-indienne" to "d4 Nf6 c4 g6 Nc3 Bg7",
        "Défense Grünfeld" to "d4 Nf6 c4 g6 Nc3 d5",
        "Défense nimzo-indienne" to "d4 Nf6 c4 e6 Nc3 Bb4",
        "Défense ouest-indienne" to "d4 Nf6 c4 e6 Nf3 b6",
        "Défense Benoni" to "d4 Nf6 c4 c5",
        "Défense hollandaise" to "d4 f5",
        "Ouverture anglaise" to "c4",
        "Ouverture Réti" to "Nf3",
        "Ouverture Bird" to "f4",
        "Ouverture Larsen" to "b3",
    )

    val entries: List<Entry> = table.map { (name, moves) -> Entry(name, moves.split(" ").filter { it.isNotEmpty() }) }

    // Première entrée conservée en cas de doublon de suite (`uniquingKeysWith: { first, _ in first }`).
    private val index: Map<String, Entry> = buildMap {
        for (entry in this@OpeningBook.entries) putIfAbsent(entry.moves.joinToString(" "), entry)
    }
    private val longest: Int = entries.maxOfOrNull { it.moves.size } ?: 0

    /** Nom de l'ouverture, ou `null` si les premiers coups ne figurent pas au répertoire. */
    fun name(forSAN: List<String>): String? = entry(forSAN)?.name

    /** Entrée du répertoire (nom et suite), pour qu'une application puisse traduire le nom à partir de la suite. */
    fun entry(forSAN: List<String>): Entry? {
        val cleaned = forSAN.take(longest).map { san -> san.filter { it != '+' && it != '#' } }
        for (length in cleaned.size downTo 1) {
            index[cleaned.take(length).joinToString(" ")]?.let { return it }
        }
        return null
    }

    fun name(game: Game): String? = entry(game)?.name

    fun entry(game: Game): Entry? =
        if (game.initialPosition.fen == Position.startFEN) entry(forSAN = game.moves.take(longest).map { it.san }) else null
}
