package fr.matthieu_lebihan.echecs.network

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private lateinit var server: MockWebServer
    private var token: String? = "jeton-de-test"
    private var refused = 0
    private lateinit var api: OnlineApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = OnlineApi(ApiClient(server.url("/").toString(), "CavalierEmeraude-Test/1.0"), { token }, { refused++ })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(body: String, status: Int = 200) =
        MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(body)

    private val userJson = """{"id":"abc123","username":"Mat","avatar":"knight","ratings":{"blitz":{"rating":1500,"deviation":350,"provisional":true,"games":0,"wins":0,"draws":0,"losses":0}},"email":"a@example.org","emailVerified":false,"hasPassword":true}"""

    @Test
    fun sendsUserAgentAcceptAndBearerToken() = runBlocking {
        server.enqueue(json("""{"user":$userJson,"activeGameId":null}"""))
        val me = api.me()
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/me", request.path)
        assertEquals("CavalierEmeraude-Test/1.0", request.getHeader("User-Agent"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals("Bearer jeton-de-test", request.getHeader("Authorization"))
        assertEquals("Mat", me.user.username)
        assertEquals("1500?", me.user.ratings.getValue("blitz").label)
        assertNull(me.activeGameId)
    }

    @Test
    fun publicCallsCarryNoToken() = runBlocking {
        server.enqueue(json("""{"status":"ok","apiVersion":1,"longPollSeconds":20,"email":false,"google":true,"apple":true}"""))
        val health = api.health()
        val request = server.takeRequest()
        assertNull(request.getHeader("Authorization"))
        assertEquals("CavalierEmeraude-Test/1.0", request.getHeader("User-Agent"))
        assertEquals(true, health.google)
        assertEquals(false, health.email)
    }

    @Test
    fun loginPostsJsonBody() = runBlocking {
        server.enqueue(json("""{"token":"t","user":$userJson}"""))
        val response = api.login("a@example.org", "secret-de-test")
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/auth/login", request.path)
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertEquals("""{"email":"a@example.org","password":"secret-de-test"}""", request.body.readUtf8())
        assertEquals("t", response.token)
        assertNull(response.created)
    }

    @Test
    fun patchOmitsNullFields() = runBlocking {
        server.enqueue(json("""{"user":$userJson}"""))
        api.updateProfile(avatar = "rook")
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("""{"avatar":"rook"}""", request.body.readUtf8())
    }

    @Test
    fun longPollAddsSinceAndWait() = runBlocking {
        server.enqueue(json("""{"game":${gameJson(version = 7)}}"""))
        val envelope = api.game("g1abcdef", since = 6)
        assertEquals("/api/v1/games/g1abcdef?since=6&wait=20", server.takeRequest().path)
        assertEquals(7, envelope.game.version)
        assertTrue(envelope.game.isActive)
        assertEquals(listOf("e2e4", "e7e5"), envelope.game.moves)
    }

    @Test
    fun serverErrorEnvelopeBecomesApiError() = runBlocking {
        server.enqueue(json("""{"error":{"code":"already_playing","message":"Tu as déjà une partie en cours.","gameId":"g42abcde"}}""", 409))
        try {
            api.seek(300_000, 0)
            fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertEquals(409, e.status)
            assertEquals("already_playing", e.code)
            assertEquals("Tu as déjà une partie en cours.", e.serverMessage)
            assertEquals("g42abcde", e.gameId)
            assertFalse(e.isNetworkFailure)
        }
        assertEquals(0, refused)
    }

    @Test
    fun unauthorizedClearsTheSession() = runBlocking {
        server.enqueue(json("""{"error":{"code":"unauthenticated","message":"Session expirée."}}""", 401))
        try {
            api.friends()
            fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertEquals(401, e.status)
        }
        assertEquals(1, refused)
    }

    @Test
    fun missingTokenFailsWithoutCallingTheServer() = runBlocking {
        token = null
        try {
            api.inbox()
            fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertEquals("unauthenticated", e.code)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun nonJsonErrorAndUnreadableBody() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setBody("Too Many Requests"))
        try {
            api.health(); fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertEquals("http_429", e.code)
            assertNull(e.serverMessage)
        }
        server.enqueue(json("<html>"))
        try {
            api.health(); fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertEquals("decoding", e.code)
        }
    }

    @Test
    fun unreachableServerIsANetworkFailure() = runBlocking {
        val port = server.port
        server.shutdown()
        val offline = OnlineApi(ApiClient("http://127.0.0.1:$port/", "x"), { "t" }, {})
        try {
            offline.me(); fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertTrue(e.isNetworkFailure)
            assertEquals("network", e.code)
        }
    }

    @Test
    fun notConfiguredWithoutBaseUrl() = runBlocking {
        val client = ApiClient("", "x")
        assertFalse(client.isConfigured)
        try {
            OnlineApi(client, { "t" }, {}).me(); fail("une erreur était attendue")
        } catch (e: ApiError) {
            assertEquals("not_configured", e.code)
        }
    }

    @Test
    fun cancellingALongPollClosesTheConnection() = runBlocking {
        // Le serveur garde la connexion ouverte sans répondre, comme une interrogation longue en attente.
        server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE))
        val begin = System.nanoTime()
        val job = async { api.game("g1abcdef", since = 1) }
        delay(300)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue((System.nanoTime() - begin) / 1_000_000 < 5_000)
    }

    @Test
    fun reportOmitsBlankDetailsAndMissingGame() = runBlocking {
        server.enqueue(json("""{"ok":true}"""))
        api.report("u1abcdef", "cheating", "  ", null)
        assertEquals("""{"userId":"u1abcdef","reason":"cheating"}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun decodesTournamentWithOptionalParts() = runBlocking {
        server.enqueue(json("""{"tournament":{"id":"t1abcdef","name":"Soir","organizer":{"id":"u1","username":"A"},"initialMs":180000,"incrementMs":0,"maxPlayers":4,"playerCount":3,"status":"running","round":1,"rounds":3,"joined":true,"isOrganizer":false,
            "standings":[{"user":{"id":"u1","username":"A","avatar":"king"},"points":1.5,"played":2,"tieBreak":0.75,"rank":1}],
            "schedule":[{"round":1,"pairings":[{"board":1,"white":{"id":"u1","username":"A"},"black":null,"result":"bye","gameId":null}]}],"myGameId":null}}"""))
        val t = api.tournament("t1abcdef").tournament
        assertEquals(1.5, t.standings!!.first().points, 0.0)
        assertNull(t.schedule!!.first().pairings.first().black)
        assertEquals("bye", t.schedule!!.first().pairings.first().result)
    }

    private fun gameJson(version: Int) =
        """{"id":"g1abcdef","white":{"id":"u1","username":"A","avatar":"king","rating":1500},"black":{"id":"u2","username":"B","avatar":"rook","rating":1480,"ratingAfter":null},"you":"w","initialMs":300000,"incrementMs":0,"category":"blitz","rated":true,"status":"active","result":null,"reason":null,"moves":["e2e4","e7e5"],"whiteMs":298000,"blackMs":299500,"running":"w","startDeadlineMs":null,"drawOfferBy":null,"rematchOfferBy":null,"nextGameId":null,"opponentOnline":true,"version":$version,"createdAt":1798400000000}"""
}
