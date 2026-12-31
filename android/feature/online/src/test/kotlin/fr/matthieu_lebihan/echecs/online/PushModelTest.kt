package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.common.data.MemoryKeyValueStore
import fr.matthieu_lebihan.echecs.network.HealthResponse
import fr.matthieu_lebihan.echecs.network.OkResponse
import fr.matthieu_lebihan.echecs.network.PushSupport
import fr.matthieu_lebihan.echecs.online.push.PushFamily
import fr.matthieu_lebihan.echecs.online.push.PushKind
import fr.matthieu_lebihan.echecs.online.push.PushMessage
import fr.matthieu_lebihan.echecs.online.push.PushModel
import fr.matthieu_lebihan.echecs.online.push.PushPlatform
import fr.matthieu_lebihan.echecs.online.push.PushSubscription
import fr.matthieu_lebihan.echecs.online.push.VisibleScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun subscription(name: String) = PushSubscription("https://push.test/$name", "cle-$name", "secret-$name")

/** Faux système : autorisation et abonnement réglables. */
private class FakePushPlatform(var allowed: Boolean = true, var subscription: PushSubscription? = subscription("un")) : PushPlatform {
    val serverKeys = mutableListOf<String>()
    var isSubscribed: Boolean? = null

    override fun notificationsAllowed(): Boolean = allowed
    override suspend fun subscribe(serverKey: String): PushSubscription? {
        serverKeys += serverKey
        isSubscribed = subscription != null
        return subscription
    }

    override fun unsubscribe() {
        isSubscribed = false
    }
}

class PushModelTest {
    private val server = MockWebServer()
    private val api = FakeApi()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val put = "PUT /me/devices"
    private val delete = "DELETE /me/devices"

    @Before
    fun start() {
        server.dispatcher = api
        server.start()
        api.on("GET /health") { json(HealthResponse("ok", push = PushSupport(ios = false, android = true, webPushKey = "cle-serveur"))) }
        api.on(put) { json(OkResponse(true)) }
        api.on(delete) { json(OkResponse(true)) }
        api.on("POST /auth/logout") { json(OkResponse(true)) }
    }

    @After
    fun stop() {
        scope.cancel()
        server.shutdown()
    }

    /** Compte connecté, serveur interrogé sur ce qu'il sait faire. */
    private suspend fun account(signedIn: Boolean = true): AccountModel =
        AccountModel(server.client(), MemoryTokenStore(if (signedIn) "jeton-session" else null)).also { it.refreshCapabilities() }

    private fun model(account: AccountModel, platform: PushPlatform?, store: MemoryKeyValueStore = MemoryKeyValueStore()) =
        PushModel(account, store, platform, scope)

    @Test
    fun `sans services Google Play rien n'est propose ni envoye`() = runBlocking {
        val account = account()
        val push = model(account, platform = null)
        assertFalse(push.isConfigured)
        assertFalse(push.isOffered)

        push.changeEnabled(true)
        push.sync()
        push.unregisterBeforeSignOut()

        assertFalse(push.isEnabled)
        assertFalse(push.isDenied)
        assertEquals(0, api.count(put))
        assertEquals(0, api.count(delete))
        assertFalse(push.accepts(PushMessage(PushKind.challenge, userId = "u2"), VisibleScreen()))
    }

    @Test
    fun `le reglage n'est propose qu'a un joueur connecte dont le serveur sait envoyer`() = runBlocking {
        assertTrue(model(account(), FakePushPlatform()).isOffered)
        assertFalse(model(account(signedIn = false), FakePushPlatform()).isOffered)

        api.on("GET /health") { json(HealthResponse("ok", push = PushSupport(ios = true, android = false))) }
        assertFalse(model(account(), FakePushPlatform()).isOffered)
        // Sans clé publique, l'abonnement est impossible.
        api.on("GET /health") { json(HealthResponse("ok", push = PushSupport(android = true))) }
        assertFalse(model(account(), FakePushPlatform()).isOffered)
        // Serveur plus ancien : le champ n'existe pas.
        api.on("GET /health") { json(HealthResponse("ok")) }
        assertFalse(model(account(), FakePushPlatform()).isOffered)
    }

    @Test
    fun `rien n'est demande tant que le joueur n'a pas active les notifications`() = runBlocking {
        val platform = FakePushPlatform()
        val push = model(account(), platform)

        push.sync()

        assertFalse(push.isEnabled)
        assertEquals(0, platform.serverKeys.size)
        assertEquals(0, api.count(put))
        assertEquals(0, api.count(delete))
        assertEquals(false, platform.isSubscribed)
    }

    @Test
    fun `l'activation enregistre l'appareil avec les quatre familles`() = runBlocking {
        val platform = FakePushPlatform()
        val push = model(account(), platform)

        push.changeEnabled(true)

        assertTrue(push.isEnabled)
        assertEquals(
            """{"token":"https://push.test/un","keys":{"p256dh":"cle-un","auth":"secret-un"},"families":["message","friend","challenge","your_turn"],"platform":"android","environment":"production"}""",
            api.bodies[put],
        )
        assertEquals("Bearer jeton-session", api.authorizations[put])
        assertEquals(listOf("cle-serveur"), platform.serverKeys)
        assertEquals(true, platform.isSubscribed)
    }

    @Test
    fun `un changement de famille renvoie la liste des familles activees`() = runBlocking {
        val push = model(account(), FakePushPlatform())
        push.changeEnabled(true)

        push.changeFamily(PushFamily.friend, false)
        push.changeFamily(PushFamily.yourTurn, false)

        assertEquals(3, api.count(put))
        assertEquals(
            """{"token":"https://push.test/un","keys":{"p256dh":"cle-un","auth":"secret-un"},"families":["message","challenge"],"platform":"android","environment":"production"}""",
            api.bodies[put],
        )
        push.changeFamily(PushFamily.friend, true)
        assertEquals(setOf(PushFamily.message, PushFamily.friend, PushFamily.challenge), push.families)
    }

    @Test
    fun `les reglages sont gardes d'un lancement a l'autre et renvoyes au lancement`() = runBlocking {
        val store = MemoryKeyValueStore()
        val first = model(account(), FakePushPlatform(), store)
        first.changeEnabled(true)
        first.changeFamily(PushFamily.message, false)

        val second = model(account(), FakePushPlatform(), store)
        assertTrue(second.isEnabled)
        assertEquals(setOf(PushFamily.friend, PushFamily.challenge, PushFamily.yourTurn), second.families)
        second.sync()
        assertEquals(3, api.count(put))
        assertTrue(api.bodies[put]!!.contains(""""families":["friend","challenge","your_turn"]"""))
    }

    @Test
    fun `un nouvel abonnement est envoye au serveur`() = runBlocking {
        val platform = FakePushPlatform()
        val push = model(account(), platform)
        push.changeEnabled(true)

        push.onNewSubscription(subscription("deux"))

        until("nouvel abonnement envoyé") { api.count(put) == 2 }
        assertTrue(api.bodies[put]!!.startsWith("""{"token":"https://push.test/deux","""))
        assertEquals(1, platform.serverKeys.size)
    }

    @Test
    fun `tout couper retire l'appareil du serveur`() = runBlocking {
        val platform = FakePushPlatform()
        val push = model(account(), platform)
        push.changeEnabled(true)

        push.changeEnabled(false)

        assertEquals(1, api.count(delete))
        assertEquals("""{"token":"https://push.test/un"}""", api.bodies[delete])
        assertEquals(false, platform.isSubscribed)
        // Déjà retiré : pas de seconde requête.
        push.sync()
        assertEquals(1, api.count(delete))
    }

    @Test
    fun `couper les quatre familles retire aussi l'appareil`() = runBlocking {
        val push = model(account(), FakePushPlatform())
        push.changeEnabled(true)
        for (family in PushFamily.entries) push.changeFamily(family, false)

        assertEquals(1, api.count(delete))
        // Trois listes non vides après l'activation, jamais de liste vide.
        assertEquals(4, api.count(put))
        push.changeFamily(PushFamily.challenge, true)
        assertTrue(api.bodies[put]!!.contains(""""families":["challenge"]"""))
    }

    @Test
    fun `une autorisation refusee laisse l'interrupteur coupe et le signale`() = runBlocking {
        val platform = FakePushPlatform(allowed = false)
        val push = model(account(), platform)

        push.changeEnabled(true)

        assertFalse(push.isEnabled)
        assertTrue(push.isDenied)
        assertEquals(0, api.count(put))
        assertEquals(0, platform.serverKeys.size)

        platform.allowed = true
        push.changeEnabled(true)
        assertTrue(push.isEnabled)
        assertFalse(push.isDenied)
        assertEquals(1, api.count(put))
    }

    @Test
    fun `une autorisation retiree dans les reglages du systeme retire l'appareil`() = runBlocking {
        val platform = FakePushPlatform()
        val push = model(account(), platform)
        push.changeEnabled(true)

        platform.allowed = false
        push.sync()

        assertTrue(push.isDenied)
        assertEquals(1, api.count(delete))
        // Autorisation rendue : l'appareil est enregistré de nouveau.
        platform.allowed = true
        push.sync()
        assertFalse(push.isDenied)
        assertEquals(2, api.count(put))
    }

    @Test
    fun `la deconnexion retire l'appareil avant de fermer la session`() = runBlocking {
        val account = account()
        val push = model(account, FakePushPlatform())
        account.beforeSignOut = { push.unregisterBeforeSignOut() }
        push.changeEnabled(true)

        account.signOut()

        assertFalse(account.isSignedIn)
        val order = api.calls.filter { it == delete || it == "POST /auth/logout" }
        assertEquals(listOf(delete, "POST /auth/logout"), order)
        assertEquals("Bearer jeton-session", api.authorizations[delete])
        // Session fermée : plus aucune requête, et rien n'est affiché si un message arrive encore.
        push.sync()
        assertEquals(1, api.count(delete))
        assertEquals(1, api.count(put))
        assertFalse(push.accepts(PushMessage(PushKind.challenge, userId = "u2"), VisibleScreen()))
    }

    @Test
    fun `sans abonnement ou sans serveur capable rien n'est enregistre`() = runBlocking {
        val push = model(account(), FakePushPlatform(subscription = null))
        push.changeEnabled(true)
        assertTrue(push.isEnabled)
        assertEquals(0, api.count(put))

        api.on("GET /health") { json(HealthResponse("ok", push = PushSupport())) }
        val other = model(account(), FakePushPlatform())
        other.changeEnabled(true)
        assertEquals(0, api.count(put))
        assertEquals(0, api.count(delete))
    }

    @Test
    fun `un enregistrement echoue est retente au lancement suivant`() = runBlocking {
        api.on(put) { apiError(503, "unavailable", "Service indisponible.") }
        val store = MemoryKeyValueStore()
        val push = model(account(), FakePushPlatform(), store)
        push.changeEnabled(true)
        assertNull(store.read("online.push.registeredEndpoint"))

        api.on(put) { json(OkResponse(true)) }
        model(account(), FakePushPlatform(), store).sync()
        assertEquals("https://push.test/un", store.read("online.push.registeredEndpoint"))
    }

    @Test
    fun `un message n'est affiche que si sa famille est activee et que l'application ne le signale pas deja`() = runBlocking {
        val push = model(account(), FakePushPlatform())
        val message = PushMessage(PushKind.message, userId = "u2", title = "bruno", body = "Salut")
        val turn = PushMessage(PushKind.yourTurn, userId = "u2", gameId = "g1")
        val accepted = PushMessage(PushKind.friendAccept, userId = "u2")
        // Interrupteur général coupé.
        assertFalse(push.accepts(message, VisibleScreen()))

        push.changeEnabled(true)
        assertTrue(push.accepts(message, VisibleScreen()))
        assertFalse(push.accepts(message, VisibleScreen(isForeground = true)))
        assertTrue(push.accepts(turn, VisibleScreen(isForeground = true, gameId = "g2", onlineGameOpen = true)))
        assertFalse(push.accepts(turn, VisibleScreen(isForeground = true, gameId = "g1", onlineGameOpen = true)))
        assertTrue(push.accepts(accepted, VisibleScreen(isForeground = true)))

        push.changeFamily(PushFamily.yourTurn, false)
        assertFalse(push.accepts(turn, VisibleScreen()))
        assertTrue(push.accepts(message, VisibleScreen()))
        push.changeFamily(PushFamily.friend, false)
        assertFalse(push.accepts(accepted, VisibleScreen()))
    }
}
