package fr.matthieu_lebihan.echecs.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Erreur renvoyée par l'API ou par le réseau.
 *
 * `serverMessage` est le texte français fourni par le serveur ; les erreurs produites par le client
 * (`network`, `not_configured`, `decoding`, `http_…`, `unauthenticated`) n'en ont pas : l'application
 * les traduit à partir de `code`.
 */
class ApiError(
    /** Statut HTTP ; 0 quand le serveur n'a pas pu être joint. */
    val status: Int,
    val code: String,
    val serverMessage: String? = null,
    /** Partie déjà en cours, quand le serveur refuse d'en créer une autre. */
    val gameId: String? = null,
) : Exception(serverMessage ?: code) {
    val isNetworkFailure: Boolean get() = status == 0

    companion object {
        fun unreachable() = ApiError(0, "network")
        fun notConfigured() = ApiError(0, "not_configured")
        fun unauthenticated() = ApiError(401, "unauthenticated")
    }
}

/** Corps JSON déjà encodé d'une requête. */
class JsonBody(val text: String) {
    companion object {
        inline fun <reified T> of(value: T): JsonBody = JsonBody(ApiClient.json.encodeToString(serializer<T>(), value))
        val empty = JsonBody("{}")
    }
}

/**
 * Client HTTP de l'API (`/api/v1`). Sans état : le jeton est fourni à chaque appel.
 * Envoie toujours un en-tête `User-Agent` : le pare-feu de l'hébergeur répond 429 sans lui.
 */
class ApiClient(
    baseUrl: String?,
    private val userAgent: String,
    client: OkHttpClient = OkHttpClient(),
) {
    val baseUrl: HttpUrl? = baseUrl?.trim()?.takeIf { it.isNotEmpty() }?.toHttpUrlOrNull()

    private val http = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .cache(null)
        .build()

    val isConfigured: Boolean get() = baseUrl != null

    /** Adresse d'une page publique servie à côté de l'API (`confidentialite.html`, `assistance.html`). */
    fun publicPage(name: String): String? = baseUrl?.newBuilder()?.addPathSegment(name)?.build()?.toString()

    @Serializable
    private data class ErrorEnvelope(val error: Body) {
        @Serializable
        data class Body(val code: String, val message: String, val gameId: String? = null)
    }

    suspend inline fun <reified R> send(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: JsonBody? = null,
        token: String?,
        timeoutSeconds: Long = 15,
    ): R = send(serializer<R>(), method, path, query, body, token, timeoutSeconds)

    suspend fun <R> send(
        deserializer: KSerializer<R>,
        method: String,
        path: String,
        query: Map<String, String>,
        body: JsonBody?,
        token: String?,
        timeoutSeconds: Long,
    ): R {
        val base = baseUrl ?: throw ApiError.notConfigured()
        val url = base.newBuilder().addPathSegments("api/v1" + path).apply {
            query.toSortedMap().forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        val payload = when {
            body != null -> body.text.toRequestBody(JSON_MEDIA)
            method == "POST" || method == "PATCH" || method == "PUT" -> ByteArray(0).toRequestBody(null)
            else -> null
        }
        val request = Request.Builder().url(url).method(method, payload)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        val call = http.newBuilder().callTimeout(timeoutSeconds, TimeUnit.SECONDS).readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build().newCall(request)

        val (status, text) = call.await()
        if (status !in 200..299) {
            val envelope = runCatching { json.decodeFromString(ErrorEnvelope.serializer(), text) }.getOrNull()
            if (envelope != null) throw ApiError(status, envelope.error.code, envelope.error.message, envelope.error.gameId)
            throw ApiError(status, "http_$status")
        }
        return try {
            json.decodeFromString(deserializer, text)
        } catch (e: Exception) {
            throw ApiError(status, "decoding")
        }
    }

    /** Exécute l'appel ; l'annulation de la coroutine coupe la connexion (interrogation longue comprise). */
    private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(ApiError.unreachable())
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use { it.code to (it.body?.string() ?: "") }
                } catch (e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(ApiError.unreachable())
                    return
                }
                if (continuation.isActive) continuation.resume(result)
            }
        })
    }

    companion object {
        private val JSON_MEDIA = "application/json".toMediaType()

        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }
    }
}
