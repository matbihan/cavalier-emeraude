package fr.matthieu_lebihan.echecs.common.model

import android.content.Context
import androidx.annotation.StringRes
import fr.matthieu_lebihan.echecs.common.R
import fr.matthieu_lebihan.echecs.core.ChessClock
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.WinReason
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
sealed interface GameMode {
    /** Partie contre un adversaire virtuel (identifiant de 1 à 10). */
    @Serializable @SerialName("ai")
    data class Ai(val opponentId: Int) : GameMode

    /** Deux joueurs sur le même appareil. */
    @Serializable @SerialName("local")
    data object Local : GameMode

    /** Partie en ligne contre un autre joueur (identifiant de la partie sur le serveur). */
    @Serializable @SerialName("online")
    data class Online(val gameId: String) : GameMode

    val isOnline: Boolean get() = this is Online
}

/** Aides disponibles contre l'ordinateur. */
@Serializable
data class Assists(
    val hints: Boolean = true,
    val undo: Boolean = true,
    val threats: Boolean = true,
    val explanations: Boolean = true,
) {
    companion object {
        val none = Assists(hints = false, undo = false, threats = false, explanations = false)
    }
}

/** Paramètres d'une partie, choisis avant de jouer. */
@Serializable
data class GameSetup(
    val mode: GameMode,
    /** Contre l'ordinateur ou en ligne : couleur du joueur. */
    val humanColor: PieceColor = PieceColor.white,
    /** `null` : partie sans pendule. */
    val timeControl: TimeControl? = null,
    val whiteName: String,
    val blackName: String,
    val assists: Assists = Assists(),
    /** Partie locale : l'échiquier se retourne vers le joueur au trait. */
    val autoFlip: Boolean = true,
) {
    val opponent: Opponent? get() = (mode as? GameMode.Ai)?.let { Opponent.byId(it.opponentId) }

    fun name(color: PieceColor): String = if (color == PieceColor.white) whiteName else blackName

    /** Même partie, couleurs inversées (revanche). */
    val rematch: GameSetup get() = copy(humanColor = humanColor.opposite, whiteName = blackName, blackName = whiteName)

    companion object {
        fun againstComputer(opponent: Opponent, humanColor: PieceColor, playerName: String, timeControl: TimeControl?, assists: Assists) =
            GameSetup(
                mode = GameMode.Ai(opponent.id),
                humanColor = humanColor,
                timeControl = timeControl,
                whiteName = if (humanColor == PieceColor.white) playerName else opponent.name,
                blackName = if (humanColor == PieceColor.white) opponent.name else playerName,
                assists = assists,
            )
    }
}

enum class HumanResult { win, loss, draw }

/** Partie enregistrée dans l'historique local (ou partie en cours). Les dates sont en millisecondes depuis 1970. */
@Serializable
data class SavedGame(
    val id: String = UUID.randomUUID().toString(),
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val setup: GameSetup,
    val pgn: String = "",
    val outcome: GameOutcome? = null,
    val plyCount: Int = 0,
    /**
     * Temps de réflexion de chaque demi-coup, en secondes.
     * `null` si la partie n'a pas été chronométrée coup par coup du début à la fin.
     */
    val moveTimes: List<Double>? = null,
) {
    /** Résultat du point de vue du joueur (contre l'ordinateur ou en ligne ; indéfini en partie locale). */
    val humanResult: HumanResult?
        get() {
            if (setup.mode == GameMode.Local) return null
            val outcome = outcome ?: return null
            val winner = outcome.winner ?: return HumanResult.draw
            return if (winner == setup.humanColor) HumanResult.win else HumanResult.loss
        }
}

/** Partie en cours, sauvegardée après chaque coup pour pouvoir la reprendre. */
@Serializable
data class GameSnapshot(val record: SavedGame, val clock: ChessClock? = null)

/** Titre court : « Victoire des Blancs », « Partie nulle ». */
@get:StringRes
val GameOutcome.titleRes: Int
    get() = when (this) {
        is GameOutcome.Win -> if (color == PieceColor.white) R.string.outcome_white_wins else R.string.outcome_black_wins
        is GameOutcome.Draw -> R.string.outcome_draw
    }

/** Motif réglementaire de la fin de partie. */
@get:StringRes
val GameOutcome.reasonRes: Int
    get() = when (this) {
        is GameOutcome.Win -> when (reason) {
            WinReason.checkmate -> R.string.reason_checkmate
            WinReason.resignation -> R.string.reason_resignation
            WinReason.timeout -> R.string.reason_timeout
        }
        is GameOutcome.Draw -> when (reason) {
            DrawReason.stalemate -> R.string.reason_stalemate
            DrawReason.insufficientMaterial -> R.string.reason_insufficient_material
            DrawReason.fivefoldRepetition -> R.string.reason_fivefold
            DrawReason.seventyFiveMoves -> R.string.reason_seventy_five
            DrawReason.threefoldRepetition -> R.string.reason_threefold
            DrawReason.fiftyMoves -> R.string.reason_fifty
            DrawReason.agreement -> R.string.reason_agreement
            DrawReason.timeoutVersusInsufficientMaterial -> R.string.reason_timeout_insufficient
        }
    }

object TimeControlPresets {
    val all: List<Pair<TimeControl.Category, List<TimeControl>>> = listOf(
        TimeControl.Category.bullet to listOf(TimeControl(minutes = 1, increment = 0), TimeControl(minutes = 2, increment = 1)),
        TimeControl.Category.blitz to listOf(TimeControl(minutes = 3, increment = 0), TimeControl(minutes = 3, increment = 2), TimeControl(minutes = 5, increment = 0)),
        TimeControl.Category.rapid to listOf(TimeControl(minutes = 10, increment = 0), TimeControl(minutes = 15, increment = 10), TimeControl(minutes = 30, increment = 0)),
        TimeControl.Category.classical to listOf(TimeControl(minutes = 60, increment = 30)),
    )
}

@get:StringRes
val TimeControl.Category.nameRes: Int
    get() = when (this) {
        TimeControl.Category.bullet -> R.string.category_bullet
        TimeControl.Category.blitz -> R.string.category_blitz
        TimeControl.Category.rapid -> R.string.category_rapid
        TimeControl.Category.classical -> R.string.category_classical
    }

val TimeControl.Category.symbol: String
    get() = when (this) {
        TimeControl.Category.bullet -> "bolt.fill"
        TimeControl.Category.blitz -> "flame.fill"
        TimeControl.Category.rapid -> "hare.fill"
        TimeControl.Category.classical -> "hourglass"
    }

/** « Blitz 3+2 », « Correspondance · 3 j par coup » ou « Sans pendule ». */
fun TimeControl?.displayLabel(context: Context): String =
    when {
        this == null -> context.getString(R.string.no_clock)
        daysPerMove != null -> context.getString(R.string.clock_correspondence, daysPerMove)
        else -> "${context.getString(category.nameRes)} $label"
    }

/** Heure courante en secondes, base de temps des pendules ([ChessClock]). */
fun nowSeconds(): Double = System.currentTimeMillis() / 1000.0
