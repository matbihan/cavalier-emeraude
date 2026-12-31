package fr.matthieu_lebihan.echecs.common.data

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSnapshot
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.PieceColor
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Statistiques locales calculées à partir de l'historique. */
data class LocalStats(
    val total: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    val winsAsWhite: Int = 0,
    val gamesAsWhite: Int = 0,
    val winsAsBlack: Int = 0,
    val gamesAsBlack: Int = 0,
    /** Victoires consécutives contre l'ordinateur, en partant de la partie la plus récente. */
    val winStreak: Int = 0,
) {
    val winRate: Double?
        get() {
            val decided = wins + losses + draws
            return if (decided == 0) null else wins.toDouble() / decided
        }
}

/** Lecture et écriture atomique d'un fichier JSON ; les erreurs sont journalisées, jamais propagées. */
class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>) {
    fun load(): T? {
        if (!file.exists()) return null
        return try {
            StorageJson.decodeFromString(serializer, file.readText())
        } catch (error: Exception) {
            logError("Lecture impossible de ${file.name} : ${error.message}")
            null
        }
    }

    fun save(value: T) {
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(StorageJson.encodeToString(serializer, value))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } catch (error: Exception) {
            logError("Écriture impossible de ${file.name} : ${error.message}")
        }
    }

    fun delete() {
        file.delete()
    }

    private fun logError(message: String) {
        runCatching { Log.e("Storage", message) }
    }
}

/** Historique local des parties et partie en cours, stockés en JSON dans le dossier privé de l'application. */
class GameStore(directory: File) {
    var games: List<SavedGame> by mutableStateOf(emptyList())
        private set
    var current: GameSnapshot? by mutableStateOf(null)
        private set

    /** Appelés une fois par partie nouvellement archivée. */
    val onArchive = ArrayList<(SavedGame) -> Unit>()

    /** Appelés après la suppression d'une partie (son identifiant) ou de toutes (`null`). */
    val onDelete = ArrayList<(String?) -> Unit>()

    /** Appelés après une suppression par le joueur, avec les parties concernées. */
    val onRemoved = ArrayList<(List<SavedGame>) -> Unit>()

    private val gamesFile = JsonFile(File(directory, "games.json"), ListSerializer(SavedGame.serializer()))
    private val currentFile = JsonFile(File(directory, "current.json"), GameSnapshot.serializer())

    init {
        directory.mkdirs()
        games = gamesFile.load() ?: emptyList()
        current = currentFile.load()
    }

    // Partie en cours

    fun saveCurrent(snapshot: GameSnapshot) {
        current = snapshot
        currentFile.save(snapshot)
    }

    fun clearCurrent() {
        current = null
        currentFile.delete()
    }

    // Historique

    /** Archive une partie terminée et efface la partie en cours correspondante. */
    fun archive(record: SavedGame) {
        val isNew = games.none { it.id == record.id }
        games = listOf(record) + games.filter { it.id != record.id }
        gamesFile.save(games)
        if (current?.record?.id == record.id) clearCurrent()
        if (isNew) onArchive.forEach { it(record) }
    }

    fun delete(id: String) {
        val removed = games.filter { it.id == id }
        games = games - removed.toSet()
        gamesFile.save(games)
        onDelete.forEach { it(id) }
        onRemoved.forEach { it(removed) }
    }

    fun deleteAll() {
        val removed = games
        clear()
        onDelete.forEach { it(null) }
        onRemoved.forEach { it(removed) }
    }

    // Synchronisation

    /** Vide l'historique sans le signaler comme une suppression du joueur (changement de compte). */
    fun clear() {
        games = emptyList()
        gamesFile.save(games)
    }

    /**
     * Reporte ce qui a changé sur les autres appareils : ni annonce de fin de partie, ni suppression à transmettre.
     * Renvoie les parties retirées.
     */
    fun merge(added: List<SavedGame>, removed: Set<String>): List<SavedGame> {
        if (added.isEmpty() && removed.isEmpty()) return emptyList()
        val (gone, kept) = games.partition { it.syncKey in removed }
        games = (kept + added).sortedByDescending { it.endedAt ?: it.startedAt }
        gamesFile.save(games)
        return gone
    }

    fun game(id: String): SavedGame? = games.firstOrNull { it.id == id }

    // Statistiques

    val stats: LocalStats
        get() {
            var wins = 0; var losses = 0; var draws = 0
            var winsAsWhite = 0; var gamesAsWhite = 0; var winsAsBlack = 0; var gamesAsBlack = 0
            var winStreak = 0
            var streakOpen = true
            for (game in games) {
                // Les parties en ligne ont leurs propres statistiques, tenues par le serveur.
                if (game.setup.mode !is GameMode.Ai) continue
                val result = game.humanResult ?: continue
                val asWhite = game.setup.humanColor == PieceColor.white
                if (asWhite) gamesAsWhite += 1 else gamesAsBlack += 1
                when (result) {
                    HumanResult.win -> {
                        wins += 1
                        if (asWhite) winsAsWhite += 1 else winsAsBlack += 1
                        if (streakOpen) winStreak += 1
                    }
                    HumanResult.loss -> { losses += 1; streakOpen = false }
                    HumanResult.draw -> { draws += 1; streakOpen = false }
                }
            }
            return LocalStats(games.size, wins, losses, draws, winsAsWhite, gamesAsWhite, winsAsBlack, gamesAsBlack, winStreak)
        }

    /** Nombre de parties terminées pour chacun des 7 jours de la semaine en cours (lundi → dimanche). */
    fun gamesPerDayThisWeek(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<Int> {
        val monday = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val counts = IntArray(7)
        for (game in games) {
            val end = game.endedAt ?: continue
            val day = ChronoUnit.DAYS.between(monday, Instant.ofEpochMilli(end).atZone(zone).toLocalDate()).toInt()
            if (day in 0..6) counts[day] += 1
        }
        return counts.toList()
    }
}
