package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.Serializable

/** Faiblesse que le coach sait reconnaître. Chacune repose sur un décompte vérifiable. */
@Serializable
enum class WeaknessKind {
    /** Pièces laissées en prise. */
    hangingPieces,

    /** Gains de matériel ou mats forcés non joués. */
    missedTactics,

    /** Roi laissé au centre. */
    kingSafety,

    /** Positions gagnantes non gagnées. */
    conversion,

    /** Phase de jeu nettement plus faible que les autres. */
    opening, middlegame, endgame,

    /** Finales de pions. */
    pawnEndings,

    /** Erreurs jouées en moins de trois secondes. */
    hastyErrors,

    /** Trop de temps dépensé dans les dix premiers coups. */
    openingTime;

    val rawValue: String get() = name

    companion object {
        operator fun invoke(rawValue: String): WeaknessKind? = entries.firstOrNull { it.name == rawValue }
    }
}

/** Renvoi vers un coup précis d'une partie analysée. */
@Serializable
data class MoveReference(val gameID: String, val ply: Int)

data class Weakness(
    val kind: WeaknessKind,
    /** Gravité de 0 à 1, pour classer les faiblesses entre elles. */
    val severity: Double,
    /** Nombre de cas relevés (coups ou parties selon la faiblesse). */
    val occurrences: Int,
    /** Taille de l'échantillon auquel `occurrences` se rapporte (parties ou coups). */
    val sample: Int,
    /**
     * Mesure propre à la faiblesse : perte moyenne d'espérance par coup pour une phase,
     * part du temps pour `openingTime`.
     */
    val measure: Double?,
    /** Coups qui illustrent la faiblesse, les plus coûteux d'abord. */
    val examples: List<MoveReference>,
) {
    val id: WeaknessKind get() = kind
}

/** Diagnostic du coach sur une série de parties analysées. Se construit avec `CoachReport(games)`. */
data class CoachReport(
    val gameCount: Int,
    val moveCount: Int,
    /** Perte moyenne d'espérance de gain par coup, toutes phases confondues. */
    val averageLoss: Double?,
    val lossByPhase: Map<GamePhase, Double>,
    val movesByPhase: Map<GamePhase, Int>,
    /** Faiblesses relevées, de la plus grave à la moins grave. Vide tant que l'échantillon est trop petit. */
    val weaknesses: List<Weakness>,
    /** Erreurs du joueur pour lesquelles le moteur proposait un autre coup, les plus coûteuses d'abord. */
    val errors: List<MoveReference>,
) {
    val isReliable: Boolean get() = gameCount >= minimumGames

    companion object {
        /** Nombre de parties analysées en dessous duquel aucune faiblesse n'est annoncée. */
        const val minimumGames = 3

        /** Temps de réflexion en dessous duquel une erreur est dite précipitée. */
        const val hastySeconds = 3.0

        private class Played(val game: CoachGame, val move: CoachMove)

        operator fun invoke(games: List<CoachGame>): CoachReport {
            val gameCount = games.size
            val all = games.flatMap { game -> game.moves.map { Played(game, it) } }
            val moveCount = all.size
            val averageLoss = if (all.isEmpty()) null else all.fold(0.0) { sum, played -> sum + played.move.expectedLoss } / all.size.toDouble()

            val lossByPhase = LinkedHashMap<GamePhase, Double>()
            val movesByPhase = LinkedHashMap<GamePhase, Int>()
            for (phase in GamePhase.entries) {
                val moves = all.filter { it.move.phase == phase }
                movesByPhase[phase] = moves.size
                if (moves.isNotEmpty()) {
                    lossByPhase[phase] = moves.fold(0.0) { sum, played -> sum + played.move.expectedLoss } / moves.size.toDouble()
                }
            }

            val ranked = all.filter { it.move.isError }.sortedByDescending { it.move.expectedLoss }
            fun references(keep: (CoachMove) -> Boolean): List<MoveReference> =
                ranked.filter { keep(it.move) }.map { MoveReference(gameID = it.game.id, ply = it.move.ply) }

            val errors = ranked.filter { it.move.betterMove != null }.map { MoveReference(gameID = it.game.id, ply = it.move.ply) }

            fun report(weaknesses: List<Weakness>) = CoachReport(
                gameCount = gameCount, moveCount = moveCount, averageLoss = averageLoss, lossByPhase = lossByPhase,
                movesByPhase = movesByPhase, weaknesses = weaknesses, errors = errors,
            )

            if (games.size < minimumGames) return report(emptyList())

            val found = ArrayList<Weakness>()
            val gameTotal = games.size.toDouble()

            // Pièces en prise, occasions manquées : au moins deux cas et un cas toutes les deux parties.
            val hung = references { it.hungPiece }
            if (hung.size >= 2 && hung.size.toDouble() / gameTotal >= 0.5) {
                found.add(
                    Weakness(
                        kind = WeaknessKind.hangingPieces, severity = minOf(1.0, hung.size.toDouble() / gameTotal / 2),
                        occurrences = hung.size, sample = games.size, measure = null, examples = hung,
                    )
                )
            }
            val missed = references { it.missedCapture || it.missedMate }
            if (missed.size >= 2 && missed.size.toDouble() / gameTotal >= 0.5) {
                found.add(
                    Weakness(
                        kind = WeaknessKind.missedTactics, severity = minOf(1.0, missed.size.toDouble() / gameTotal / 2),
                        occurrences = missed.size, sample = games.size, measure = null, examples = missed,
                    )
                )
            }

            // Roi au centre : parties d'au moins douze coups sans roque avant le douzième.
            val longGames = games.filter { it.moveCount >= CoachGame.castlingDeadline }
            val uncastled = longGames.filter { (it.castledAtMove ?: Int.MAX_VALUE) > CoachGame.castlingDeadline }
            if (uncastled.size >= 2 && uncastled.size.toDouble() / longGames.size.toDouble() >= 0.5) {
                val share = uncastled.size.toDouble() / longGames.size.toDouble()
                found.add(
                    Weakness(
                        kind = WeaknessKind.kingSafety, severity = share * 0.8, occurrences = uncastled.size,
                        sample = longGames.size, measure = null, examples = references { it.exposedKing },
                    )
                )
            }

            // Positions gagnantes non gagnées.
            val winning = games.filter { it.hadWinningPosition }
            val spoiled = winning.filter { it.result != CoachResult.win }
            if (spoiled.size >= 2 && spoiled.size.toDouble() / winning.size.toDouble() >= 0.4) {
                val ids = spoiled.map { it.id }.toSet()
                found.add(
                    Weakness(
                        kind = WeaknessKind.conversion, severity = spoiled.size.toDouble() / winning.size.toDouble(),
                        occurrences = spoiled.size, sample = winning.size, measure = null,
                        examples = ranked.filter { ids.contains(it.game.id) }
                            .map { MoveReference(gameID = it.game.id, ply = it.move.ply) },
                    )
                )
            }

            // Phase la plus faible : au moins quinze coups, perte 1,4 fois supérieure à la moyenne et d'au moins 3 %.
            // (À perte égale entre deux phases, le dictionnaire Swift n'a pas d'ordre défini ; ici la première
            // dans l'ordre ouverture, milieu de partie, finale.)
            val worst = lossByPhase.entries.filter { (movesByPhase[it.key] ?: 0) >= 15 }.maxByOrNull { it.value }
            if (averageLoss != null && worst != null && worst.value >= 0.03 && worst.value >= averageLoss * 1.4) {
                val kind = when (worst.key) {
                    GamePhase.opening -> WeaknessKind.opening
                    GamePhase.middlegame -> WeaknessKind.middlegame
                    GamePhase.endgame -> WeaknessKind.endgame
                }
                found.add(
                    Weakness(
                        kind = kind, severity = minOf(1.0, worst.value / 0.10),
                        occurrences = all.count { it.move.phase == worst.key && it.move.isError },
                        sample = movesByPhase[worst.key] ?: 0, measure = worst.value,
                        examples = references { it.phase == worst.key },
                    )
                )
            }

            // Finales de pions : au moins six coups, deux erreurs, 5 % de perte moyenne.
            val pawnMoves = all.filter { it.move.isPawnEnding }
            val pawnErrors = references { it.isPawnEnding }
            if (pawnMoves.size >= 6 && pawnErrors.size >= 2) {
                val loss = pawnMoves.fold(0.0) { sum, played -> sum + played.move.expectedLoss } / pawnMoves.size.toDouble()
                if (loss >= 0.05) {
                    found.add(
                        Weakness(
                            kind = WeaknessKind.pawnEndings, severity = minOf(1.0, loss / 0.10),
                            occurrences = pawnErrors.size, sample = pawnMoves.size, measure = loss, examples = pawnErrors,
                        )
                    )
                }
            }

            // Erreurs précipitées : parmi les erreurs chronométrées, au moins trois et la moitié jouées en moins de 3 s.
            val timedErrors = ranked.filter { it.move.seconds != null }
            val hasty = references { (it.seconds ?: Double.POSITIVE_INFINITY) < hastySeconds }
            if (hasty.size >= 3 && hasty.size.toDouble() / timedErrors.size.toDouble() >= 0.5) {
                found.add(
                    Weakness(
                        kind = WeaknessKind.hastyErrors, severity = hasty.size.toDouble() / timedErrors.size.toDouble() * 0.7,
                        occurrences = hasty.size, sample = timedErrors.size, measure = null, examples = hasty,
                    )
                )
            }

            // Temps d'ouverture : part du temps initial dépensée sur les dix premiers coups, parties avec pendule.
            val shares: List<Double> = games.mapNotNull { game ->
                val initial = game.initialSeconds
                if (initial == null || initial <= 0 || game.moveCount < 10 || !game.moves.all { it.seconds != null }) {
                    null
                } else {
                    game.moves.take(10).fold(0.0) { sum, move -> sum + (move.seconds ?: 0.0) } / initial
                }
            }
            if (shares.size >= 2) {
                val mean = shares.fold(0.0) { sum, share -> sum + share } / shares.size.toDouble()
                if (mean >= 0.3) {
                    found.add(
                        Weakness(
                            kind = WeaknessKind.openingTime, severity = minOf(1.0, mean / 0.6),
                            occurrences = shares.count { it >= 0.3 }, sample = shares.size, measure = mean,
                            examples = emptyList(),
                        )
                    )
                }
            }

            return report(found.sortedWith(compareByDescending<Weakness> { it.severity }.thenBy { it.kind.rawValue }))
        }
    }
}
