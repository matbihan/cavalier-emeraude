package fr.matthieu_lebihan.echecs.common

import fr.matthieu_lebihan.echecs.common.board.BoardPiece
import fr.matthieu_lebihan.echecs.common.data.AppSettings
import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.MemoryKeyValueStore
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.data.SoundSynth
import fr.matthieu_lebihan.echecs.common.design.BoardTheme
import fr.matthieu_lebihan.echecs.common.design.frenchSAN
import fr.matthieu_lebihan.echecs.common.game.formatClock
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.GameSnapshot
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.Opponent
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.ChessClock
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.PieceKind
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.Square
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.WinReason
import fr.matthieu_lebihan.echecs.core.move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZoneId
import java.time.ZonedDateTime

class BoardPieceTests {
    private fun track(positions: List<Position>): List<List<BoardPiece>> {
        var pieces = emptyList<BoardPiece>()
        var next = 0
        return positions.map { position ->
            val (list, id) = BoardPiece.reconcile(pieces, position, next)
            pieces = list
            next = id
            list
        }
    }

    @Test
    fun initialPositionCreatesThirtyTwoPieces() {
        val pieces = track(listOf(Position.start)).single()
        assertEquals(32, pieces.size)
        assertEquals(32, pieces.map { it.id }.toSet().size)
    }

    @Test
    fun aMoveKeepsThePieceIdentity() {
        val start = Position.start
        val after = start.applying(Move("e2e4")!!)
        val (before, moved) = track(listOf(start, after))
        val pawn = before.first { it.square == Square("e2") }
        assertEquals(Square("e4"), moved.first { it.id == pawn.id }.square)
        assertEquals(32, moved.size)
    }

    @Test
    fun castlingMovesKingAndRookWithoutCreatingPieces() {
        val position = Position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val after = position.applying(Move("e1g1")!!)
        val (before, castled) = track(listOf(position, after))
        val king = before.first { it.square == Square("e1") }
        val rook = before.first { it.square == Square("h1") }
        assertEquals(Square("g1"), castled.first { it.id == king.id }.square)
        assertEquals(Square("f1"), castled.first { it.id == rook.id }.square)
        assertEquals(before.map { it.id }.toSet(), castled.map { it.id }.toSet())
    }

    @Test
    fun promotionTransformsThePawn() {
        val position = Position("8/4P3/8/8/8/8/8/K6k w - - 0 1")
        val after = position.applying(Move("e7e8q")!!)
        val (before, promoted) = track(listOf(position, after))
        val pawn = before.first { it.piece.kind == PieceKind.pawn }
        val queen = promoted.first { it.id == pawn.id }
        assertEquals(PieceKind.queen, queen.piece.kind)
        assertEquals(Square("e8"), queen.square)
    }

    @Test
    fun captureRemovesTheCapturedPiece() {
        val game = Game()
        for (san in listOf("e4", "d5", "exd5")) game.play(game.position.move(fromSAN = san)!!)
        val states = track(listOf(Position.start, game.position(2), game.position(3)))
        assertEquals(32, states[1].size)
        assertEquals(31, states[2].size)
    }
}

class FormatTests {
    @Test
    fun clockFormats() {
        assertEquals("5:00", formatClock(300.0))
        assertEquals("0:59", formatClock(58.2))
        assertEquals("0:19.9", formatClock(19.95))
        assertEquals("0:00.0", formatClock(0.0))
        assertEquals("0:00.0", formatClock(-3.0))
        assertEquals("1:00:00", formatClock(3600.0))
        assertEquals("1:30:05", formatClock(5405.0))
        assertEquals("23:59:59", formatClock(86_399.0))
        assertEquals("2 j 5 h", formatClock(190_800.0))
    }

    @Test
    fun frenchNotation() {
        assertEquals("Cf3", frenchSAN("Nf3"))
        assertEquals("Dxe5+", frenchSAN("Qxe5+"))
        assertEquals("Tad1", frenchSAN("Rad1"))
        assertEquals("Fb5", frenchSAN("Bb5"))
        assertEquals("Rg1", frenchSAN("Kg1"))
        assertEquals("O-O", frenchSAN("O-O"))
        assertEquals("e8=D#", frenchSAN("e8=Q#"))
    }
}

class SoundSynthTests {
    @Test
    fun everyEffectIsAValidMonoSixteenBitWave() {
        for (effect in SoundEffect.entries) {
            val wave = SoundSynth.wave(effect)
            val buffer = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("RIFF", String(wave, 0, 4))
            assertEquals("WAVE", String(wave, 8, 4))
            assertEquals(wave.size - 8, buffer.getInt(4))
            assertEquals(1, buffer.getShort(22).toInt())
            assertEquals(SoundSynth.SAMPLE_RATE, buffer.getInt(24))
            assertEquals(16, buffer.getShort(34).toInt())
            assertEquals(wave.size - 44, buffer.getInt(40))
            var peak = 0
            for (i in 44 until wave.size step 2) peak = maxOf(peak, kotlin.math.abs(buffer.getShort(i).toInt()))
            assertTrue("effet ${effect.name} audible", peak > 3000)
            assertTrue("effet ${effect.name} sans saturation", peak <= Short.MAX_VALUE)
        }
    }
}

class AppSettingsTests {
    @Test
    fun defaultsAndPersistence() {
        val store = MemoryKeyValueStore()
        val settings = AppSettings(store)
        assertEquals(BoardTheme.emerald, settings.boardTheme)
        assertEquals("Joueur", settings.displayName)
        settings.boardTheme = BoardTheme.sand
        settings.playerName = "  Une très longue chaîne de caractères  "
        settings.soundVolume = 3.0

        val reloaded = AppSettings(store)
        assertEquals(BoardTheme.sand, reloaded.boardTheme)
        assertEquals(20, reloaded.playerName.length)
        assertEquals(1.0, reloaded.soundVolume, 0.0)
    }

    @Test
    fun emptyNameFallsBackToDefault() {
        val settings = AppSettings(MemoryKeyValueStore(), "Joueur")
        settings.playerName = "   "
        assertEquals("Joueur", settings.displayName)
    }

    @Test
    fun quickPlayUsesLastSetupWithCurrentName() {
        val settings = AppSettings(MemoryKeyValueStore())
        val first = settings.quickPlaySetup()
        assertEquals(GameMode.Ai(3), first.mode)
        assertNull(first.timeControl)

        settings.lastSetup = GameSetup.againstComputer(Opponent.all[4], PieceColor.black, "Ancien", TimeControl(minutes = 5, increment = 0), Assists.none)
        settings.playerName = "Nouveau"
        val quick = settings.quickPlaySetup()
        assertEquals("Nouveau", quick.blackName)
        assertEquals("Balthazar", quick.whiteName)
        assertEquals(Assists.none, quick.assists)
    }

    @Test
    fun corruptedStorageFallsBackToDefaults() {
        val store = MemoryKeyValueStore()
        store.write("chessarena.settings.v1", "{ceci n'est pas du JSON")
        assertTrue(AppSettings(store).soundsEnabled)
    }
}

class GameStoreTests {
    @get:Rule
    val folder = TemporaryFolder()

    private fun aiGame(color: PieceColor, outcome: GameOutcome?, endedAt: Long? = 1_000L) = SavedGame(
        setup = GameSetup.againstComputer(Opponent.all[0], color, "Moi", null, Assists()),
        outcome = outcome,
        endedAt = endedAt,
        pgn = "1. e4 e5 *",
        plyCount = 2,
    )

    @Test
    fun archivePersistsAndNotifiesOnce() {
        val store = GameStore(folder.root)
        var notified = 0
        store.onArchive.add { notified += 1 }
        val record = aiGame(PieceColor.white, GameOutcome.Win(PieceColor.white, WinReason.checkmate))
        store.saveCurrent(GameSnapshot(record, ChessClock(TimeControl(minutes = 3, increment = 2))))
        assertNotNull(GameStore(folder.root).current?.clock)

        store.archive(record)
        store.archive(record.copy(plyCount = 4))
        assertEquals(1, notified)
        assertNull(store.current)

        val reloaded = GameStore(folder.root)
        assertEquals(1, reloaded.games.size)
        assertEquals(4, reloaded.games[0].plyCount)
        assertEquals(record.outcome, reloaded.games[0].outcome)
        assertNull(reloaded.current)
    }

    @Test
    fun statsCountOnlyComputerGamesAndTrackTheStreak() {
        val store = GameStore(folder.root)
        val whiteWin = GameOutcome.Win(PieceColor.white, WinReason.checkmate)
        // Archivées de la plus ancienne à la plus récente.
        store.archive(aiGame(PieceColor.white, GameOutcome.Draw(DrawReason.stalemate)))
        store.archive(aiGame(PieceColor.black, whiteWin))
        store.archive(aiGame(PieceColor.white, whiteWin))
        store.archive(aiGame(PieceColor.black, GameOutcome.Win(PieceColor.black, WinReason.resignation)))
        store.archive(SavedGame(setup = GameSetup(GameMode.Local, whiteName = "A", blackName = "B"), outcome = whiteWin))
        store.archive(SavedGame(setup = GameSetup(GameMode.Online("g1"), whiteName = "A", blackName = "B"), outcome = whiteWin))

        val stats = store.stats
        assertEquals(6, stats.total)
        assertEquals(2, stats.wins)
        assertEquals(1, stats.losses)
        assertEquals(1, stats.draws)
        assertEquals(1, stats.winsAsWhite)
        assertEquals(2, stats.gamesAsWhite)
        assertEquals(1, stats.winsAsBlack)
        assertEquals(2, stats.gamesAsBlack)
        assertEquals(2, stats.winStreak)
        assertEquals(0.5, stats.winRate!!, 1e-9)
        assertNull(store.games.first { it.setup.mode == GameMode.Local }.humanResult)
        assertEquals(HumanResult.win, store.games.first { it.setup.mode is GameMode.Online }.humanResult)
    }

    @Test
    fun deleteNotifiesWithIdentifier() {
        val store = GameStore(folder.root)
        val deleted = ArrayList<String?>()
        store.onDelete.add { deleted.add(it) }
        val record = aiGame(PieceColor.white, null)
        store.archive(record)
        store.delete(record.id)
        store.deleteAll()
        assertEquals(listOf(record.id, null), deleted)
        assertTrue(GameStore(folder.root).games.isEmpty())
    }

    @Test
    fun weeklyCountsStartOnMonday() {
        val zone = ZoneId.of("Europe/Paris")
        fun at(day: Int, hour: Int) = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()
        val store = GameStore(folder.root)
        store.archive(aiGame(PieceColor.white, null, endedAt = at(28, 9)))   // lundi
        store.archive(aiGame(PieceColor.white, null, endedAt = at(28, 23)))  // lundi
        store.archive(aiGame(PieceColor.white, null, endedAt = at(30, 12)))  // mercredi
        store.archive(aiGame(PieceColor.white, null, endedAt = at(27, 12)))  // dimanche précédent
        store.archive(aiGame(PieceColor.white, null, endedAt = null))
        assertEquals(listOf(2, 0, 1, 0, 0, 0, 0), store.gamesPerDayThisWeek(now = at(31, 10), zone = zone))
    }

    @Test
    fun unreadableFileIsIgnored() {
        folder.root.resolve("games.json").writeText("pas du JSON")
        val store = GameStore(folder.root)
        assertTrue(store.games.isEmpty())
        assertFalse(store.games.any())
    }
}
