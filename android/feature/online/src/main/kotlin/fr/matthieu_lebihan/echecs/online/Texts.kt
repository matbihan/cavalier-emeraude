package fr.matthieu_lebihan.echecs.online

import android.content.Context
import androidx.annotation.StringRes
import fr.matthieu_lebihan.echecs.network.ApiError
import kotlin.coroutines.cancellation.CancellationException

/** Accès aux textes du module, pour que la logique reste testable sans Android. */
fun interface Texts {
    fun get(@StringRes id: Int, vararg args: Any): String
}

class ResourceTexts(context: Context) : Texts {
    private val resources = context.applicationContext.resources

    // Sans argument, le texte est rendu tel quel : `getString(id, *args)` le formaterait et échouerait sur un « %1$s ».
    override fun get(id: Int, vararg args: Any): String =
        if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
}

/**
 * Message d'erreur affichable pour un appel à l'API : le texte du serveur quand il en fournit un,
 * sinon la traduction du code produit par le client.
 */
fun Texts.describe(error: Throwable): String {
    val api = error as? ApiError ?: return get(R.string.online_error_network)
    api.serverMessage?.takeIf { it.isNotBlank() }?.let { return it }
    return when (api.code) {
        "network" -> get(R.string.online_error_network)
        "not_configured" -> get(R.string.online_not_configured)
        "decoding" -> get(R.string.online_error_decoding)
        "unauthenticated" -> get(R.string.online_error_unauthenticated)
        else -> get(R.string.online_error_http, api.status)
    }
}

/** Exécute `block` et rend `null` en cas d'échec, sans avaler l'annulation de la coroutine. */
internal suspend fun <T> attempt(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
