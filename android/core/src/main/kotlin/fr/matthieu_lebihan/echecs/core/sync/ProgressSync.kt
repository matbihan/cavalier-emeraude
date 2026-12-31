@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import java.util.UUID
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

// Échange de `POST /me/progress`. Contrat et règles de fusion : docs/SYNCHRONISATION.md.

/** Partie terminée, dans un format commun à iOS, Android et au serveur. Les dates sont en millisecondes depuis 1970. */
@Serializable
data class SyncGame(
    /** Clé commune à tous les appareils (voir [keyOf]). */
    val key: String,
    val id: String,
    val startedAt: Long,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val endedAt: Long? = null,
    val mode: Mode,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val opponent: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val gameId: String? = null,
    val color: Side,
    val white: String,
    val black: String,
    val pgn: String,
    val plies: Int,
    val outcome: Outcome,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val clock: Clock? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val moveTimes: List<Double>? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val assists: Assists? = null,
) {
    @Serializable
    enum class Mode { ai, local, online }

    @Serializable
    enum class Side {
        white, black;

        val color: PieceColor get() = if (this == white) PieceColor.white else PieceColor.black

        companion object {
            fun of(color: PieceColor): Side = if (color == PieceColor.white) white else black
        }
    }

    /** Motif, et camp vainqueur s'il y en a un. */
    @Serializable
    data class Outcome(@EncodeDefault(EncodeDefault.Mode.NEVER) val winner: Side? = null, val reason: String) {
        /** `null` pour un motif que cette version ne connaît pas. */
        val value: GameOutcome?
            get() = if (winner != null) {
                WinReason.entries.firstOrNull { it.name == reason }?.let { GameOutcome.Win(winner.color, it) }
            } else {
                DrawReason.entries.firstOrNull { it.name == reason }?.let { GameOutcome.Draw(it) }
            }

        companion object {
            fun of(outcome: GameOutcome): Outcome = when (outcome) {
                is GameOutcome.Win -> Outcome(Side.of(outcome.color), outcome.reason.name)
                is GameOutcome.Draw -> Outcome(null, outcome.reason.name)
            }
        }
    }

    @Serializable
    data class Clock(val initial: Int, val increment: Int)

    @Serializable
    data class Assists(val hints: Boolean, val undo: Boolean, val threats: Boolean, val explanations: Boolean)

    companion object {
        /** Une même partie en ligne, enregistrée par deux appareils sous deux identifiants, n'a qu'une clé. */
        fun keyOf(id: String, onlineGameId: String?): String = onlineGameId?.let { "online-$it" } ?: id.lowercase()
    }
}

@Serializable
data class SyncTraining(
    val solved: List<String>,
    val solvedFirstTry: List<String>,
    val completedLessons: List<String>,
    val level: Int,
    val streak: Int,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val levelAt: Long? = null,
)

@Serializable
data class SyncRequest(
    val device: String,
    val day: Int,
    val since: Long,
    val training: SyncTraining,
    val engagement: Engagement,
    val games: List<SyncGame>,
    val deleted: List<String>,
) {
    @Serializable
    data class Engagement(
        val perfectDays: List<Int>,
        val tournaments: List<String>,
        val unlocked: Map<String, Int>,
        val analyses: Int,
        val counters: Map<String, Int>,
    )
}

private val lenient = Json { ignoreUnknownKeys = true }

@Serializable
data class SyncResponse(
    val revision: Long,
    val more: Boolean,
    val training: SyncTraining,
    val engagement: Engagement,
    private val games: List<JsonElement>,
    val deleted: List<String>,
) {
    @Serializable
    data class Engagement(
        val perfectDays: List<Int>,
        val tournaments: List<String>,
        val unlocked: Map<String, Int>,
        /** Compteurs des autres appareils du joueur. */
        val otherAnalyses: Int,
        val otherCounters: Map<String, Int>,
    )

    /** Une partie illisible par cette version de l'application est ignorée, sans empêcher la réception des autres. */
    val readableGames: List<SyncGame>
        get() = games.mapNotNull { runCatching { lenient.decodeFromJsonElement(SyncGame.serializer(), it) }.getOrNull() }
}

/**
 * Ce que l'appareil a déjà échangé, et avec quel compte. Conservé à côté de la progression (`sync.json`).
 * Valeur immuable : chaque opération renvoie le nouveau registre.
 */
@Serializable
data class SyncLedger(
    /** Identifiant tiré au hasard, qui sépare les compteurs de cet appareil de ceux des autres. */
    val device: String = UUID.randomUUID().toString(),
    /** Compte auquel la progression de cet appareil appartient ; `null` : aucun, elle rejoindra le premier compte ouvert. */
    val owner: String? = null,
    val cursor: Long = 0,
    val sent: Set<String> = emptySet(),
    val deletions: Set<String> = emptySet(),
) {
    /** Ce qu'un échange change à l'historique local. */
    data class Changes(
        val added: List<SyncGame>,
        val removed: Set<String>,
        /** Il reste des parties à envoyer ou à recevoir. */
        val again: Boolean,
    )

    fun link(user: String): SyncLedger = copy(owner = user)

    /** Partie supprimée par le joueur. Sans compte, il n'y a personne à prévenir. */
    fun noteDeleted(keys: Collection<String>): SyncLedger = if (owner == null) this else copy(deletions = deletions + keys)

    /** @param games parties locales terminées ; celles déjà envoyées sont écartées ici. */
    fun request(day: Int, training: TrainingProgress, engagement: EngagementState, games: Sequence<SyncGame>): SyncRequest = SyncRequest(
        device = device, day = day, since = cursor, training = training.syncValue, engagement = engagement.syncValue,
        games = games.filter { it.key !in sent && it.key !in deletions }.take(PAGE).toList(),
        deleted = deletions.sorted().take(DELETION_PAGE),
    )

    fun absorb(response: SyncResponse, request: SyncRequest, localKeys: Set<String>): Pair<SyncLedger, Changes> {
        val pending = deletions - request.deleted.toSet()
        val received = response.readableGames
        val next = copy(
            deletions = pending,
            sent = sent + request.games.map { it.key } + received.map { it.key } + response.deleted,
            cursor = response.revision,
        )
        return next to Changes(
            // Supprimée ici pendant l'échange : elle ne revient pas.
            added = received.filter { it.key !in localKeys && it.key !in pending },
            removed = response.deleted.toSet().intersect(localKeys),
            again = response.more || request.games.size == PAGE || request.deleted.size == DELETION_PAGE,
        )
    }

    companion object {
        const val PAGE = 50
        const val DELETION_PAGE = 500
    }
}

val TrainingProgress.syncValue: SyncTraining
    get() = SyncTraining(solved.sorted(), solvedFirstTry.sorted(), completedLessons.sorted(), level, streak, levelAt)

/** Ajoute la progression du compte. Le niveau le plus récent l'emporte ; à date égale ou inconnue, le plus élevé. */
fun TrainingProgress.merge(remote: SyncTraining): TrainingProgress {
    val union = copy(
        solved = solved + remote.solved,
        solvedFirstTry = solvedFirstTry + remote.solvedFirstTry,
        completedLessons = completedLessons + remote.completedLessons,
    )
    val order = compareBy<SyncTraining>({ it.levelAt ?: 0L }, { it.level }, { it.streak })
    if (remote.level !in TrainingProgress.levels || order.compare(remote, syncValue) <= 0) return union
    return union.copy(level = remote.level, streak = remote.streak, levelAt = remote.levelAt)
}

/** Ce que cet appareil envoie : ses propres compteurs, sans ceux des autres. */
val EngagementState.syncValue: SyncRequest.Engagement
    get() = SyncRequest.Engagement(perfectDays.sorted(), tournaments.sorted(), unlocked, analyses, counters)

/**
 * Ajoute la progression du compte. Un succès garde la date la plus ancienne ; ceux venus d'un autre appareil
 * ne seront pas annoncés une seconde fois.
 * @param requestDay jour de la question posée au serveur, auquel se rapportent les compteurs rendus.
 */
fun EngagementState.merge(remote: SyncResponse.Engagement, requestDay: Int): EngagementState {
    val next = copy(
        perfectDays = perfectDays + remote.perfectDays,
        tournaments = tournaments + remote.tournaments,
        unlocked = unlocked + remote.unlocked.mapValues { (id, day) -> minOf(day, unlocked[id] ?: day) },
        otherAnalyses = remote.otherAnalyses,
        otherCounters = if (requestDay == day) remote.otherCounters else otherCounters,
    )
    return if (next.allDone) next.copy(perfectDays = next.perfectDays + day) else next
}

/** Fait siens les compteurs des autres appareils, quand la progression quitte son compte. */
fun EngagementState.absorbOthers(): EngagementState {
    val others = otherCounters.orEmpty()
    return copy(
        analyses = totalAnalyses,
        counters = (counters.keys + others.keys).associateWith { (counters[it] ?: 0) + (others[it] ?: 0) },
        otherAnalyses = null, otherCounters = null,
    )
}
