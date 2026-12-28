package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.network.AuthResponse
import fr.matthieu_lebihan.echecs.network.MeResponse
import fr.matthieu_lebihan.echecs.network.UserEnvelope
import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GoogleSignInTest {
    private val clientId = "1234-abcd.apps.googleusercontent.com"
    private val redirect = "com.googleusercontent.apps.1234-abcd:/oauth2redirect"
    private val google = MockWebServer()

    @Before
    fun start() = google.start()

    @After
    fun stop() = google.shutdown()

    private fun query(address: String): Map<String, String> = URI(address).rawQuery.split('&').associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    @Test
    fun `l'identifiant client est valide ou ignore`() {
        assertEquals(clientId, GoogleSignInConfig.validClientId("  $clientId "))
        assertNull(GoogleSignInConfig.validClientId(""))
        assertNull(GoogleSignInConfig.validClientId("1234-abcd"))
        assertNull(GoogleSignInConfig.validClientId(".apps.googleusercontent.com"))
        assertNull(GoogleSignInConfig.validClientId("12 34.apps.googleusercontent.com"))
        assertEquals("com.googleusercontent.apps.1234-abcd", GoogleSignInConfig.redirectScheme(clientId))
    }

    @Test
    fun `le defi PKCE est le condensat SHA-256 du verifieur`() {
        // Vecteur de la RFC 7636, annexe B.
        val request = GoogleAuthorizationRequest(clientId, verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", request.challenge)
    }

    @Test
    fun `l'adresse d'autorisation demande un code avec PKCE et un nonce`() {
        val request = GoogleAuthorizationRequest(clientId)
        val address = request.authorizationUrl
        assertTrue(address.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"))
        val items = query(address)
        assertEquals(clientId, items["client_id"])
        assertEquals(redirect, items["redirect_uri"])
        assertEquals("code", items["response_type"])
        assertEquals("openid email profile", items["scope"])
        assertEquals(request.challenge, items["code_challenge"])
        assertEquals("S256", items["code_challenge_method"])
        assertEquals(request.state, items["state"])
        assertEquals(request.nonce, items["nonce"])
        assertFalse("Le vérifieur ne quitte pas l'appareil avant l'échange", address.contains(request.verifier))
        val other = GoogleAuthorizationRequest(clientId)
        assertNotEquals(request.verifier, other.verifier)
        assertNotEquals(request.state, other.state)
        assertNotEquals(request.nonce, other.nonce)
        assertTrue(request.verifier.length >= 43)
    }

    @Test
    fun `le retour n'est accepte qu'avec le bon etat`() {
        val request = GoogleAuthorizationRequest(clientId, state = "etat-1")
        assertEquals("abc", request.code("$redirect?state=etat-1&code=abc"))
        assertNull(request.code("$redirect?state=autre&code=abc"))
        assertNull(request.code("$redirect?state=etat-1"))
        assertTrue(request.isDenied("$redirect?error=access_denied&state=etat-1"))
        assertFalse(request.isDenied("$redirect?state=etat-1&code=abc"))
    }

    @Test
    fun `le code est echange contre le jeton d'identite sans secret`() = runBlocking {
        google.enqueue(MockResponse().setBody("""{"access_token":"a","id_token":"jeton.identite","token_type":"Bearer"}"""))
        val signIn = GoogleSignIn(tokenEndpoint = google.url("/token").toString())
        var opened: String? = null
        val pending = async(start = CoroutineStart.UNDISPATCHED) { signIn.signIn(clientId) { opened = it } }
        assertTrue(signIn.isWaitingForRedirect)
        val sent = query(opened!!)

        assertTrue(signIn.complete("$redirect?state=${sent["state"]}&code=4%2Fcode"))
        val identity = pending.await()

        assertEquals("jeton.identite", identity.idToken)
        assertEquals(sent["nonce"], identity.nonce)
        assertFalse(signIn.isWaitingForRedirect)
        val exchange = google.takeRequest()
        assertEquals("POST", exchange.method)
        assertEquals("application/x-www-form-urlencoded", exchange.getHeader("Content-Type"))
        val body = exchange.body.readUtf8().split('&').associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        assertEquals("authorization_code", body["grant_type"])
        assertEquals("4/code", body["code"])
        assertEquals(clientId, body["client_id"])
        assertEquals(redirect, body["redirect_uri"])
        assertFalse(body.containsKey("client_secret"))
        // Le vérifieur envoyé correspond au défi annoncé à l'ouverture.
        assertEquals(sent["code_challenge"], GoogleAuthorizationRequest(clientId, verifier = body["code_verifier"]!!).challenge)
    }

    @Test
    fun `fermer la page annule sans erreur a afficher`() = runBlocking {
        val signIn = GoogleSignIn(tokenEndpoint = google.url("/token").toString())
        val pending = async(start = CoroutineStart.UNDISPATCHED) { runCatching { signIn.signIn(clientId) { } } }
        signIn.cancel()
        val error = pending.await().exceptionOrNull()
        assertTrue(error is GoogleSignInError && error.cancelled)
        assertFalse(signIn.isWaitingForRedirect)
        assertFalse("Un retour tardif n'est attendu par personne", signIn.complete("$redirect?state=x&code=y"))
        assertEquals(0, google.requestCount)
    }

    @Test
    fun `un refus ou un echange rate sont des echecs distincts`() = runBlocking {
        val signIn = GoogleSignIn(tokenEndpoint = google.url("/token").toString())
        val denied = async(start = CoroutineStart.UNDISPATCHED) { runCatching { signIn.signIn(clientId) { } } }
        signIn.complete("$redirect?error=access_denied")
        assertTrue((denied.await().exceptionOrNull() as GoogleSignInError).cancelled)

        google.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""))
        var opened = ""
        val failed = async(start = CoroutineStart.UNDISPATCHED) { runCatching { signIn.signIn(clientId) { opened = it } } }
        signIn.complete("$redirect?state=${query(opened)["state"]}&code=abc")
        assertFalse((failed.await().exceptionOrNull() as GoogleSignInError).cancelled)

        val wrongState = async(start = CoroutineStart.UNDISPATCHED) { runCatching { signIn.signIn(clientId) { } } }
        signIn.complete("$redirect?state=faux&code=abc")
        assertFalse((wrongState.await().exceptionOrNull() as GoogleSignInError).cancelled)
        assertEquals("Aucun échange pour un retour qui ne répond pas à la demande", 1, google.requestCount)
    }

    @Test
    fun `le compte envoie le jeton d'identite et le nonce au serveur de jeu`() = runBlocking {
        val server = MockWebServer()
        val api = FakeApi()
        server.dispatcher = api
        server.start()
        try {
            api.on("POST /auth/google") { json(AuthResponse("jeton-g", user().copy(hasPassword = false), created = true)) }
            api.on("PATCH /me") { json(UserEnvelope(user())) }
            api.on("GET /me") { json(MeResponse(user())) }
            google.enqueue(MockResponse().setBody("""{"id_token":"jeton.identite"}"""))
            val tokens = MemoryTokenStore()
            val account = AccountModel(
                server.client(), tokens, googleClientId = clientId,
                google = GoogleSignIn(tokenEndpoint = google.url("/token").toString()),
            )
            var opened = ""
            val pending = async(start = CoroutineStart.UNDISPATCHED) { account.signInWithGoogle("bolt.fill") { opened = it } }
            assertTrue(account.isWaitingForGoogle)
            val sent = query(opened)
            assertTrue(account.completeGoogleSignIn("$redirect?state=${sent["state"]}&code=abc"))
            pending.await()

            assertTrue(account.isSignedIn)
            assertEquals("jeton-g", tokens.load())
            assertEquals("""{"idToken":"jeton.identite","nonce":"${sent["nonce"]}"}""", api.bodies["POST /auth/google"])
            assertEquals("Compte tout juste créé : l'avatar local est envoyé", 1, api.count("PATCH /me"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `sans identifiant client la connexion Google est impossible`() = runBlocking {
        val account = AccountModel(fr.matthieu_lebihan.echecs.network.ApiClient("", "test"), MemoryTokenStore())
        try {
            account.signInWithGoogle("bolt.fill") { fail("Aucune page ne doit s'ouvrir") }
            fail("La connexion aurait dû échouer")
        } catch (e: GoogleSignInError) {
            assertFalse(e.cancelled)
        }
    }
}
