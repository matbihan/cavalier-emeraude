package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.common.data.SoundEffect
import fr.matthieu_lebihan.echecs.network.ApiClient
import fr.matthieu_lebihan.echecs.network.RatingInfo
import fr.matthieu_lebihan.echecs.network.RemoteGame
import fr.matthieu_lebihan.echecs.network.RemotePlayer
import fr.matthieu_lebihan.echecs.network.RemoteUser
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.fail

/**
 * Textes français réels du module, lus dans `strings.xml` : les tests vérifient les phrases affichées,
 * sans Android. La correspondance identifiant → nom vient de la classe `R` générée.
 */
fun frenchTexts(): Texts {
    val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml"))
    val nodes = document.getElementsByTagName("string")
    val values = (0 until nodes.length).associate { index ->
        val node = nodes.item(index)
        node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\'", "'")
    }
    return Texts { id, args ->
        val text = values[names[id]] ?: error("Texte absent de strings.xml : ${names[id]}")
        if (args.isEmpty()) text else String.format(Locale.FRANCE, text, *args)
    }
}

val testJson = Json { encodeDefaults = true }

inline fun <reified T> json(value: T, status: Int = 200): MockResponse =
    MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(testJson.encodeToString(value))

/** Erreur au format du serveur : `{"error":{"code":…,"message":…}}`. */
fun apiError(status: Int, code: String, message: String): MockResponse =
    MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
        .setBody("""{"error":{"code":"$code","message":"$message"}}""")

/** Faux serveur : une réponse par « MÉTHODE /chemin » (sans le préfixe `/api/v1`), et le journal des appels. */
class FakeApi : Dispatcher() {
    val routes = ConcurrentHashMap<String, (RecordedRequest) -> MockResponse>()
    val calls = CopyOnWriteArrayList<String>()
    val bodies = ConcurrentHashMap<String, String>()
    val authorizations = ConcurrentHashMap<String, String>()

    fun on(route: String, handler: (RecordedRequest) -> MockResponse) {
        routes[route] = handler
    }

    fun count(route: String): Int = calls.count { it == route }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val route = "${request.method} ${request.requestUrl!!.encodedPath.removePrefix("/api/v1")}"
        calls.add(route)
        bodies[route] = request.body.readUtf8()
        request.getHeader("Authorization")?.let { authorizations[route] = it }
        return routes[route]?.invoke(request) ?: apiError(404, "not_found", "Introuvable.")
    }
}

fun MockWebServer.client(): ApiClient = ApiClient(url("/").toString(), "CavalierEmeraude-Android-test")

/** Attend qu'une condition devienne vraie, en laissant tourner les coroutines de la session. */
suspend fun until(what: String, timeoutMs: Long = 5000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() > deadline) fail("Délai dépassé : $what")
        delay(10)
    }
}

fun user(id: String = "u1", username: String = "alice", email: String? = "alice@example.test") = RemoteUser(
    id = id, username = username, avatar = "crown.fill",
    ratings = mapOf("blitz" to RatingInfo(1500, 350, true, 0, 0, 0, 0)),
    email = email, emailVerified = false, hasPassword = true,
)

fun game(
    moves: List<String> = emptyList(),
    version: Int = 1,
    you: String = "w",
    status: String = "active",
    result: String? = null,
    reason: String? = null,
    rated: Boolean = true,
    ratingAfter: Pair<Int, Int>? = null,
    nextGameId: String? = null,
) = RemoteGame(
    id = "g1",
    white = RemotePlayer("u1", "alice", "crown.fill", 1500, ratingAfter?.first),
    black = RemotePlayer("u2", "bruno", "star.fill", 1520, ratingAfter?.second),
    you = you,
    initialMs = 180_000, incrementMs = 2000, category = "blitz", rated = rated,
    status = status, result = result, reason = reason,
    moves = moves,
    whiteMs = 180_000, blackMs = 180_000,
    running = if (status != "active") null else if (moves.size % 2 == 0) "w" else "b",
    nextGameId = nextGameId,
    opponentOnline = true,
    version = version,
    createdAt = 1_798_000_000_000,
)

/** Retours sonores enregistrés au lieu d'être joués. */
class RecordingFeedback : GameFeedback {
    val sounds = CopyOnWriteArrayList<SoundEffect>()
    var selections = 0

    override fun play(effect: SoundEffect) {
        sounds.add(effect)
    }

    override fun selection() {
        selections += 1
    }
}
