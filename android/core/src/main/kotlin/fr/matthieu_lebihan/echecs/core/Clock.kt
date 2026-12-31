@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * Cadence : temps initial et incrément par coup (méthode Fischer), en secondes.
 * Comme en Swift, se construit en minutes : `TimeControl(minutes = 3, increment = 2)`.
 */
@Serializable
class TimeControl private constructor(val initialSeconds: Int, val incrementSeconds: Int) {
    @Serializable
    enum class Category {
        bullet, blitz, rapid, classical;

        val rawValue: String get() = name

        companion object {
            operator fun invoke(rawValue: String): Category? = entries.firstOrNull { it.name == rawValue }
        }
    }

    /**
     * Catégorie selon la durée estimée d'une partie de 40 coups (temps initial + 40 × incrément) :
     * moins de 3 min bullet, moins de 10 min blitz, moins de 60 min rapide, sinon classique.
     */
    val category: Category
        get() {
            val estimated = initialSeconds + 40 * incrementSeconds
            return when {
                estimated < 180 -> Category.bullet
                estimated < 600 -> Category.blitz
                estimated < 3600 -> Category.rapid
                else -> Category.classical
            }
        }

    /** Libellé usuel « minutes+incrément ». */
    val label: String get() = "${initialSeconds / 60}+$incrementSeconds"

    /** Délai par coup en jours d'une partie par correspondance ; `null` pour une partie à la pendule. */
    val daysPerMove: Int? get() = if (initialSeconds >= DAY) initialSeconds / DAY else null

    /** Cadence au format PGN : « 180+2 », ou « 1/259200 » pour un coup en trois jours. */
    val pgnValue: String get() = if (daysPerMove == null) "$initialSeconds+$incrementSeconds" else "1/$initialSeconds"

    fun copy(initialSeconds: Int = this.initialSeconds, incrementSeconds: Int = this.incrementSeconds): TimeControl =
        TimeControl(initialSeconds, incrementSeconds)

    override fun equals(other: Any?): Boolean =
        other is TimeControl && initialSeconds == other.initialSeconds && incrementSeconds == other.incrementSeconds

    override fun hashCode(): Int = 31 * initialSeconds + incrementSeconds

    override fun toString(): String = "TimeControl($label)"

    companion object {
        private const val DAY = 86_400

        operator fun invoke(minutes: Int, increment: Int): TimeControl = TimeControl(minutes * 60, increment)

        /** Partie par correspondance : le délai, en jours, est accordé pour chaque coup. */
        fun correspondence(daysPerMove: Int): TimeControl = TimeControl(daysPerMove * DAY, 0)

        /** Long délai restant : « 2 j 5 h », « 5 h 12 min », « 12 min ». Jamais moins d'une minute. */
        fun delayLabel(seconds: Double): String {
            val minutes = maxOf(1, (maxOf(0.0, seconds) / 60).toInt())
            val days = minutes / 1440
            val hours = (minutes / 60) % 24
            val rest = minutes % 60
            return when {
                days > 0 -> if (hours > 0) "$days j $hours h" else "$days j"
                hours > 0 -> if (rest > 0) "$hours h $rest min" else "$hours h"
                else -> "$rest min"
            }
        }
    }
}

/**
 * Pendule d'échecs déterministe : l'heure courante est toujours fournie par l'appelant
 * (horloge monotone), ce qui rend la logique testable et réutilisable côté serveur.
 *
 * Temps : des `Double` en SECONDES partout, comme le `TimeInterval` du Swift (`now`, `remaining`).
 * Sur Android, passer par exemple `SystemClock.elapsedRealtimeNanos() / 1e9`.
 *
 * La `struct` Swift a une sémantique de valeur ; ici c'est un objet mutable (`start`, `press`, `pause`…),
 * avec [copy] pour en prendre un instantané indépendant et une égalité par valeur. Le JSON a les mêmes
 * champs que le Swift : `control`, `whiteRemaining`, `blackRemaining`, `activeColor`, `runningSince`
 * (les deux derniers absents quand ils sont nuls).
 */
@Serializable
class ChessClock(val control: TimeControl) {
    @EncodeDefault
    private var whiteRemaining: Double = control.initialSeconds.toDouble()

    @EncodeDefault
    private var blackRemaining: Double = control.initialSeconds.toDouble()

    /** Camp dont le temps s'écoule (même en pause). */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    var activeColor: PieceColor? = null
        private set

    /** Instant de référence du décompte en cours ; `null` quand la pendule est en pause ou arrêtée. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    private var runningSince: Double? = null

    val isRunning: Boolean get() = runningSince != null

    /** Copie indépendante (l'équivalent d'une affectation de `struct` en Swift). */
    fun copy(): ChessClock {
        val other = ChessClock(control)
        other.whiteRemaining = whiteRemaining
        other.blackRemaining = blackRemaining
        other.activeColor = activeColor
        other.runningSince = runningSince
        return other
    }

    /** Temps restant de `color` à l'instant `at`, jamais négatif. */
    fun remaining(color: PieceColor, at: Double): Double {
        var value = if (color == PieceColor.white) whiteRemaining else blackRemaining
        val since = runningSince
        if (color == activeColor && since != null) value -= maxOf(0.0, at - since)
        return maxOf(0.0, value)
    }

    /** Camp dont le drapeau est tombé à l'instant `at`. */
    fun flagged(at: Double): PieceColor? {
        val color = activeColor ?: return null
        return if (remaining(color, at) <= 0) color else null
    }

    /** Lance le décompte pour `color`. */
    fun start(color: PieceColor, at: Double) {
        settle(at)
        activeColor = color
        runningSince = at
    }

    /**
     * Le camp actif vient de jouer : son temps est arrêté, l'incrément ajouté, et l'adversaire démarre.
     * Sans effet si le drapeau est déjà tombé.
     */
    fun press(at: Double) {
        val color = activeColor ?: return
        if (flagged(at) != null) return
        settle(at)
        add(control.incrementSeconds.toDouble(), color)
        activeColor = color.opposite
        if (runningSince != null) runningSince = at
    }

    fun pause(at: Double) {
        settle(at)
        runningSince = null
    }

    fun resume(at: Double) {
        if (activeColor == null || runningSince != null) return
        runningSince = at
    }

    /** Arrête définitivement le décompte (fin de partie). */
    fun stop(at: Double) {
        settle(at)
        runningSince = null
        activeColor = null
    }

    private fun settle(at: Double) {
        val color = activeColor ?: return
        val since = runningSince ?: return
        add(-maxOf(0.0, at - since), color)
        runningSince = at
    }

    private fun add(delta: Double, to: PieceColor) {
        if (to == PieceColor.white) {
            whiteRemaining = maxOf(0.0, whiteRemaining + delta)
        } else {
            blackRemaining = maxOf(0.0, blackRemaining + delta)
        }
    }

    override fun equals(other: Any?): Boolean =
        other is ChessClock &&
            control == other.control &&
            whiteRemaining == other.whiteRemaining &&
            blackRemaining == other.blackRemaining &&
            activeColor == other.activeColor &&
            runningSince == other.runningSince

    override fun hashCode(): Int {
        var result = control.hashCode()
        result = 31 * result + whiteRemaining.hashCode()
        result = 31 * result + blackRemaining.hashCode()
        result = 31 * result + (activeColor?.hashCode() ?: 0)
        result = 31 * result + (runningSince?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "ChessClock(control=$control, white=$whiteRemaining, black=$blackRemaining, activeColor=$activeColor, runningSince=$runningSince)"
}
