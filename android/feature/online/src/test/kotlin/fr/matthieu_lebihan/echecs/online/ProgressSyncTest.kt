package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.common.data.ProgressVault
import fr.matthieu_lebihan.echecs.common.data.syncKey
import fr.matthieu_lebihan.echecs.common.data.syncValue
import fr.matthieu_lebihan.echecs.common.data.toSavedGame
import fr.matthieu_lebihan.echecs.common.model.Assists
import fr.matthieu_lebihan.echecs.common.model.GameMode
import fr.matthieu_lebihan.echecs.common.model.GameSetup
import fr.matthieu_lebihan.echecs.common.model.SavedGame
import fr.matthieu_lebihan.echecs.core.DrawReason
import fr.matthieu_lebihan.echecs.core.EngagementState
import fr.matthieu_lebihan.echecs.core.GameOutcome
import fr.matthieu_lebihan.echecs.core.PieceColor
import fr.matthieu_lebihan.echecs.core.SyncGame
import fr.matthieu_lebihan.echecs.core.SyncResponse
import fr.matthieu_lebihan.echecs.core.TimeControl
import fr.matthieu_lebihan.echecs.core.TrainingProgress
import fr.matthieu_lebihan.echecs.core.absorbOthers
import fr.matthieu_lebihan.echecs.core.merge
import fr.matthieu_lebihan.echecs.network.HealthResponse
import fr.matthieu_lebihan.echecs.network.MeResponse
import fr.matthieu_lebihan.echecs.network.OkResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class MemoryVault : ProgressVault {
    override var games: List<SavedGame> = emptyList()
    override var training = TrainingProgress()
    override var engagement = EngagementState(day = 5)
    override val today = 5
    override var onLocalChange: () -> Unit = {}
    override var onPlayerDelete: (List<SavedGame>) -> Unit = {}

    override fun merge(response: SyncResponse, added: List<SavedGame>, removed: Set<String>, requestDay: Int) {
        training = training.merge(response.training)
        engagement = engagement.merge(response.engagement, requestDay)
        games = games.filter { it.syncKey !in removed } + added
    }

    override fun forgetLevelDate() {
        training = training.copy(levelAt = null)
    }

    override fun absorbOthers() {
        engagement = engagement.absorbOthers()
    }

    override fun clear() {
        games = emptyList()
        training = TrainingProgress()
        engagement = EngagementState(day = 5)
    }
}

class ProgressSyncTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val api = FakeApi()
    private val vault = MemoryVault()
    private val route = "POST /me/progress"

    private val draw = SavedGame(
        setup = GameSetup(GameMode.Ai(3), PieceColor.black, TimeControl(3, 2).copy(initialSeconds = 90), "Séraphine", "Élodie", Assists.none),
        startedAt = 1000, endedAt = 2000, pgn = "1. e4", outcome = GameOutcome.Draw(DrawReason.agreement), plyCount = 1, moveTimes = listOf(1.5),
    )

    @Before
    fun start() {
        server.dispatcher = api
        server.start()
        api.on("GET /health") { json(HealthResponse("ok", progress = true)) }
        signedInAs("u1")
        api.on(route) { answer() }
        api.on("POST /auth/logout") { json(OkResponse(true)) }
    }

    @After
    fun stop() = server.shutdown()

    private fun signedInAs(id: String) = api.on("GET /me") { json(MeResponse(user(id = id))) }

    private fun answer(games: String = "[]", deleted: String = "[]"): MockResponse = MockResponse().setHeader("Content-Type", "application/json").setBody(
        """{"revision":4,"more":false,"training":{"solved":["z"],"solvedFirstTry":[],"completedLessons":[],"level":2,"streak":0,"levelAt":9},
        "engagement":{"perfectDays":[],"tournaments":[],"unlocked":{},"otherAnalyses":3,"otherCounters":{}},"games":$games,"deleted":$deleted,"rejected":[]}""",
    )

    private fun sent() = Json.parseToJsonElement(api.bodies.getValue(route)).jsonObject

    private fun CoroutineScope.sync(token: String? = "jeton"): Pair<ProgressSync, AccountModel> {
        val account = AccountModel(server.client(), MemoryTokenStore(token))
        return ProgressSync(account, vault, folder.root, this, delayMillis = 20) to account
    }

    @Test
    fun `sans compte ou sur un ancien serveur rien ne part`() = runBlocking {
        val (alone, _) = sync(token = null)
        alone.synchronize()
        vault.onLocalChange()
        vault.onPlayerDelete(listOf(draw))
        assertTrue(api.calls.isEmpty())

        api.on("GET /health") { json(HealthResponse("ok")) }
        val (old, _) = sync()
        old.synchronize()
        assertEquals(0, api.count(route))
        assertFalse(old.isAvailable)
        assertFalse(old.isLinked)
    }

    @Test
    fun `la progression part une fois et celle du compte arrive`() = runBlocking {
        vault.games = listOf(draw, draw.copy(id = "sans-resultat", outcome = null))
        vault.training = TrainingProgress(solved = setOf("a"), level = 5, levelAt = 77)
        val received = Json.encodeToString(SyncGame.serializer(), draw.copy(id = "00000000-0000-4000-8000-000000000001").syncValue!!)
        api.on(route) { answer(games = "[$received]") }
        val (sync, _) = sync()
        sync.synchronize()

        assertEquals(ProgressSync.Status.done, sync.status)
        assertEquals(1, api.count(route))
        assertEquals("Bearer jeton", api.authorizations[route])
        assertEquals(1, sent().getValue("games").jsonArray.size)
        // Première liaison : le niveau local part sans date, celui du compte l'emporte.
        assertFalse("levelAt" in sent().getValue("training").jsonObject)
        assertEquals(2, vault.training.level)
        assertEquals(setOf("a", "z"), vault.training.solved)
        assertEquals(3, vault.games.size)

        // Relancée : le registre a été conservé.
        val (again, _) = sync()
        again.synchronize()
        assertEquals("4", sent().getValue("since").jsonPrimitive.content)
        assertTrue(sent().getValue("games").jsonArray.isEmpty())
        assertEquals(3, vault.games.size)
    }

    @Test
    fun `une partie fait l'aller et retour`() {
        assertEquals(draw, draw.syncValue!!.toSavedGame())
        val online = draw.copy(setup = draw.setup.copy(mode = GameMode.Online("g1")))
        assertEquals("online-g1", online.syncKey)
        assertEquals(online, online.syncValue!!.toSavedGame())
        assertNull(draw.syncValue!!.copy(opponent = 99).toSavedGame())
    }

    @Test
    fun `une suppression part apres un court delai, sans perdre celle faite hors connexion`() = runBlocking {
        vault.games = listOf(draw)
        val (sync, _) = sync()
        sync.synchronize()
        api.on(route) { apiError(503, "indisponible", "Plus tard.") }
        vault.games = emptyList()
        vault.onPlayerDelete(listOf(draw))
        until("échec") { sync.status == ProgressSync.Status.failed }

        api.on(route) { answer() }
        val (restarted, _) = sync()
        restarted.synchronize()
        assertEquals(draw.id, sent().getValue("deleted").jsonArray.single().jsonPrimitive.content)
        restarted.synchronize()
        assertTrue(sent().getValue("deleted").jsonArray.isEmpty())
    }

    @Test
    fun `un autre compte ne recoit rien sans l'accord du joueur`() = runBlocking {
        vault.games = listOf(draw)
        sync().first.synchronize()
        val device = sent().getValue("device")

        signedInAs("u2")
        val (sync, _) = sync()
        sync.synchronize()
        assertEquals(ProgressSync.Status.otherAccount, sync.status)
        assertEquals(1, api.count(route))

        sync.addToCurrentAccount()
        assertEquals(ProgressSync.Status.done, sync.status)
        assertEquals(1, sent().getValue("games").jsonArray.size)
        assertEquals("0", sent().getValue("since").jsonPrimitive.content)
        assertNotEquals(device, sent().getValue("device"))
        // Les analyses des autres appareils sont devenues les siennes.
        assertEquals("3", sent().getValue("engagement").jsonObject.getValue("analyses").jsonPrimitive.content)
    }

    @Test
    fun `remplacer par la progression du compte efface celle de l'appareil`() = runBlocking {
        vault.games = listOf(draw)
        vault.training = TrainingProgress(solved = setOf("a"))
        sync().first.synchronize()
        signedInAs("u2")
        val (sync, _) = sync()
        sync.synchronize()
        sync.replaceWithCurrentAccount()
        assertTrue(sent().getValue("games").jsonArray.isEmpty())
        assertTrue(sent().getValue("deleted").jsonArray.isEmpty())
        assertEquals(setOf("z"), vault.training.solved)
        assertTrue(vault.games.isEmpty())
    }

    @Test
    fun `une reponse arrivee apres la deconnexion est ignoree`() = runBlocking {
        val (sync, account) = sync()
        account.refreshCapabilities()
        account.refresh()
        api.on(route) {
            runBlocking { account.signOut() }
            answer()
        }
        sync.synchronize()
        assertTrue(vault.training.solved.isEmpty())
        assertEquals(ProgressSync.Status.waiting, sync.status)
    }

    @Test
    fun `compte supprime, la progression reste sans proprietaire`() = runBlocking {
        api.on("POST /me/delete") { json(OkResponse(true)) }
        vault.games = listOf(draw)
        val (sync, account) = sync()
        account.afterDeletion = { sync.detach() }
        sync.synchronize()
        account.deleteAccount("secret")
        assertFalse(sync.isLinked)
        assertEquals(listOf(draw), vault.games)
        assertEquals(3, vault.engagement.analyses)
    }
}
