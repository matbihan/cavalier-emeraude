package fr.matthieu_lebihan.echecs.common.model

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import fr.matthieu_lebihan.echecs.common.R
import fr.matthieu_lebihan.echecs.common.design.hexColor
import fr.matthieu_lebihan.echecs.engine.SearchLimit

/** Réglage du moteur pour un niveau de difficulté. Voir docs/ARCHITECTURE.md, « Niveaux de l'ordinateur ». */
data class EngineLevel(
    /** Option « Skill Level » de Stockfish (0 à 20). */
    val skill: Int,
    val limit: SearchLimit,
    /** Probabilité de jouer une autre variante que la meilleure (parmi celles calculées par le moteur). */
    val deviationChance: Double,
)

/**
 * Adversaire virtuel original. Le style décrit un comportement réellement implémenté :
 * répertoire d'ouvertures (`repertoire`) et taux d'écarts volontaires (`EngineLevel`).
 */
data class Opponent(
    val id: Int,
    val name: String,
    val symbol: String,
    val colorHex: Long,
    /** Estimation indicative, non mesurée par des parties classées. */
    val estimatedElo: Int,
    @StringRes val personality: Int,
    @StringRes val style: Int,
    val level: EngineLevel,
    /** Lignes d'ouverture préférées, en SAN. Jouées tant que la partie les suit. */
    val repertoire: List<List<String>>,
    @StringRes val greeting: Int,
    val encouragements: List<Int>,
    @StringRes val onWin: Int,
    @StringRes val onLoss: Int,
    @StringRes val onDraw: Int,
) {
    val color: Color get() = hexColor(colorHex)

    companion object {
        fun byId(id: Int): Opponent? = all.firstOrNull { it.id == id }

        val all: List<Opponent> = listOf(
            Opponent(
                id = 1, name = "Mirabelle", symbol = "leaf.fill", colorHex = 0x6BBF59, estimatedElo = 400,
                personality = R.string.opponent_1_personality, style = R.string.opponent_1_style,
                level = EngineLevel(skill = 0, limit = SearchLimit.Depth(1), deviationChance = 0.5),
                repertoire = listOf(listOf("e4", "e5", "Nf3"), listOf("d4", "d5", "Nf3")),
                greeting = R.string.opponent_1_greeting,
                encouragements = listOf(R.string.opponent_1_encouragement_1, R.string.opponent_1_encouragement_2, R.string.opponent_1_encouragement_3),
                onWin = R.string.opponent_1_on_win, onLoss = R.string.opponent_1_on_loss, onDraw = R.string.opponent_1_on_draw,
            ),
            Opponent(
                id = 2, name = "Tomo", symbol = "paperplane.fill", colorHex = 0x4AA3DF, estimatedElo = 600,
                personality = R.string.opponent_2_personality, style = R.string.opponent_2_style,
                level = EngineLevel(skill = 0, limit = SearchLimit.Depth(1), deviationChance = 0.3),
                repertoire = listOf(listOf("Nf3", "d5", "g3"), listOf("e4", "Nf6"), listOf("d4", "Nf6")),
                greeting = R.string.opponent_2_greeting,
                encouragements = listOf(R.string.opponent_2_encouragement_1, R.string.opponent_2_encouragement_2, R.string.opponent_2_encouragement_3),
                onWin = R.string.opponent_2_on_win, onLoss = R.string.opponent_2_on_loss, onDraw = R.string.opponent_2_on_draw,
            ),
            Opponent(
                id = 3, name = "Capitaine Brisquet", symbol = "sailboat.fill", colorHex = 0xE0803A, estimatedElo = 800,
                personality = R.string.opponent_3_personality, style = R.string.opponent_3_style,
                level = EngineLevel(skill = 0, limit = SearchLimit.Depth(2), deviationChance = 0.15),
                repertoire = listOf(listOf("e4", "e5", "f4"), listOf("e4", "c5", "d4"), listOf("d4", "e5")),
                greeting = R.string.opponent_3_greeting,
                encouragements = listOf(R.string.opponent_3_encouragement_1, R.string.opponent_3_encouragement_2, R.string.opponent_3_encouragement_3),
                onWin = R.string.opponent_3_on_win, onLoss = R.string.opponent_3_on_loss, onDraw = R.string.opponent_3_on_draw,
            ),
            Opponent(
                id = 4, name = "Oriane", symbol = "shield.lefthalf.filled", colorHex = 0x8C7AE6, estimatedElo = 1000,
                personality = R.string.opponent_4_personality, style = R.string.opponent_4_style,
                level = EngineLevel(skill = 2, limit = SearchLimit.Depth(3), deviationChance = 0.05),
                repertoire = listOf(listOf("d4", "d5", "e3", "Nf6", "Nf3"), listOf("e4", "e6", "d4", "d5"), listOf("d4", "d5", "c4", "e6")),
                greeting = R.string.opponent_4_greeting,
                encouragements = listOf(R.string.opponent_4_encouragement_1, R.string.opponent_4_encouragement_2, R.string.opponent_4_encouragement_3),
                onWin = R.string.opponent_4_on_win, onLoss = R.string.opponent_4_on_loss, onDraw = R.string.opponent_4_on_draw,
            ),
            Opponent(
                id = 5, name = "Balthazar", symbol = "flame.fill", colorHex = 0xE5484D, estimatedElo = 1200,
                personality = R.string.opponent_5_personality, style = R.string.opponent_5_style,
                level = EngineLevel(skill = 5, limit = SearchLimit.Depth(5), deviationChance = 0.0),
                repertoire = listOf(listOf("e4", "e5", "f4"), listOf("d4", "d5", "c4"), listOf("e4", "e5", "Nf3", "Nc6", "d4"), listOf("e4", "e5", "Nf3", "f5")),
                greeting = R.string.opponent_5_greeting,
                encouragements = listOf(R.string.opponent_5_encouragement_1, R.string.opponent_5_encouragement_2, R.string.opponent_5_encouragement_3),
                onWin = R.string.opponent_5_on_win, onLoss = R.string.opponent_5_on_loss, onDraw = R.string.opponent_5_on_draw,
            ),
            Opponent(
                id = 6, name = "Séraphine", symbol = "sparkles", colorHex = 0x2BB5A0, estimatedElo = 1400,
                personality = R.string.opponent_6_personality, style = R.string.opponent_6_style,
                level = EngineLevel(skill = 8, limit = SearchLimit.Depth(7), deviationChance = 0.0),
                repertoire = listOf(listOf("e4", "e5", "Nf3", "Nc6", "Bc4", "Bc5", "c3"), listOf("d4", "d5", "c4", "c6"), listOf("e4", "c6", "d4", "d5")),
                greeting = R.string.opponent_6_greeting,
                encouragements = listOf(R.string.opponent_6_encouragement_1, R.string.opponent_6_encouragement_2, R.string.opponent_6_encouragement_3),
                onWin = R.string.opponent_6_on_win, onLoss = R.string.opponent_6_on_loss, onDraw = R.string.opponent_6_on_draw,
            ),
            Opponent(
                id = 7, name = "Dr Volt", symbol = "bolt.fill", colorHex = 0xF2B441, estimatedElo = 1650,
                personality = R.string.opponent_7_personality, style = R.string.opponent_7_style,
                level = EngineLevel(skill = 11, limit = SearchLimit.Depth(9), deviationChance = 0.0),
                repertoire = listOf(listOf("e4", "c5", "Nf3", "d6", "d4"), listOf("e4", "e5", "Nf3", "Nc6", "Bb5"), listOf("d4", "Nf6", "c4", "g6")),
                greeting = R.string.opponent_7_greeting,
                encouragements = listOf(R.string.opponent_7_encouragement_1, R.string.opponent_7_encouragement_2, R.string.opponent_7_encouragement_3),
                onWin = R.string.opponent_7_on_win, onLoss = R.string.opponent_7_on_loss, onDraw = R.string.opponent_7_on_draw,
            ),
            Opponent(
                id = 8, name = "Isaure", symbol = "mountain.2.fill", colorHex = 0x5B8DEF, estimatedElo = 1900,
                personality = R.string.opponent_8_personality, style = R.string.opponent_8_style,
                level = EngineLevel(skill = 14, limit = SearchLimit.Depth(11), deviationChance = 0.0),
                repertoire = listOf(listOf("e4", "e5", "Nf3", "Nf6"), listOf("d4", "d5", "c4", "dxc4"), listOf("Nf3", "d5", "c4"), listOf("e4", "c6", "d4", "d5", "exd5")),
                greeting = R.string.opponent_8_greeting,
                encouragements = listOf(R.string.opponent_8_encouragement_1, R.string.opponent_8_encouragement_2, R.string.opponent_8_encouragement_3),
                onWin = R.string.opponent_8_on_win, onLoss = R.string.opponent_8_on_loss, onDraw = R.string.opponent_8_on_draw,
            ),
            Opponent(
                id = 9, name = "Maître Corvin", symbol = "graduationcap.fill", colorHex = 0xB0812A, estimatedElo = 2200,
                personality = R.string.opponent_9_personality, style = R.string.opponent_9_style,
                level = EngineLevel(skill = 17, limit = SearchLimit.Depth(14), deviationChance = 0.0),
                repertoire = listOf(listOf("e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6", "O-O"), listOf("d4", "Nf6", "c4", "e6", "Nc3", "Bb4"), listOf("c4", "e5", "Nc3"), listOf("e4", "c5", "Nf3", "Nc6", "d4")),
                greeting = R.string.opponent_9_greeting,
                encouragements = listOf(R.string.opponent_9_encouragement_1, R.string.opponent_9_encouragement_2, R.string.opponent_9_encouragement_3),
                onWin = R.string.opponent_9_on_win, onLoss = R.string.opponent_9_on_loss, onDraw = R.string.opponent_9_on_draw,
            ),
            Opponent(
                id = 10, name = "Nyx", symbol = "moon.stars.fill", colorHex = 0x7353BA, estimatedElo = 2800,
                personality = R.string.opponent_10_personality, style = R.string.opponent_10_style,
                level = EngineLevel(skill = 20, limit = SearchLimit.MoveTime(1500), deviationChance = 0.0),
                repertoire = listOf(),
                greeting = R.string.opponent_10_greeting,
                encouragements = listOf(R.string.opponent_10_encouragement_1, R.string.opponent_10_encouragement_2, R.string.opponent_10_encouragement_3),
                onWin = R.string.opponent_10_on_win, onLoss = R.string.opponent_10_on_loss, onDraw = R.string.opponent_10_on_draw,
            ),
        )
    }
}
