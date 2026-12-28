package fr.matthieu_lebihan.echecs.play

import fr.matthieu_lebihan.echecs.common.design.frenchSAN
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameError
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PlayedMove
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.engine.EngineLine
import fr.matthieu_lebihan.echecs.engine.EngineScore
import kotlin.math.max
import kotlin.math.pow

/**
 * Explication chiffrée d'un coup du joueur : qualité d'après la perte d'espérance de gain mesurée
 * par Stockfish. Méthode documentée dans docs/ARCHITECTURE.md, « Explication des coups ».
 */
data class MoveFeedback(
    val grade: MoveQuality,
    /** Coup joué, en notation française. */
    val playedSAN: String,
    /** Meilleur coup selon Stockfish, s'il diffère du coup joué. */
    val bestSAN: String?,
    /** Début de la variante principale de Stockfish (notation française), tel que renvoyé par le moteur. */
    val bestLine: List<String>,
    /** Écart d'évaluation en pions entre le meilleur coup et le coup joué (≥ 0). */
    val pawnLoss: Double,
    /** Évaluation avant le coup, en pions, du point de vue du joueur (bornée à ±20). */
    val evaluationBefore: Double,
    /** Profondeur de la recherche dont viennent l'évaluation et la variante. */
    val depth: Int,
) {
    /** Forme du message affiché au joueur. */
    enum class MessageKind {
        /** Le coup joué est le premier choix du moteur. */
        firstChoice,

        /** Le coup coûte cher en pions mais ne change presque pas l'issue attendue. */
        decided,

        /** Le coup est presque aussi fort que le meilleur. */
        close,

        /** Le coup perd une part sensible de l'espérance de gain. */
        costly,
    }

    /**
     * Vrai quand le coup coûte au moins un pion d'évaluation sans presque changer l'espérance de gain :
     * la partie était déjà décidée (gagnée ou perdue), la qualité « Bon » serait trompeuse.
     */
    val isCostlyInDecidedPosition: Boolean
        get() = bestSAN != null && pawnLoss >= 1 && (grade == MoveQuality.excellent || grade == MoveQuality.good)

    val messageKind: MessageKind
        get() = when {
            bestSAN == null -> MessageKind.firstChoice
            isCostlyInDecidedPosition -> MessageKind.decided
            grade == MoveQuality.excellent || grade == MoveQuality.good -> MessageKind.close
            else -> MessageKind.costly
        }

    companion object {
        /** Profondeur de recherche utilisée pour les deux évaluations comparées. */
        const val analysisDepth = 12

        /**
         * Espérance de gain (entre 0 et 1) associée à une évaluation en centipions : courbe logistique
         * de même forme que la formule Elo, 1 / (1 + 10^(−cp / 400)).
         */
        fun expectedScore(score: EngineScore): Double = 1 / (1 + 10.0.pow(-score.clampedCentipawns / 400.0))

        fun grade(best: EngineScore, played: EngineScore): MoveQuality =
            MoveQuality(expectedLoss = expectedScore(best) - expectedScore(played))

        /**
         * @param before position avant le coup.
         * @param best meilleure ligne de Stockfish dans `before`.
         * @param playedScore évaluation de la position après le coup joué, du point de vue du joueur.
         */
        operator fun invoke(played: PlayedMove, before: Position, best: EngineLine, playedScore: EngineScore): MoveFeedback {
            val isBest = best.moves.firstOrNull() == played.move.uci

            // Conversion de la variante UCI du moteur en notation lisible, sans rien y ajouter.
            val line = ArrayList<String>()
            val game = Game(before)
            for (uci in best.moves.take(5)) {
                val move = Move(uci) ?: break
                val step = try {
                    game.play(move)
                } catch (_: GameError) {
                    break
                }
                line.add(frenchSAN(step.san))
            }

            return MoveFeedback(
                grade = if (isBest) MoveQuality.excellent else grade(best.score, playedScore),
                playedSAN = frenchSAN(played.san),
                bestSAN = if (isBest) null else line.firstOrNull(),
                bestLine = line,
                pawnLoss = max(0.0, (best.score.clampedCentipawns - playedScore.clampedCentipawns) / 100.0),
                evaluationBefore = best.score.clampedCentipawns / 100.0,
                depth = best.depth,
            )
        }
    }
}

/** Même évaluation, vue par l'autre camp. */
internal val EngineScore.negated: EngineScore
    get() = when (this) {
        is EngineScore.Centipawns -> EngineScore.Centipawns(-value)
        is EngineScore.Mate -> EngineScore.Mate(-moves)
    }
