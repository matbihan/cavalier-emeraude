@file:OptIn(ExperimentalSerializationApi::class)

package fr.matthieu_lebihan.echecs.core

import kotlin.math.pow
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Évaluation d'une position du point de vue des Blancs. Les cas Swift `.centipawns(n)`, `.mate(n)` et
 * `.finished(whiteScore:)` sont ici [Centipawns], [Mate] et [Finished].
 * JSON identique à celui du Swift : `{"centipawns":{"_0":20}}`, `{"mate":{"_0":3}}`,
 * `{"finished":{"whiteScore":0.5}}`.
 */
@Serializable(with = EvaluationSerializer::class)
sealed interface Evaluation {
    data class Centipawns(val value: Int) : Evaluation

    /** Mat forcé en `n` coups : `n > 0` pour les Blancs, `n < 0` pour les Noirs. */
    data class Mate(val n: Int) : Evaluation

    /** Partie terminée sur l'échiquier : 1 (mat des Blancs), 0,5 (pat ou position morte), 0. */
    data class Finished(val whiteScore: Double) : Evaluation

    /** Valeur en centipions bornée à ±`limit`. */
    fun centipawns(limit: Int): Int = when (this) {
        is Centipawns -> maxOf(-limit, minOf(limit, value))
        is Mate -> if (n > 0) limit else -limit
        is Finished -> if (whiteScore > 0.5) limit else if (whiteScore < 0.5) -limit else 0
    }

    /**
     * Espérance de gain des Blancs, entre 0 et 1 : courbe logistique 1 / (1 + 10^(−cp / 400)),
     * l'évaluation étant bornée à ±2000 centipions.
     */
    val whiteExpectedScore: Double
        get() {
            if (this is Finished) return whiteScore
            return 1 / (1 + 10.0.pow(-centipawns(limit = 2000).toDouble() / 400))
        }

    fun expectedScore(color: PieceColor): Double =
        if (color == PieceColor.white) whiteExpectedScore else 1 - whiteExpectedScore
}

@Serializable
private class EvaluationSurrogate(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val centipawns: IntPayload? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val mate: IntPayload? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val finished: FinishedPayload? = null,
) {
    @Serializable
    class IntPayload(@SerialName("_0") val value: Int)

    @Serializable
    class FinishedPayload(val whiteScore: Double)
}

internal object EvaluationSerializer : KSerializer<Evaluation> {
    override val descriptor: SerialDescriptor =
        SerialDescriptor("fr.matthieu_lebihan.echecs.core.Evaluation", EvaluationSurrogate.serializer().descriptor)

    override fun serialize(encoder: Encoder, value: Evaluation) {
        val surrogate = when (value) {
            is Evaluation.Centipawns -> EvaluationSurrogate(centipawns = EvaluationSurrogate.IntPayload(value.value))
            is Evaluation.Mate -> EvaluationSurrogate(mate = EvaluationSurrogate.IntPayload(value.n))
            is Evaluation.Finished -> EvaluationSurrogate(finished = EvaluationSurrogate.FinishedPayload(value.whiteScore))
        }
        encoder.encodeSerializableValue(EvaluationSurrogate.serializer(), surrogate)
    }

    override fun deserialize(decoder: Decoder): Evaluation {
        val surrogate = decoder.decodeSerializableValue(EvaluationSurrogate.serializer())
        surrogate.centipawns?.let { return Evaluation.Centipawns(it.value) }
        surrogate.mate?.let { return Evaluation.Mate(it.value) }
        surrogate.finished?.let { return Evaluation.Finished(it.whiteScore) }
        throw SerializationException("Evaluation : ni « centipawns », ni « mate », ni « finished »")
    }
}

/**
 * Qualité d'un coup, d'après la perte d'espérance de gain qu'il entraîne. Comparable (ordre de
 * déclaration) ; encodée en JSON par sa valeur brute entière (0 à 4), comme en Swift.
 */
@Serializable(with = MoveQualitySerializer::class)
enum class MoveQuality {
    excellent, good, inaccuracy, mistake, blunder;

    val rawValue: Int get() = ordinal

    companion object {
        /** Seuils : moins de 2 % d'espérance perdue, 5 %, 10 %, 20 %, au-delà. */
        operator fun invoke(expectedLoss: Double): MoveQuality = when {
            expectedLoss < 0.02 -> excellent
            expectedLoss < 0.05 -> good
            expectedLoss < 0.10 -> inaccuracy
            expectedLoss < 0.20 -> mistake
            else -> blunder
        }
    }
}

internal object MoveQualitySerializer : KSerializer<MoveQuality> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("fr.matthieu_lebihan.echecs.core.MoveQuality", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: MoveQuality) = encoder.encodeInt(value.rawValue)

    override fun deserialize(decoder: Decoder): MoveQuality {
        val raw = decoder.decodeInt()
        return MoveQuality.entries.getOrNull(raw) ?: throw SerializationException("MoveQuality inconnue : $raw")
    }
}

@Serializable
data class MoveReview(
    /** Rang du coup dans la partie (0 = premier demi-coup). */
    val ply: Int,
    val mover: PieceColor,
    /** Espérance de gain perdue par ce coup (≥ 0). */
    val expectedLoss: Double,
    /** Perte en centipions, évaluations bornées à ±1000 (≥ 0). */
    val centipawnLoss: Int,
    val quality: MoveQuality,
    /** Le coup joué est le premier choix du moteur. */
    val isBest: Boolean,
)

data class SideSummary(
    val moveCount: Int = 0,
    val counts: Map<MoveQuality, Int> = emptyMap(),
    /** Perte moyenne en centipions par coup, `null` si aucun coup. */
    val averageCentipawnLoss: Double? = null,
) {
    fun count(quality: MoveQuality): Int = counts[quality] ?: 0
}

/** Bilan d'une partie à partir des évaluations du moteur, position par position. */
data class GameReview(val moves: List<MoveReview>) {
    /**
     * @param evaluations une évaluation par position, de la position initiale à la position finale
     *   (donc un élément de plus que de coups).
     * @param firstMover camp qui joue le premier coup.
     * @param playedBest pour chaque coup, vrai s'il est le premier choix du moteur ; sa perte est alors
     *   nulle par définition, ce qui évite le bruit entre deux recherches de profondeur égale.
     */
    constructor(evaluations: List<Evaluation>, firstMover: PieceColor, playedBest: List<Boolean>) :
        this(review(evaluations, firstMover, playedBest))

    fun summary(color: PieceColor): SideSummary {
        var moveCount = 0
        val counts = LinkedHashMap<MoveQuality, Int>()
        var totalLoss = 0
        for (move in moves) {
            if (move.mover != color) continue
            moveCount += 1
            counts[move.quality] = (counts[move.quality] ?: 0) + 1
            totalLoss += move.centipawnLoss
        }
        return SideSummary(
            moveCount = moveCount,
            counts = counts,
            averageCentipawnLoss = if (moveCount > 0) totalLoss.toDouble() / moveCount.toDouble() else null,
        )
    }

    /** Coups clés : les erreurs et erreurs majeures les plus coûteuses, dans l'ordre de la partie. */
    fun keyMoments(limit: Int = 5): List<MoveReview> =
        moves
            .filter { it.quality >= MoveQuality.mistake }
            .sortedByDescending { it.expectedLoss }
            .take(limit)
            .sortedBy { it.ply }

    private companion object {
        fun review(evaluations: List<Evaluation>, firstMover: PieceColor, playedBest: List<Boolean>): List<MoveReview> {
            val reviews = ArrayList<MoveReview>()
            var mover = firstMover
            for (ply in 0 until maxOf(0, evaluations.size - 1)) {
                val before = evaluations[ply]
                val after = evaluations[ply + 1]
                val isBest = ply < playedBest.size && playedBest[ply]
                val sign = if (mover == PieceColor.white) 1 else -1
                val loss = if (isBest) 0.0 else maxOf(0.0, before.expectedScore(mover) - after.expectedScore(mover))
                val cpLoss =
                    if (isBest) 0 else maxOf(0, sign * (before.centipawns(limit = 1000) - after.centipawns(limit = 1000)))
                reviews.add(
                    MoveReview(
                        ply = ply, mover = mover, expectedLoss = loss, centipawnLoss = cpLoss,
                        quality = MoveQuality(expectedLoss = loss), isBest = isBest,
                    )
                )
                mover = mover.opposite
            }
            return reviews
        }
    }
}
