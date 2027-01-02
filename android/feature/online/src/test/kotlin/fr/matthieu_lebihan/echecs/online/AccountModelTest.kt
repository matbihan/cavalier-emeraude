package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.network.ApiClient
import fr.matthieu_lebihan.echecs.network.ApiError
import fr.matthieu_lebihan.echecs.network.AuthResponse
import fr.matthieu_lebihan.echecs.network.HealthResponse
import fr.matthieu_lebihan.echecs.network.MeResponse
import fr.matthieu_lebihan.echecs.network.OkResponse
import fr.matthieu_lebihan.echecs.network.UserEnvelope
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class AccountModelTest {
    private val server = MockWebServer()
    private val api = FakeApi()
    private val texts = frenchTexts()

    @Before
    fun start() {
        server.dispatcher = api
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    @Test
    fun `la connexion range le jeton et l'envoie aux appels suivants`() = runBlocking {
        api.on("POST /auth/login") { json(AuthResponse("jeton-1", user())) }
        api.on("GET /me") { json(MeResponse(user(), activeGameId = "g7")) }
        val tokens = MemoryTokenStore()
        val account = AccountModel(server.client(), tokens)
        assertFalse(account.isSignedIn)

        account.signIn("alice@example.test", "motdepasse")

        assertTrue(account.isSignedIn)
        assertEquals("jeton-1", tokens.load())
        assertEquals("alice", account.user?.username)
        assertEquals("g7", account.activeGameId)
        assertEquals("""{"email":"alice@example.test","password":"motdepasse"}""", api.bodies["POST /auth/login"])
        assertEquals("Bearer jeton-1", api.authorizations["GET /me"])
        assertNull(api.authorizations["POST /auth/login"])
    }

    @Test
    fun `le jeton range rouvre la session au lancement suivant`() = runBlocking {
        api.on("GET /me") { json(MeResponse(user())) }
        val account = AccountModel(server.client(), MemoryTokenStore("jeton-garde"))
        assertTrue(account.isSignedIn)
        account.refresh()
        assertEquals("alice", account.user?.username)
        assertEquals("Bearer jeton-garde", api.authorizations["GET /me"])
    }

    @Test
    fun `un mot de passe refuse laisse deconnecte et donne le message du serveur`() = runBlocking {
        api.on("POST /auth/login") { apiError(401, "invalid_credentials", "Adresse e-mail ou mot de passe incorrect.") }
        val tokens = MemoryTokenStore()
        val account = AccountModel(server.client(), tokens)
        try {
            account.signIn("alice@example.test", "mauvais")
            fail("La connexion aurait dû échouer")
        } catch (e: ApiError) {
            assertEquals("Adresse e-mail ou mot de passe incorrect.", texts.describe(e))
        }
        assertFalse(account.isSignedIn)
        assertNull(tokens.load())
    }

    @Test
    fun `fermer les autres sessions garde celle de cet appareil`() = runBlocking {
        api.on("GET /health") { json(HealthResponse("ok", sessions = true)) }
        api.on("POST /auth/logout-others") { json(OkResponse(true)) }
        val tokens = MemoryTokenStore("jeton")
        val account = AccountModel(server.client(), tokens)
        assertFalse("Masqué tant que le serveur ne l'annonce pas", account.sessionsAvailable)
        account.refreshCapabilities()
        assertTrue(account.sessionsAvailable)

        account.signOutOtherDevices()

        assertEquals("Bearer jeton", api.authorizations["POST /auth/logout-others"])
        assertTrue(account.isSignedIn)
        assertEquals("jeton", tokens.load())
    }

    @Test
    fun `une session refusee par le serveur deconnecte et efface le jeton`() = runBlocking {
        api.on("GET /me") { apiError(401, "unauthenticated", "Session expirée.") }
        val tokens = MemoryTokenStore("jeton-perime")
        val account = AccountModel(server.client(), tokens)
        assertTrue(account.isSignedIn)

        account.refresh()

        assertFalse(account.isSignedIn)
        assertNull(tokens.load())
        assertNull(account.user)
        assertNull(account.activeGameId)
    }

    @Test
    fun `sans session aucun appel authentifie ne part`() = runBlocking {
        val account = AccountModel(server.client(), MemoryTokenStore())
        try {
            account.api.friends()
            fail("L'appel aurait dû être refusé")
        } catch (e: ApiError) {
            assertEquals("Connexion requise.", texts.describe(e))
        }
        assertTrue(api.calls.isEmpty())
    }

    @Test
    fun `l'inscription ouvre la session puis envoie l'avatar`() = runBlocking {
        api.on("POST /auth/register") { json(AuthResponse("jeton-2", user()), status = 201) }
        api.on("PATCH /me") { json(UserEnvelope(user().copy(avatar = "bolt.fill"))) }
        val account = AccountModel(server.client(), MemoryTokenStore())

        account.signUp("alice@example.test", "alice", "motdepasse", "bolt.fill")

        assertTrue(account.isSignedIn)
        assertEquals("bolt.fill", account.user?.avatar)
        assertEquals("""{"email":"alice@example.test","username":"alice","password":"motdepasse"}""", api.bodies["POST /auth/register"])
        assertTrue(api.bodies["PATCH /me"]!!.contains(""""avatar":"bolt.fill""""))
    }

    @Test
    fun `la deconnexion efface la session meme si le serveur ne repond pas`() = runBlocking {
        val tokens = MemoryTokenStore("jeton")
        val account = AccountModel(server.client(), tokens)
        server.shutdown()
        account.signOut()
        assertFalse(account.isSignedIn)
        assertNull(tokens.load())
    }

    @Test
    fun `la suppression du compte envoie le mot de passe et ferme la session`() = runBlocking {
        api.on("POST /me/delete") { json(OkResponse(true)) }
        val tokens = MemoryTokenStore("jeton")
        val account = AccountModel(server.client(), tokens)
        account.deleteAccount("motdepasse")
        assertEquals("""{"password":"motdepasse"}""", api.bodies["POST /me/delete"])
        assertFalse(account.isSignedIn)
        assertNull(tokens.load())
    }

    @Test
    fun `un mauvais mot de passe ne supprime rien et garde la session`() = runBlocking {
        api.on("POST /me/delete") { apiError(403, "invalid_credentials", "Mot de passe incorrect.") }
        val tokens = MemoryTokenStore("jeton")
        val account = AccountModel(server.client(), tokens)
        try {
            account.deleteAccount("mauvais")
            fail("La suppression aurait dû échouer")
        } catch (e: ApiError) {
            assertEquals("Mot de passe incorrect.", texts.describe(e))
        }
        assertTrue(account.isSignedIn)
        assertEquals("jeton", tokens.load())
    }

    @Test
    fun `sans adresse de serveur tout s'annonce non configure sans planter`() = runBlocking {
        val account = AccountModel(ApiClient("", "test"), MemoryTokenStore())
        assertFalse(account.isConfigured)
        account.refreshCapabilities()
        account.refresh()
        try {
            account.signIn("alice@example.test", "motdepasse")
            fail("La connexion aurait dû échouer")
        } catch (e: ApiError) {
            assertEquals("Le serveur multijoueur n'est pas configuré dans cette version.", texts.describe(e))
        }
        assertFalse(account.isSignedIn)
    }

    @Test
    fun `serveur injoignable - l'erreur est dite en francais`() = runBlocking {
        val account = AccountModel(server.client(), MemoryTokenStore())
        server.shutdown()
        try {
            account.signIn("alice@example.test", "motdepasse")
            fail("La connexion aurait dû échouer")
        } catch (e: ApiError) {
            assertEquals("Connexion au serveur impossible. Vérifie ta connexion.", texts.describe(e))
        }
    }

    @Test
    fun `le bouton Google demande l'identifiant client et l'accord du serveur`() = runBlocking {
        val clientId = "1234-abcd.apps.googleusercontent.com"
        api.on("GET /health") { json(HealthResponse("ok", 20, email = true, google = true, apple = false)) }
        val withId = AccountModel(server.client(), MemoryTokenStore(), googleClientId = clientId)
        val withoutId = AccountModel(server.client(), MemoryTokenStore())
        assertFalse(withId.googleAvailable)
        assertFalse(withId.emailAvailable)

        withId.refreshCapabilities()
        withoutId.refreshCapabilities()

        assertTrue(withId.googleAvailable)
        assertTrue(withId.emailAvailable)
        assertEquals("com.googleusercontent.apps.1234-abcd", withId.googleRedirectScheme)
        assertFalse(withoutId.googleAvailable)
        assertNull(withoutId.googleRedirectScheme)

        api.on("GET /health") { json(HealthResponse("ok", 20, email = false, google = false, apple = false)) }
        withId.refreshCapabilities()
        assertFalse(withId.googleAvailable)
    }

    @Test
    fun `la verification d'adresse met le profil a jour`() = runBlocking {
        api.on("POST /me/email/verify") { json(UserEnvelope(user().copy(emailVerified = true))) }
        val account = AccountModel(server.client(), MemoryTokenStore("jeton"))
        account.verifyEmail("123456")
        assertEquals("""{"code":"123456"}""", api.bodies["POST /me/email/verify"])
        assertEquals(true, account.user?.emailVerified)
    }

    @Test
    fun `le nouveau mot de passe ouvre la session`() = runBlocking {
        api.on("POST /auth/password/forgot") { json(OkResponse(true)) }
        api.on("POST /auth/password/reset") { json(AuthResponse("jeton-3", user())) }
        api.on("GET /me") { json(MeResponse(user())) }
        val tokens = MemoryTokenStore()
        val account = AccountModel(server.client(), tokens)
        account.requestPasswordReset("alice@example.test")
        assertFalse(account.isSignedIn)
        account.resetPassword("alice@example.test", "654321", "nouveaumotdepasse")
        assertEquals("""{"email":"alice@example.test","code":"654321","password":"nouveaumotdepasse"}""", api.bodies["POST /auth/password/reset"])
        assertEquals("jeton-3", tokens.load())
    }

    @Test
    fun `la requete Apple ajoutee par le module a la forme attendue par le serveur`() = runBlocking {
        api.on("POST /auth/apple") { json(AuthResponse("jeton-4", user(), created = false)) }
        api.on("GET /me") { json(MeResponse(user())) }
        val account = AccountModel(server.client(), MemoryTokenStore())
        account.signInWithApple(AppleIdentity("jwt", "nonce-1", "Alice", null), "crown.fill")
        assertTrue(account.isSignedIn)
        val body = api.bodies["POST /auth/apple"]!!
        assertTrue(body, body.contains(""""idToken":"jwt"""") && body.contains(""""nonce":"nonce-1"""") && body.contains(""""name":"Alice""""))
    }
}
