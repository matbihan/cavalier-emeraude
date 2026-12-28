package fr.matthieu_lebihan.echecs.common.data

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

enum class SoundEffect { move, capture, check, castle, gameEnd, lowTime }

/** Synthèse des effets sonores originaux (aucun fichier audio tiers) : mêmes notes que l'application iOS. */
object SoundSynth {
    /** Une note : fréquence, départ et durée en secondes, amplitude. */
    private data class Tone(val frequency: Double, val start: Double, val duration: Double, val gain: Double)

    private fun tones(effect: SoundEffect): List<Tone> = when (effect) {
        SoundEffect.move -> listOf(Tone(196.0, 0.0, 0.09, 0.9), Tone(392.0, 0.0, 0.05, 0.3))
        SoundEffect.capture -> listOf(Tone(147.0, 0.0, 0.12, 1.0), Tone(294.0, 0.02, 0.08, 0.5))
        SoundEffect.castle -> listOf(Tone(196.0, 0.0, 0.08, 0.8), Tone(247.0, 0.09, 0.09, 0.8))
        SoundEffect.check -> listOf(Tone(659.0, 0.0, 0.14, 0.6), Tone(880.0, 0.06, 0.16, 0.5))
        SoundEffect.gameEnd -> listOf(Tone(392.0, 0.0, 0.25, 0.5), Tone(494.0, 0.12, 0.25, 0.5), Tone(587.0, 0.24, 0.45, 0.55))
        SoundEffect.lowTime -> listOf(Tone(988.0, 0.0, 0.06, 0.5))
    }

    const val SAMPLE_RATE = 44_100

    /** Construit un fichier WAV mono 16 bits en mémoire. */
    fun wave(effect: SoundEffect): ByteArray {
        val rate = SAMPLE_RATE.toDouble()
        val tones = tones(effect)
        val length = tones.maxOf { it.start + it.duration }
        val count = (length * rate).toInt()
        val samples = DoubleArray(count)
        for (tone in tones) {
            val first = (tone.start * rate).toInt()
            val toneCount = (tone.duration * rate).toInt()
            for (i in 0 until toneCount) {
                if (first + i >= count) break
                val t = i / rate
                // Attaque très courte puis décroissance exponentielle : son mat, proche d'une pièce posée.
                val attack = min(1.0, t / 0.004)
                val decay = exp(-t * 5 / tone.duration)
                samples[first + i] += sin(2 * PI * tone.frequency * t) * attack * decay * tone.gain
            }
        }
        val peak = maxOf(1.0, samples.maxOfOrNull { abs(it) } ?: 1.0)
        val byteCount = count * 2
        val buffer = ByteBuffer.allocate(44 + byteCount).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + byteCount).put("WAVEfmt ".toByteArray())
        buffer.putInt(16).putShort(1).putShort(1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(byteCount)
        for (sample in samples) buffer.putShort((sample / peak * 0.8 * Short.MAX_VALUE).toInt().toShort())
        return ByteArrayOutputStream().apply { write(buffer.array()) }.toByteArray()
    }
}

/** Effets sonores synthétisés au lancement et retours haptiques. */
class FeedbackPlayer(context: Context, private val settings: AppSettings) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(3)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val sounds = HashMap<SoundEffect, Int>()
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    init {
        val directory = File(context.cacheDir, "sounds").apply { mkdirs() }
        for (effect in SoundEffect.entries) {
            runCatching {
                val file = File(directory, "${effect.name}.wav")
                file.writeBytes(SoundSynth.wave(effect))
                sounds[effect] = pool.load(file.absolutePath, 1)
            }
        }
    }

    fun play(effect: SoundEffect) {
        if (settings.soundsEnabled) {
            val volume = settings.soundVolume.toFloat()
            sounds[effect]?.let { pool.play(it, volume, volume, 1, 0, 1f) }
        }
        if (!settings.hapticsEnabled) return
        when (effect) {
            SoundEffect.move, SoundEffect.castle -> vibrate(12, 60)
            SoundEffect.capture -> vibrate(18, 130)
            SoundEffect.check, SoundEffect.lowTime -> vibrate(30, 200)
            SoundEffect.gameEnd -> vibrate(45, 160)
        }
    }

    /** Retour haptique léger pour une sélection de pièce. */
    fun selection() {
        if (settings.hapticsEnabled) vibrate(8, 40)
    }

    private fun vibrate(milliseconds: Long, amplitude: Int) {
        val vibrator = vibrator ?: return
        runCatching {
            if (!vibrator.hasVibrator()) return
            val strength = if (vibrator.hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
            vibrator.vibrate(VibrationEffect.createOneShot(milliseconds, strength))
        }
    }
}
