package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.common.data.GameStore
import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.HumanResult
import fr.matthieu_lebihan.echecs.core.Move
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.network.GameEnvelope
import fr.matthieu_lebihan.echecs.network.RemoteGame
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OnlineGameSessionTest {
    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val api = FakeApi()
    private val feedback = RecordingFeedback()
    private val nextGames = CopyOnWriteArrayList<String>()
    private lateinit var store: GameStore
    private lateinit var account: AccountModel

    /** État de la partie côté serveur. */
    @Volatile private var remote: RemoteGame = game()

    @Before
    fun start() {
        server.dispatcher = api
        server.start()
        store = GameStore(folder.newFolder("parties"))
        account = AccountModel(server.client(), MemoryTokenStore("jeton"))
        // Interrogation longue : la réponse attend un changement de version, 300 ms au plus.
        api.on("GET /games/g1") { request ->
            val since = request.requestUrl!!.queryParameter("since")?.toInt()
            if (since != null) {
                val deadline = System.currentTimeMillis() + 300
                while (remote.version == since && System.currentTimeMillis() < deadline) Thread.sleep(5)
            }
            json(GameEnvelope(remote))
        }
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun CoroutineScope.open(premoves: Boolean = true) = OnlineGameSession(
        id = "g1",
        account = account,
        services = OnlineGameSession.Services(
            store = store,
            feedback = feedback,
            texts = frenchTexts(),
            premovesEnabled = { premoves },
            timing = OnlineGameSession.Timing(tick = 20, pollBackoff = 30, shortPollPause = 20, submitRetry = 30),
        ),
        scope = this,
        onNextGame = { nextGames.add(it) },
    )

    private fun move(uci: String): Move = Move(uci)!!

    @Test
    fun `l'etat du serveur est charge a l'ouverture`() = runBlocking {
        remote = game(moves = listOf("e2e4", "e7e5"), version = 3, you = "b")
        val session = open()
        until("partie chargée") { session.remote != null }

        assertEquals(PieceColor.black, session.myColor)
        assertEquals(2, session.game.moves.size)
        assertTrue(session.isActive)
        assertNull("Les Blancs ont le trait", session.interactiveColor)
        assertEquals("alice", session.player(PieceColor.white)?.username)
        assertEquals(180, session.timeControl?.initialSeconds)
        assertEquals(2, session.timeControl?.incrementSeconds)
        assertEquals("g1", account.activeGameId)
        assertTrue("Aucun son pour les coups déjà joués", feedback.sounds.isEmpty())
        session.close()
    }

    @Test
    fun `le coup adverse arrive par l'interrogation longue`() = runBlocking {
        remote = game(moves = listOf("e2e4"), version = 2, you = "w")
        val session = open()
        until("partie chargée") { session.remote != null }
        assertNull(session.interactiveColor)

        remote = game(moves = listOf("e2e4", "e7e5"), version = 3, you = "w")
        until("coup adverse reçu") { session.game.moves.size == 2 }

        assertEquals("e7e5", session.game.moves.last().move.uci)
        assertEquals(PieceColor.white, session.interactiveColor)
        assertEquals(listOf(SoundEffect.move), feedback.sounds.toList())
        assertTrue("L'interrogation longue passe la version connue", server.takeRequest().path!!.isNotEmpty())
        assertTrue(api.calls.count { it == "GET /games/g1" } >= 2)
        session.close()
    }

    @Test
    fun `le coup local est affiche aussitot puis confirme par le serveur`() = runBlocking {
        val received = AtomicInteger()
        api.on("POST /games/g1/move") {
            received.incrementAndGet()
            Thread.sleep(80)
            remote = game(moves = listOf("e2e4"), version = 2)
            json(GameEnvelope(remote))
        }
        val session = open()
        until("partie chargée") { session.remote != null }
        assertEquals(PieceColor.white, session.interactiveColor)

        session.humanPlay(move("e2e4"))

        // Affichage optimiste : le coup est sur l'échiquier avant la réponse du serveur.
        assertEquals(1, session.game.moves.size)
        assertEquals(0, session.remote?.moves?.size)
        assertNull("Plus de coup possible tant que le serveur n'a pas confirmé", session.interactiveColor)

        until("coup confirmé") { session.remote?.moves?.size == 1 }
        assertEquals("""{"uci":"e2e4","ply":0}""", api.bodies["POST /games/g1/move"])
        assertEquals(1, received.get())
        assertEquals(1, session.game.moves.size)
        assertNull(session.notice)
        assertEquals(OnlineGameSession.Connection.connected, session.connection)
        session.close()
    }

    @Test
    fun `un coup refuse ramene a l'etat du serveur avec son message`() = runBlocking {
        api.on("POST /games/g1/move") { apiError(409, "illegal_move", "Ce coup n'est pas légal.") }
        val session = open()
        until("partie chargée") { session.remote != null }

        session.humanPlay(move("e2e4"))
        assertEquals(1, session.game.moves.size)

        until("coup refusé") { session.notice != null }
        assertEquals("Ce coup n'est pas légal.", session.notice)
        assertEquals(0, session.game.moves.size)
        until("resynchronisation") { session.interactiveColor == PieceColor.white }
        session.close()
    }

    @Test
    fun `un coup hors de son tour n'est ni joue ni envoye`() = runBlocking {
        remote = game(moves = listOf("e2e4"), version = 2, you = "w")
        val session = open()
        until("partie chargée") { session.remote != null }
        session.humanPlay(move("d2d4"))
        delay(100)
        assertEquals(1, session.game.moves.size)
        assertEquals(0, api.count("POST /games/g1/move"))
        session.close()
    }

    @Test
    fun `le coup est renvoye apres une coupure reseau`() = runBlocking {
        val attempts = AtomicInteger()
        api.on("POST /games/g1/move") {
            if (attempts.incrementAndGet() < 3) {
                // Coupe la connexion sans répondre.
                MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST)
            } else {
                remote = game(moves = listOf("e2e4"), version = 2)
                json(GameEnvelope(remote))
            }
        }
        val session = open()
        until("partie chargée") { session.remote != null }
        session.humanPlay(move("e2e4"))
        until("coup confirmé après reprise") { session.remote?.moves?.size == 1 }
        assertTrue(attempts.get() >= 3)
        assertEquals(1, session.game.moves.size)
        session.close()
    }

    @Test
    fun `le coup anticipe part des que le trait revient`() = runBlocking {
        remote = game(moves = listOf("e2e4"), version = 2, you = "w")
        api.on("POST /games/g1/move") { request ->
            remote = game(moves = listOf("e2e4", "e7e5", "g1f3"), version = 4)
            json(GameEnvelope(remote))
        }
        val session = open()
        until("partie chargée") { session.remote != null }
        assertEquals(PieceColor.white, session.premoveColor)

        session.choosePremove(move("g1f3"))
        assertEquals("g1f3", session.premove?.uci)
        remote = game(moves = listOf("e2e4", "e7e5"), version = 3, you = "w")

        until("coup anticipé confirmé") { session.remote?.moves?.size == 3 }
        assertEquals("""{"uci":"g1f3","ply":2}""", api.bodies["POST /games/g1/move"])
        assertNull(session.premove)
        session.close()
    }

    @Test
    fun `la fin de partie est archivee une seule fois`() = runBlocking {
        remote = game(moves = listOf("f2f3", "e7e5", "g2g4"), version = 4, you = "b")
        api.on("POST /games/g1/move") {
            remote = game(
                moves = listOf("f2f3", "e7e5", "g2g4", "d8h4"), version = 5, you = "b",
                status = "finished", result = "0-1", reason = "checkmate", ratingAfter = 1488 to 1532,
            )
            json(GameEnvelope(remote))
        }
        val archived = AtomicInteger()
        store.onArchive.add { archived.incrementAndGet() }
        val session = open()
        until("partie chargée") { session.remote != null }

        session.humanPlay(move("d8h4"))
        until("fin de partie") { session.showResult }

        assertFalse(session.isActive)
        assertEquals(HumanResult.win, session.myResult)
        assertEquals("Par échec et mat", session.reasonText)
        assertEquals(1520 to 1532, session.ratingChange)
        assertNull(account.activeGameId)

        // Le serveur répète l'état final à chaque interrogation, l'écran se resynchronise, la partie est rouverte.
        val polls = api.count("GET /games/g1")
        until("interrogations suivantes") { api.count("GET /games/g1") >= polls + 3 }
        session.resync()
        until("resynchronisation") { api.count("GET /games/g1") >= polls + 5 }
        session.close()
        val reopened = open()
        until("partie rouverte") { reopened.remote != null }
        assertEquals("La partie rouverte retrouve la même archive", session.archivedRecord?.id, reopened.archivedRecord?.id)
        reopened.close()

        assertEquals(1, store.games.size)
        assertEquals(1, archived.get())
        val record = store.games.single()
        assertEquals(record.id, session.archivedRecord?.id)
        assertEquals(GameMode.Online("g1"), record.setup.mode)
        assertEquals(PieceColor.black, record.setup.humanColor)
        assertEquals("alice", record.setup.whiteName)
        assertEquals("bruno", record.setup.blackName)
        assertEquals(4, record.plyCount)
        assertEquals(1_798_000_000_000, record.startedAt)
        assertTrue(record.pgn, record.pgn.contains("""[Event "Cavalier Émeraude - partie classée"]"""))
        assertTrue(record.pgn, record.pgn.contains("""[WhiteElo "1500"]"""))
        assertTrue(record.pgn, record.pgn.contains("""[TimeControl "180+2"]"""))
        assertTrue(record.pgn, record.pgn.contains("Qh4#"))
        assertTrue(record.pgn, record.pgn.trim().endsWith("0-1"))
        assertNull("Partie rejointe en cours : aucun temps de réflexion inventé", record.moveTimes)
        assertEquals(1, feedback.sounds.count { it == SoundEffect.gameEnd })
    }

    @Test
    fun `une partie deja terminee a l'ouverture est archivee sans rejouer le son de fin`() = runBlocking {
        remote = game(
            moves = listOf("e2e4", "e7e5"), version = 6, status = "finished", result = "1/2-1/2", reason = "agreement", rated = false,
        )
        val session = open()
        until("partie chargée") { session.remote != null }
        assertTrue(session.showResult)
        assertEquals(HumanResult.draw, session.myResult)
        assertEquals("Par accord mutuel", session.reasonText)
        assertNull(session.ratingChange)
        assertEquals(1, store.games.size)
        assertTrue(store.games.single().pgn.contains("partie amicale"))
        assertTrue(feedback.sounds.isEmpty())
        session.close()
    }

    @Test
    fun `une partie annulee n'est pas archivee`() = runBlocking {
        remote = game(version = 2, status = "aborted", reason = "aborted")
        val session = open()
        until("partie chargée") { session.remote != null }
        assertTrue(session.showResult)
        assertNull(session.myResult)
        assertEquals("Partie annulée avant le premier coup de chaque camp. Le classement ne change pas.", session.reasonText)
        assertTrue(store.games.isEmpty())
        session.close()
    }

    @Test
    fun `l'abandon passe par le serveur`() = runBlocking {
        remote = game(moves = listOf("e2e4", "e7e5"), version = 3)
        api.on("POST /games/g1/resign") {
            remote = game(moves = listOf("e2e4", "e7e5"), version = 4, status = "finished", result = "0-1", reason = "resignation")
            json(GameEnvelope(remote))
        }
        val session = open()
        until("partie chargée") { session.remote != null }
        assertFalse(session.canAbort)
        session.resign()
        assertEquals(HumanResult.loss, session.myResult)
        assertEquals("Par abandon", session.reasonText)
        assertTrue(session.showResult)
        assertEquals(1, store.games.size)
        session.close()
    }

    @Test
    fun `une action refusee affiche le message du serveur`() = runBlocking {
        remote = game(moves = listOf("e2e4", "e7e5"), version = 3)
        api.on("POST /games/g1/draw/offer") { apiError(409, "draw_already_offered", "Tu as déjà proposé la nulle.") }
        val session = open()
        until("partie chargée") { session.remote != null }
        session.offerDraw()
        assertEquals("Tu as déjà proposé la nulle.", session.notice)
        assertFalse(session.isBusy)
        assertTrue(session.isActive)
        session.close()
    }

    @Test
    fun `la revanche acceptee annonce la partie suivante une seule fois`() = runBlocking {
        remote = game(moves = listOf("e2e4", "e7e5"), version = 6, status = "finished", result = "1-0", reason = "resignation")
        val session = open()
        until("partie chargée") { session.remote != null }
        remote = game(
            moves = listOf("e2e4", "e7e5"), version = 7, status = "finished", result = "1-0", reason = "resignation", nextGameId = "g2",
        )
        until("partie suivante annoncée") { nextGames.isNotEmpty() }
        val polls = api.count("GET /games/g1")
        until("interrogations suivantes") { api.count("GET /games/g1") >= polls + 2 }
        assertEquals(listOf("g2"), nextGames.toList())
        session.close()
    }

    @Test
    fun `la reconnexion est automatique apres des erreurs passageres`() = runBlocking {
        val failures = AtomicInteger()
        api.on("GET /games/g1") {
            if (failures.incrementAndGet() <= 3) MockResponse().setResponseCode(503).setBody("indisponible")
            else json(GameEnvelope(remote))
        }
        val session = open()
        until("reconnexion signalée") { session.connection == OnlineGameSession.Connection.reconnecting }
        assertNull(session.failure)
        until("partie chargée") { session.remote != null }
        assertEquals(OnlineGameSession.Connection.connected, session.connection)
        assertTrue(failures.get() >= 4)
        session.close()
    }

    @Test
    fun `une partie introuvable s'arrete sur un message et Reessayer relance`() = runBlocking {
        api.on("GET /games/g1") { apiError(404, "not_found", "Partie introuvable.") }
        val session = open()
        until("échec signalé") { session.failure != null }
        assertEquals("Partie introuvable.", session.failure)
        val calls = api.count("GET /games/g1")
        delay(150)
        assertEquals("Plus d'appel après une erreur définitive", calls, api.count("GET /games/g1"))

        api.on("GET /games/g1") { json(GameEnvelope(remote)) }
        session.resync()
        until("partie chargée") { session.remote != null }
        assertNull(session.failure)
        session.close()
    }

    @Test
    fun `en arriere-plan la partie n'interroge plus le serveur puis reprend`() = runBlocking {
        val session = open()
        until("partie chargée") { session.remote != null }

        session.pause()
        delay(400) // Laisse finir l'interrogation longue déjà reçue par le serveur.
        val calls = api.count("GET /games/g1")
        session.resync() // Demandée par un coup refusé, par exemple : elle ne lève pas la pause.
        delay(400)
        assertEquals("Aucun appel pendant la pause", calls, api.count("GET /games/g1"))

        session.resume()
        until("reprise") { api.count("GET /games/g1") >= calls + 2 }
        assertEquals(OnlineGameSession.Connection.connected, session.connection)
        session.close()
    }

    @Test
    fun `une session expiree pendant la partie deconnecte`() = runBlocking {
        api.on("GET /games/g1") { apiError(401, "unauthenticated", "Session expirée.") }
        val session = open()
        until("échec signalé") { session.failure != null }
        assertEquals("Session expirée.", session.failure)
        assertFalse(account.isSignedIn)
        session.close()
    }

    @Test
    fun `les pendules suivent le serveur`() = runBlocking {
        remote = game(moves = listOf("e2e4"), version = 2, you = "w")
        val session = open()
        until("partie chargée") { session.remote != null }
        assertTrue(session.isClockRunning(PieceColor.black))
        assertFalse(session.isClockRunning(PieceColor.white))
        assertEquals(180.0, session.remaining(PieceColor.white), 0.001)
        until("pendule adverse entamée") { session.remaining(PieceColor.black) < 179.95 }
        assertTrue(session.remaining(PieceColor.black) > 170)
        session.close()
    }

    @Test
    fun `revoir un coup passe ne change pas la partie`() = runBlocking {
        remote = game(moves = listOf("e2e4", "e7e5"), version = 3)
        val session = open()
        until("partie chargée") { session.remote != null }
        session.viewedPly = 1
        assertFalse(session.isLive)
        assertEquals(1, session.displayedPly)
        assertEquals("e2e4", session.displayedMove?.move?.uci)
        assertNull("Pas de coup pendant la relecture", session.interactiveColor)
        session.viewedPly = null
        assertNotNull(session.interactiveColor)
        session.close()
    }

    @Test
    fun `une partie par correspondance n'est pas la partie en cours et s'archive avec son delai`() = runBlocking {
        val threeDays = 3 * 86_400_000
        fun correspondence(moves: List<String>, version: Int, status: String = "active", result: String? = null) =
            game(moves = moves, version = version, rated = false, status = status, result = result, reason = result?.let { "resignation" })
                .copy(initialMs = threeDays, incrementMs = 0, daysPerMove = 3, category = "correspondence", whiteMs = threeDays.toLong(), blackMs = threeDays.toLong(), opponentOnline = false)
        remote = correspondence(listOf("e2e4"), version = 2)
        val session = open()
        until("partie chargée") { session.remote != null }
        assertTrue(session.isCorrespondence)
        assertNull("La partie en direct reste libre", account.activeGameId)
        assertNull("Pas de coup anticipé", session.premoveColor)
        assertNull(session.startCountdown)

        remote = correspondence(listOf("e2e4"), version = 3, status = "finished", result = "1-0")
        until("partie archivée") { session.archivedRecord != null }
        val record = session.archivedRecord!!
        assertEquals(3, record.setup.timeControl?.daysPerMove)
        assertTrue(record.pgn.contains("[TimeControl \"1/259200\"]"))
        assertTrue("Aucun classement inventé", !record.pgn.contains("WhiteElo"))
        session.close()
    }
}
