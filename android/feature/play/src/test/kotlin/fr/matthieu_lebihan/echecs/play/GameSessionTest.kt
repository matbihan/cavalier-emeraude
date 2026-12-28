package fr.matthieu_lebihan.echecs.play

import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.GameSnapshot
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.Game
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.Position
import fr.matthieu_lebihan.echecs.core.Square
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.WinReason
import fr.matthieu_lebihan.echecs.core.pgn
import fr.matthieu_lebihan.echecs.core.MoveQuality
import fr.matthieu_lebihan.echecs.engine.SearchLimit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class GameSessionTest {
    /** Exécute un test avec son environnement, puis supprime le dossier temporaire. */
    private fun sessionTest(random: Random = FixedRandom(), body: suspend TestScope.(Harness) -> Unit) = runTest {
        val harness = Harness(this, random)
        try {
            body(harness)
        } finally {
            harness.delete()
        }
    }

    /** Quarante demi-coups d'une partie espagnole, sans répétition : aux Blancs de jouer. */
    private val fortyPlies = listOf(
        "e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6", "O-O", "Be7", "Re1", "b5", "Bb3", "d6", "c3", "O-O", "h3", "Nb8", "d4", "Nbd7",
        "Nbd2", "Bb7", "Bc2", "Re8", "Nf1", "Bf8", "Ng3", "g6", "a4", "c5", "d5", "c4", "Bg5", "h6", "Be3", "Nc5", "Qd2", "h5", "Bg5", "Be7",
    )

    private fun snapshot(setup: GameSetup, sans: List<String>): GameSnapshot {
        val game = Game()
        sans.forEach { game.play(it) }
        return GameSnapshot(SavedGame(setup = setup, pgn = game.pgn(), plyCount = sans.size, moveTimes = sans.map { 1.0 }))
    }

    // Coup de l'ordinateur

    @Test
    fun repertoireMoveIsPlayedWithoutEngine() = sessionTest { h ->
        // Mirabelle répond 1…e5 à 1.e4 (son répertoire), sans interroger Stockfish.
        val session = h.session(computerSetup(opponentId = 1))
        assertEquals(1, h.engine.newGames)
        session.humanPlay(move("e2e4"))
        assertTrue(session.isThinking)
        assertNull(session.interactiveColor)
        h.advance(450)
        assertEquals(listOf("e4", "e5"), session.game.moves.map { it.san })
        assertFalse(session.isThinking)
        assertEquals(PieceColor.white, session.interactiveColor)
        assertTrue(h.engine.requests.isEmpty())
    }

    @Test
    fun engineMoveIsPlayedAfterMinimumDelay() = sessionTest { h ->
        h.engine.computer = { result(line(-20, "c7c5")) }
        val session = h.session(computerSetup(opponentId = 10))
        session.humanPlay(move("e2e4"))
        h.advance(449)
        // Le moteur a déjà répondu, mais le coup n'est montré qu'après le délai minimal.
        assertEquals(1, h.engine.computerRequests.size)
        assertEquals(1, session.game.moves.size)
        assertTrue(session.isThinking)
        h.advance(1)
        assertEquals(listOf("e2e4", "c7c5"), session.game.moves.map { it.move.uci })

        val request = h.engine.computerRequests.single()
        assertEquals(Position.startFEN, request.fen)
        assertEquals(listOf("e2e4"), request.moves)
        assertEquals(SearchLimit.MoveTime(1500), request.limit)
        assertEquals(1, request.multiPV)
        assertEquals(20, request.skillLevel)
        assertEquals(listOf(SoundEffect.move, SoundEffect.move), h.sounds.played)
    }

    @Test
    fun computerOpensWhenHumanPlaysBlack() = sessionTest { h ->
        h.engine.computer = { result(line(20, "d2d4")) }
        val session = h.session(computerSetup(opponentId = 10, humanColor = PieceColor.black))
        assertTrue(session.isThinking)
        assertEquals(PieceColor.black, session.bottomColor)
        h.advance(450)
        assertEquals(listOf("d4"), session.game.moves.map { it.san })
        assertEquals(PieceColor.black, session.interactiveColor)
    }

    private val multiPV = result(
        line(30, "e7e5", rank = 1, depth = 1),
        line(10, "d7d5", rank = 2, depth = 1),
        line(0, "g8f6", rank = 3, depth = 1),
        line(-40, "b8c6", rank = 4, depth = 1),
    )

    @Test
    fun deviationPicksAnotherMultiPVLine() = sessionTest(FixedRandom(double = 0.0)) { h ->
        // 1.a4 sort du répertoire de Mirabelle : Stockfish est interrogé avec quatre variantes,
        // et l'aléa (0,0 < 0,5) fait jouer une autre ligne que la meilleure.
        h.engine.computer = { multiPV }
        val session = h.session(computerSetup(opponentId = 1))
        session.humanPlay(move("a2a4"))
        h.advance(450)
        assertEquals("d7d5", session.game.moves.last().move.uci)

        val request = h.engine.computerRequests.single()
        assertEquals(4, request.multiPV)
        assertEquals(0, request.skillLevel)
        assertEquals(SearchLimit.Depth(1), request.limit)
    }

    @Test
    fun noDeviationWhenRandomIsAboveChance() = sessionTest(FixedRandom(double = 0.5)) { h ->
        h.engine.computer = { multiPV }
        val session = h.session(computerSetup(opponentId = 1))
        session.humanPlay(move("a2a4"))
        h.advance(450)
        assertEquals("e7e5", session.game.moves.last().move.uci)
    }

    @Test
    fun illegalOrMissingEngineMoveFallsBackToLegalMove() = sessionTest { h ->
        h.engine.computer = { result(line(0, "a8a1")) }
        val session = h.session(computerSetup(opponentId = 10))
        session.humanPlay(move("e2e4"))
        h.advance(450)
        assertEquals(2, session.game.moves.size)

        h.engine.failing = true
        session.humanPlay(move("d2d4"))
        h.advance(450)
        assertEquals(4, session.game.moves.size)
    }

    // Annulation

    @Test
    fun undoAgainstComputerRemovesBothHalfMoves() = sessionTest { h ->
        h.engine.computer = { request -> result(line(0, if (request.moves.size == 1) "c7c5" else "d7d6")) }
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = false, undo = true, threats = false, explanations = false)))
        assertFalse(session.canUndo)
        session.humanPlay(move("e2e4"))
        h.advance(450)
        session.humanPlay(move("g1f3"))
        h.advance(450)
        assertEquals(4, session.game.moves.size)
        assertEquals(4, h.store.current?.record?.moveTimes?.size)

        assertTrue(session.canUndo)
        session.undo()
        assertEquals(listOf("e4", "c5"), session.game.moves.map { it.san })
        assertEquals(PieceColor.white, session.interactiveColor)
        assertEquals(2, h.store.current?.record?.plyCount)
        assertEquals(2, h.store.current?.record?.moveTimes?.size)

        session.undo()
        assertTrue(session.game.moves.isEmpty())
        assertNull(h.store.current)
        assertFalse(session.canUndo)
    }

    @Test
    fun undoWhileComputerThinksCancelsItsMove() = sessionTest { h ->
        h.engine.computer = { result(line(0, "c7c5")) }
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = false, undo = true, threats = false, explanations = false)))
        session.humanPlay(move("e2e4"))
        h.advance(200)
        session.undo()
        assertFalse(session.isThinking)
        h.advance(1000)
        assertTrue(session.game.moves.isEmpty())
        assertEquals(PieceColor.white, session.interactiveColor)
    }

    @Test
    fun undoIsRefusedWithoutTheAssist() = sessionTest { h ->
        h.engine.computer = { result(line(0, "c7c5")) }
        val session = h.session(computerSetup(opponentId = 10))
        session.humanPlay(move("e2e4"))
        h.advance(450)
        assertFalse(session.canUndo)
        session.undo()
        assertEquals(2, session.game.moves.size)
    }

    @Test
    fun undoInLocalGameRemovesOneHalfMove() = sessionTest { h ->
        val session = h.session(localSetup())
        session.humanPlay(move("e2e4"))
        session.humanPlay(move("e7e5"))
        assertEquals(PieceColor.white, session.bottomColor)
        session.undo()
        assertEquals(listOf("e4"), session.game.moves.map { it.san })
        assertEquals(PieceColor.black, session.interactiveColor)
        assertEquals(PieceColor.black, session.bottomColor)
    }

    // Fins de partie

    @Test
    fun resignationArchivesTheGame() = sessionTest { h ->
        h.engine.computer = { result(line(0, "c7c5")) }
        val setup = computerSetup(opponentId = 10)
        val session = h.session(setup)
        session.humanPlay(move("e2e4"))
        h.advance(450)
        assertNotNull(h.store.current)

        session.resign(PieceColor.white)
        val outcome = GameOutcome.Win(PieceColor.black, WinReason.resignation)
        assertEquals(outcome, session.game.outcome)
        assertTrue(session.showResult)
        assertNull(session.interactiveColor)
        assertEquals(GameMessage(opponent(10).onWin), session.opponentMessage)
        assertEquals(SoundEffect.gameEnd, h.sounds.played.last())

        assertNull(h.store.current)
        val archived = h.store.games.single()
        assertEquals(session.id, archived.id)
        assertEquals(outcome, archived.outcome)
        assertEquals(HumanResult.loss, archived.humanResult)
        assertEquals(2, archived.plyCount)
        assertNotNull(archived.endedAt)

        // Une seconde demande ne réarchive rien.
        session.resign(PieceColor.white)
        assertEquals(1, h.sounds.played.count { it == SoundEffect.gameEnd })
    }

    @Test
    fun checkmateIsArchivedAndPersisted() = sessionTest { h ->
        val session = h.session(localSetup())
        for (uci in listOf("f2f3", "e7e5", "g2g4", "d8h4")) {
            h.advance(2000)
            session.humanPlay(move(uci))
        }
        val outcome = GameOutcome.Win(PieceColor.black, WinReason.checkmate)
        assertEquals(outcome, session.game.outcome)
        assertTrue(session.showResult)
        // Mat : l'échiquier garde le point de vue du joueur qui vient de mater.
        assertEquals(PieceColor.black, session.bottomColor)

        val reloaded = GameStore(h.directory)
        assertNull(reloaded.current)
        val archived = reloaded.games.single()
        assertEquals(outcome, archived.outcome)
        assertEquals(4, archived.plyCount)
        assertEquals(listOf(2.0, 2.0, 2.0, 2.0), archived.moveTimes)
        assertNull(archived.humanResult)
        assertTrue(archived.pgn.contains("[White \"Blancs\"]"))
        assertTrue(archived.pgn.contains("[Result \"0-1\"]"))
        assertTrue(archived.pgn.contains("2. g4 Qh4# 0-1"))
        assertEquals(listOf(SoundEffect.move, SoundEffect.move, SoundEffect.move, SoundEffect.gameEnd), h.sounds.played)
    }

    @Test
    fun drawOfferIsAcceptedWhenComputerIsNotBetter() = sessionTest { h ->
        // −0,20 pion pour le joueur au trait, 40 demi-coups joués : l'ordinateur accepte.
        h.engine.analyse = { result(line(-20, "a4b5")) }
        val setup = computerSetup(opponentId = 10)
        val session = GameSession.resume(snapshot(setup, fortyPlies), h.services)!!
        runCurrent()
        assertEquals(40, session.game.moves.size)
        assertEquals(PieceColor.white, session.interactiveColor)

        session.offerDrawToComputer()
        assertTrue(session.isConsideringDraw)
        runCurrent()
        assertFalse(session.isConsideringDraw)
        assertEquals(GameOutcome.Draw(DrawReason.agreement), session.game.outcome)
        assertEquals(GameMessage(opponent(10).onDraw), session.opponentMessage)
        assertEquals(HumanResult.draw, h.store.games.single().humanResult)
        assertEquals(MoveFeedback.analysisDepth, (h.engine.analysisRequests.single().limit as SearchLimit.Depth).depth)
    }

    @Test
    fun drawOfferIsDeclinedWhenComputerIsBetter() = sessionTest { h ->
        h.engine.analyse = { result(line(-21, "a4b5")) }
        val session = GameSession.resume(snapshot(computerSetup(opponentId = 10), fortyPlies), h.services)!!
        session.offerDrawToComputer()
        runCurrent()
        assertFalse(session.game.isOver)
        assertEquals(GameMessage(R.string.play_game_draw_declined_format, listOf("Nyx")), session.opponentMessage)
        assertTrue(h.store.games.isEmpty())
    }

    @Test
    fun drawOfferIsDeclinedBeforeTwentyMovesOrWithoutEvaluation() = sessionTest { h ->
        h.engine.analyse = { result(line(300, "a4b5")) }
        val early = GameSession.resume(snapshot(computerSetup(opponentId = 10), fortyPlies.take(38)), h.services)!!
        early.offerDrawToComputer()
        runCurrent()
        assertFalse(early.game.isOver)
        assertEquals(R.string.play_game_draw_declined_format, early.opponentMessage?.id)
        early.close()

        // Moteur muet : sans évaluation, pas de nulle.
        h.engine.failing = true
        val blind = GameSession.resume(snapshot(computerSetup(opponentId = 10), fortyPlies), h.services)!!
        blind.offerDrawToComputer()
        runCurrent()
        assertFalse(blind.game.isOver)
        assertEquals(R.string.play_game_draw_declined_format, blind.opponentMessage?.id)
    }

    @Test
    fun threefoldRepetitionCanBeClaimed() = sessionTest { h ->
        val session = h.session(localSetup())
        repeat(2) {
            for (uci in listOf("g1f3", "g8f6", "f3g1", "f6g8")) session.humanPlay(move(uci))
        }
        assertEquals(DrawReason.threefoldRepetition, session.game.claimableDraw)
        session.claimDraw()
        assertEquals(GameOutcome.Draw(DrawReason.threefoldRepetition), session.game.outcome)
        assertEquals(1, h.store.games.size)
    }

    // Pendule

    @Test
    fun flagFallEndsTheGame() = sessionTest { h ->
        val session = h.session(localSetup(timeControl = TimeControl(minutes = 1, increment = 0)))
        assertEquals(60.0, session.remaining(PieceColor.white)!!, 1e-9)
        h.advance(49_000)
        assertEquals(11.0, session.remaining(PieceColor.white)!!, 0.11)
        assertFalse(SoundEffect.lowTime in h.sounds.played)
        h.advance(1_100)
        assertEquals(1, h.sounds.played.count { it == SoundEffect.lowTime })
        h.advance(9_800)
        assertFalse(session.game.isOver)
        h.advance(200)
        assertEquals(GameOutcome.Win(PieceColor.black, WinReason.timeout), session.game.outcome)
        assertTrue(session.showResult)
        assertEquals(0.0, session.remaining(PieceColor.white)!!, 1e-9)
        assertEquals(60.0, session.remaining(PieceColor.black)!!, 1e-9)
        assertEquals(1, h.store.games.size)
        assertEquals(1, h.sounds.played.count { it == SoundEffect.lowTime })
    }

    @Test
    fun clockSwitchesSidesAndAddsIncrement() = sessionTest { h ->
        val session = h.session(localSetup(timeControl = TimeControl(minutes = 3, increment = 2)))
        h.advance(5_000)
        session.humanPlay(move("e2e4"))
        assertEquals(177.0, session.remaining(PieceColor.white)!!, 1e-9)
        h.advance(10_000)
        assertEquals(177.0, session.remaining(PieceColor.white)!!, 1e-9)
        assertEquals(170.0, session.remaining(PieceColor.black)!!, 1e-9)
    }

    @Test
    fun clockIsPausedWhileInactive() = sessionTest { h ->
        val session = h.session(localSetup(timeControl = TimeControl(minutes = 1, increment = 0)))
        session.humanPlay(move("e2e4"))
        h.advance(30_000)
        session.setActive(false)
        h.advance(120_000)
        assertFalse(session.game.isOver)
        assertEquals(30.0, session.remaining(PieceColor.black)!!, 1e-9)
        // La mise en pause sauvegarde la partie, pendule arrêtée.
        assertEquals(30.0, h.store.current!!.clock!!.remaining(PieceColor.black, 1e9), 1e-9)

        session.setActive(true)
        h.advance(5_000)
        session.humanPlay(move("e7e5"))
        assertEquals(25.0, session.remaining(PieceColor.black)!!, 1e-9)
        // Le temps passé en arrière-plan n'est pas du temps de réflexion.
        assertEquals(35.0, h.store.current!!.record.moveTimes!!.last(), 1e-9)
        h.advance(60_000)
        assertEquals(GameOutcome.Win(PieceColor.black, WinReason.timeout), session.game.outcome)
    }

    // Sauvegarde et reprise

    @Test
    fun snapshotIsSavedAfterEachMoveAndResumed() = sessionTest { h ->
        val setup = localSetup(timeControl = TimeControl(minutes = 5, increment = 0))
        val first = h.session(setup)
        assertNull(h.store.current)
        h.advance(4_000)
        first.humanPlay(move("e2e4"))
        assertEquals(1, h.store.current?.record?.plyCount)
        h.advance(6_000)
        first.humanPlay(move("e7e5"))
        h.advance(3_000)
        first.close()

        val saved = GameStore(h.directory).current!!
        assertEquals(first.id, saved.record.id)
        assertEquals(2, saved.record.plyCount)
        assertEquals(listOf(4.0, 6.0), saved.record.moveTimes)
        assertFalse(saved.clock!!.isRunning)

        // Bien plus tard : la pendule reprend où elle s'était arrêtée.
        h.advance(3_600_000)
        val resumed = GameSession.resume(saved, h.services)!!
        runCurrent()
        assertEquals(first.id, resumed.id)
        assertEquals(listOf("e4", "e5"), resumed.game.moves.map { it.san })
        assertEquals(PieceColor.white, resumed.interactiveColor)
        assertEquals(293.0, resumed.remaining(PieceColor.white)!!, 1e-9)
        assertEquals(294.0, resumed.remaining(PieceColor.black)!!, 1e-9)
        assertNull(resumed.opponentMessage)
        h.advance(2_000)
        assertEquals(291.0, resumed.remaining(PieceColor.white)!!, 0.11)

        resumed.humanPlay(move("g1f3"))
        assertEquals(3, h.store.current?.record?.plyCount)
        assertEquals(3, h.store.current?.record?.moveTimes?.size)
    }

    @Test
    fun closedSessionNoLongerPlaysOrSaves() = sessionTest { h ->
        h.engine.computer = { result(line(0, "c7c5")) }
        val session = h.session(computerSetup(opponentId = 10))
        session.humanPlay(move("e2e4"))
        session.close()
        h.store.clearCurrent()
        h.advance(5_000)
        session.setActive(false)
        assertEquals(1, session.game.moves.size)
        assertNull(h.store.current)
    }

    @Test
    fun resumeFailsOnUnreadableOrFinishedGame() = sessionTest { h ->
        val setup = localSetup()
        assertNull(GameSession.resume(GameSnapshot(SavedGame(setup = setup, pgn = "1. e4 Ke7 2. Zz9")), h.services))
        assertNull(GameSession.resume(snapshot(setup, listOf("f3", "e5", "g4", "Qh4#")), h.services))
    }

    @Test
    fun greetingIsShownAtStart() = sessionTest { h ->
        val session = h.session(computerSetup(opponentId = 3))
        assertEquals(GameMessage(opponent(3).greeting), session.opponentMessage)
        assertNull(h.session(localSetup()).opponentMessage)
    }

    // Prémouvement

    @Test
    fun premoveIsPlayedAsSoonAsPossible() = sessionTest { h ->
        h.engine.computer = { request -> result(line(0, if (request.moves.size == 1) "c7c5" else "d7d6")) }
        val session = h.session(computerSetup(opponentId = 10))
        assertNull(session.premoveColor)
        session.humanPlay(move("e2e4"))
        assertEquals(PieceColor.white, session.premoveColor)
        session.setPremove(move("g1f3"))
        assertEquals(move("g1f3"), session.premove)
        assertEquals(1, h.sounds.selections)

        h.advance(450)
        // La réponse de l'ordinateur puis, aussitôt, le prémouvement.
        assertEquals(listOf("e4", "c5", "Nf3"), session.game.moves.map { it.san })
        assertNull(session.premove)
        assertTrue(session.isThinking)
        h.advance(450)
        assertEquals(4, session.game.moves.size)
    }

    @Test
    fun illegalPremoveIsDropped() = sessionTest { h ->
        h.engine.computer = { result(line(0, "e7e5")) }
        val session = h.session(computerSetup(opponentId = 10))
        session.humanPlay(move("e2e4"))
        // Le pion e4 sera bloqué par 1…e5.
        session.setPremove(move("e4e5"))
        h.advance(450)
        assertEquals(2, session.game.moves.size)
        assertNull(session.premove)
        assertEquals(PieceColor.white, session.interactiveColor)
    }

    @Test
    fun premovesCanBeDisabledInSettings() = sessionTest { h ->
        h.settings.premovesEnabled = false
        val session = h.session(computerSetup(opponentId = 10))
        session.humanPlay(move("e2e4"))
        assertNull(session.premoveColor)
        session.setPremove(move("g1f3"))
        assertNull(session.premove)
    }

    // Aides

    @Test
    fun hintComesFromCachedEngineAnalysis() = sessionTest { h ->
        h.engine.analyse = { result(line(25, "d2d4", "d7d5")) }
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = true, undo = false, threats = false, explanations = false)))
        assertTrue(session.canUseHint)
        session.requestHint()
        runCurrent()
        assertEquals(move("d2d4"), session.hint)
        assertFalse(session.isLoadingHint)
        // L'analyse lancée au début du tour est réutilisée : une seule recherche.
        assertEquals(1, h.engine.analysisRequests.size)
        assertEquals(Position.startFEN, h.engine.analysisRequests.single().fen)

        session.humanPlay(move("e2e4"))
        assertNull(session.hint)
        assertFalse(session.canUseHint)
    }

    @Test
    fun explanationComparesPlayedMoveWithEngineChoice() = sessionTest { h ->
        h.engine.computer = { result(line(0, "e7e5")) }
        // Avant le coup : +0,30 avec 1.d4. Après 1.a3 : +0,70 pour l'adversaire.
        h.engine.analyse = { request ->
            if (request.fen == Position.startFEN) result(line(30, "d2d4", "d7d5", "c2c4")) else result(line(70, "e7e5"))
        }
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = false, undo = false, threats = false, explanations = true)))
        session.humanPlay(move("a2a3"))
        h.advance(450)

        val feedback = session.moveFeedback!!
        // Espérance 0,543 → 0,401 : erreur (perte entre 10 % et 20 %).
        assertEquals(MoveQuality.mistake, feedback.grade)
        assertEquals("a3", feedback.playedSAN)
        assertEquals("d4", feedback.bestSAN)
        assertEquals(listOf("d4", "d5", "c4"), feedback.bestLine)
        assertEquals(1.0, feedback.pawnLoss, 1e-9)
        assertEquals(12, feedback.depth)

        // Le coup suivant efface l'explication en attendant la nouvelle.
        session.humanPlay(move("b2b3"))
        assertNull(session.moveFeedback)
    }

    @Test
    fun bestMoveEarnsAnEncouragement() = sessionTest(FixedRandom()) { h ->
        h.engine.computer = { result(line(0, "e7e5")) }
        h.engine.analyse = { result(line(30, "e2e4", "e7e5")) }
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = false, undo = false, threats = false, explanations = true)))
        session.humanPlay(move("e2e4"))
        runCurrent()
        assertEquals(MoveQuality.excellent, session.moveFeedback?.grade)
        assertNull(session.moveFeedback?.bestSAN)
        assertEquals(GameMessage(opponent(10).encouragements.first()), session.opponentMessage)
    }

    @Test
    fun helpSearchGivesWayToComputerMove() = sessionTest { h ->
        h.engine.computer = { result(line(0, "e7e5")) }
        h.engine.analyse = { request ->
            if (request.fen == Position.startFEN) result(line(30, "e2e4")) else result(line(-10, "g1f3"))
        }
        // Les analyses d'aide sont « longues » : elles ne rendent la main qu'à la libération du verrou.
        val hold = CompletableDeferred<Unit>()
        h.engine.analysisHold = hold
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = true, undo = false, threats = false, explanations = true)))
        assertEquals(1, h.engine.analysisRequests.size)

        session.humanPlay(move("a2a3"))
        runCurrent()
        // L'analyse en cours a été interrompue et la recherche de l'adversaire servie aussitôt.
        assertEquals(1, h.engine.cancelledAnalyses)
        assertEquals(1, h.engine.computerRequests.size)
        h.advance(450)
        assertEquals(2, session.game.moves.size)
        assertNull(session.moveFeedback)

        // L'analyse interrompue a été relancée après le coup de l'ordinateur ; une fois le moteur libre, l'explication arrive.
        assertEquals(2, h.engine.analysisRequests.count { it.fen == Position.startFEN })
        hold.complete(Unit)
        runCurrent()
        assertEquals("a3", session.moveFeedback?.playedSAN)
        assertEquals(1, h.engine.cancelledAnalyses)
    }

    @Test
    fun threatenedSquaresListAttackedAndUndefendedPieces() = sessionTest { h ->
        h.engine.computer = { result(line(0, "d7d5")) }
        val session = h.session(computerSetup(opponentId = 10, assists = Assists(hints = false, undo = false, threats = true, explanations = false)))
        assertTrue(session.canShowThreats)
        session.humanPlay(move("e2e4"))
        h.advance(450)
        // Le pion e4 est attaqué par le pion d5 et n'est pas défendu.
        assertTrue(session.threatenedSquares.isEmpty())
        session.showThreats = true
        assertEquals(setOf(Square("e4")!!), session.threatenedSquares)
    }

    @Test
    fun viewingHistoryBlocksMoves() = sessionTest { h ->
        val session = h.session(localSetup(autoFlip = false))
        session.humanPlay(move("e2e4"))
        session.humanPlay(move("e7e5"))
        session.viewedPly = 1
        assertFalse(session.isLive)
        assertEquals(1, session.displayedPly)
        assertEquals(move("e2e4"), session.displayedMove?.move)
        assertNull(session.interactiveColor)
        assertFalse(session.canUndo)
        session.humanPlay(move("g1f3"))
        assertEquals(2, session.game.moves.size)
        assertEquals(PieceColor.white, session.bottomColor)
        session.viewedPly = null
        assertEquals(PieceColor.white, session.interactiveColor)
    }
}
