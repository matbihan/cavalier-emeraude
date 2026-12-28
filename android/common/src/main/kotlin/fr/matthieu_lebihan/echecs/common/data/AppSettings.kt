package fr.matthieu_lebihan.echecs.common.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.board.BoardStyle
import fr.matthieu_lebihan.echecs.common.design.AppearanceMode
import fr.matthieu_lebihan.echecs.common.design.BoardTheme
import fr.matthieu_lebihan.echecs.common.design.PieceStyle
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.Opponent
import fr.matthieu_lebihan.echecs.core.PieceColor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Petit stockage clé → texte, pour que les préférences se testent sans Android. */
interface KeyValueStore {
    fun read(key: String): String?
    fun write(key: String, value: String?)
}

class MemoryKeyValueStore : KeyValueStore {
    private val values = HashMap<String, String>()
    override fun read(key: String): String? = values[key]
    override fun write(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

class PreferencesKeyValueStore(context: Context, name: String) : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun read(key: String): String? = prefs.getString(key, null)
    override fun write(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

val StorageJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Préférences de l'utilisateur, persistées en JSON dans les préférences de l'application. */
class AppSettings(private val store: KeyValueStore, private val defaultPlayerName: String = "Joueur") {
    @Serializable
    private data class Stored(
        val appearance: AppearanceMode = AppearanceMode.dark,
        val boardTheme: BoardTheme = BoardTheme.emerald,
        val pieceStyle: PieceStyle = PieceStyle.arena,
        val soundsEnabled: Boolean = true,
        val soundVolume: Double = 0.7,
        val hapticsEnabled: Boolean = true,
        val showLegalMoves: Boolean = true,
        val showCoordinates: Boolean = true,
        val premovesEnabled: Boolean = true,
        val playerName: String? = null,
        val avatarSymbol: String = "person.fill",
        val avatarColorHex: Long = 0x19C28A,
        val lastSetup: GameSetup? = null,
    )

    private var stored by mutableStateOf(
        store.read(KEY)?.let { runCatching { StorageJson.decodeFromString(Stored.serializer(), it) }.getOrNull() } ?: Stored(),
    )

    private fun update(transform: (Stored) -> Stored) {
        stored = transform(stored)
        store.write(KEY, StorageJson.encodeToString(Stored.serializer(), stored))
    }

    var appearance: AppearanceMode get() = stored.appearance; set(v) = update { it.copy(appearance = v) }
    var boardTheme: BoardTheme get() = stored.boardTheme; set(v) = update { it.copy(boardTheme = v) }
    var pieceStyle: PieceStyle get() = stored.pieceStyle; set(v) = update { it.copy(pieceStyle = v) }
    var soundsEnabled: Boolean get() = stored.soundsEnabled; set(v) = update { it.copy(soundsEnabled = v) }
    var soundVolume: Double get() = stored.soundVolume; set(v) = update { it.copy(soundVolume = v.coerceIn(0.0, 1.0)) }
    var hapticsEnabled: Boolean get() = stored.hapticsEnabled; set(v) = update { it.copy(hapticsEnabled = v) }
    var showLegalMoves: Boolean get() = stored.showLegalMoves; set(v) = update { it.copy(showLegalMoves = v) }
    var showCoordinates: Boolean get() = stored.showCoordinates; set(v) = update { it.copy(showCoordinates = v) }
    var premovesEnabled: Boolean get() = stored.premovesEnabled; set(v) = update { it.copy(premovesEnabled = v) }
    var avatarSymbol: String get() = stored.avatarSymbol; set(v) = update { it.copy(avatarSymbol = v) }
    var avatarColorHex: Long get() = stored.avatarColorHex; set(v) = update { it.copy(avatarColorHex = v) }

    var playerName: String
        get() = stored.playerName ?: defaultPlayerName
        set(v) = update { it.copy(playerName = v.take(20)) }

    /** Nom affiché, jamais vide. */
    val displayName: String get() = playerName.trim().ifEmpty { defaultPlayerName }

    /** Dernière configuration utilisée : sert au bouton « Jouer maintenant ». */
    var lastSetup: GameSetup? get() = stored.lastSetup; set(v) = update { it.copy(lastSetup = v) }

    val boardStyle: BoardStyle get() = BoardStyle(boardTheme, pieceStyle, showCoordinates, showLegalMoves)

    /** Configuration lancée par « Jouer maintenant » : la dernière utilisée, sinon un adversaire accessible. */
    fun quickPlaySetup(): GameSetup {
        val setup = lastSetup
        if (setup != null) {
            if (setup.mode is GameMode.Ai) {
                return if (setup.humanColor == PieceColor.white) setup.copy(whiteName = displayName) else setup.copy(blackName = displayName)
            }
            if (setup.mode is GameMode.Local) return setup
        }
        return GameSetup.againstComputer(Opponent.all[2], PieceColor.white, displayName, null, Assists())
    }

    companion object {
        private const val KEY = "chessarena.settings.v1"
        val avatarSymbols = listOf("person.fill", "crown.fill", "star.fill", "bolt.fill", "leaf.fill", "flame.fill", "moon.fill", "pawprint.fill", "heart.fill", "eyeglasses")
        val avatarColors = listOf<Long>(0x19C28A, 0xE3B85C, 0x5B8DEF, 0xE5484D, 0x8C7AE6, 0xE0803A, 0x2BB5A0, 0x6B7786)
    }
}
