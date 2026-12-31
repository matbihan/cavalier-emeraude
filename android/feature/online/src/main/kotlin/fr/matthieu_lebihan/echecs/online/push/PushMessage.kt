package fr.matthieu_lebihan.echecs.online.push

import fr.matthieu_lebihan.echecs.online.R
import fr.matthieu_lebihan.echecs.online.Texts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

// Notifications distantes : logique pure (contrat dans docs/NOTIFICATIONS.md), sans Android ni réseau.

/** Familles de notifications que le joueur peut couper une à une ; `rawValue` est le nom attendu par le serveur. */
enum class PushFamily(val rawValue: String) {
    message("message"),
    friend("friend"),
    challenge("challenge"),
    yourTurn("your_turn"),
}

/** Types de notifications envoyés par le serveur (champ `kind`). */
enum class PushKind(val rawValue: String, val family: PushFamily) {
    message("message", PushFamily.message),
    friendRequest("friend_request", PushFamily.friend),
    friendAccept("friend_accept", PushFamily.friend),
    challenge("challenge", PushFamily.challenge),
    challengeAccept("challenge_accept", PushFamily.challenge),
    correspondence("correspondence", PushFamily.challenge),
    correspondenceAccept("correspondence_accept", PushFamily.challenge),
    yourTurn("your_turn", PushFamily.yourTurn),
}

/** Écran ouvert par un appui sur la notification. */
sealed interface PushDestination {
    data class Conversation(val userId: String) : PushDestination
    data object Friends : PushDestination
    data object Correspondence : PushDestination
    data class Game(val gameId: String) : PushDestination

    /** Forme portée par l'intention de la notification. */
    val encoded: String
        get() = when (this) {
            is Conversation -> "conversation:$userId"
            Friends -> "friends"
            Correspondence -> "correspondence"
            is Game -> "game:$gameId"
        }

    companion object {
        fun decode(text: String?): PushDestination? {
            val value = text ?: return null
            val id = value.substringAfter(':', "")
            return when {
                value == "friends" -> Friends
                value == "correspondence" -> Correspondence
                value.startsWith("conversation:") && id.isNotEmpty() -> Conversation(id)
                value.startsWith("game:") && id.isNotEmpty() -> Game(id)
                else -> null
            }
        }
    }
}

/** Titre et corps affichés. */
data class PushText(val title: String, val body: String)

/**
 * Ce que le joueur a sous les yeux.
 *
 * @param isForeground l'application est au premier plan : elle relève elle-même la boîte de réception.
 * @param gameId partie en ligne à l'écran, ou `null`.
 * @param onlineGameOpen une partie en ligne est ouverte : l'alerte « Défi reçu » de l'application attend sa fermeture.
 */
data class VisibleScreen(val isForeground: Boolean = false, val gameId: String? = null, val onlineGameOpen: Boolean = false)

/** Données d'un message reçu, une fois déchiffré (toutes des chaînes). */
data class PushMessage(
    val kind: PushKind,
    val userId: String? = null,
    val gameId: String? = null,
    val challengeId: String? = null,
    /** Texte direct, pour `message` seulement. */
    val title: String? = null,
    val body: String? = null,
    /** Clés de texte et arguments du corps, pour les autres types. */
    val titleKey: String? = null,
    val bodyKey: String? = null,
    val bodyArgs: List<String> = emptyList(),
) {
    /** Écran à ouvrir. Une partie sans identifiant retombe sur la liste d'amis, une conversation sans ami aussi. */
    val destination: PushDestination
        get() = when (kind) {
            PushKind.message -> userId?.let { PushDestination.Conversation(it) } ?: PushDestination.Friends
            PushKind.friendRequest, PushKind.friendAccept, PushKind.challenge -> PushDestination.Friends
            PushKind.correspondence -> PushDestination.Correspondence
            PushKind.correspondenceAccept -> gameId?.let { PushDestination.Game(it) } ?: PushDestination.Correspondence
            PushKind.challengeAccept, PushKind.yourTurn -> gameId?.let { PushDestination.Game(it) } ?: PushDestination.Friends
        }

    /**
     * Repère de la notification : un nouveau message du même ami ou un nouveau coup dans la même partie
     * remplace la notification précédente au lieu de s'empiler.
     */
    val tag: String
        get() = when (kind) {
            PushKind.message -> "message:${userId.orEmpty()}"
            PushKind.yourTurn, PushKind.challengeAccept, PushKind.correspondenceAccept -> "${kind.rawValue}:${gameId.orEmpty()}"
            PushKind.challenge -> "challenge:${challengeId ?: userId.orEmpty()}"
            PushKind.friendRequest, PushKind.friendAccept, PushKind.correspondence -> "${kind.rawValue}:${userId.orEmpty()}"
        }

    /**
     * Texte à afficher. `resolve` rend le texte d'une clé (`push_…`) avec ses arguments, ou `null` si la clé
     * est inconnue de cette version de l'application : la notification n'est alors pas affichée.
     */
    fun text(resolve: (key: String, args: List<String>) -> String?): PushText? {
        if (kind == PushKind.message) {
            val sender = title?.takeIf { it.isNotBlank() } ?: return null
            val content = body?.takeIf { it.isNotBlank() } ?: return null
            return PushText(sender, content)
        }
        val resolvedTitle = titleKey?.let { resolve(it, emptyList()) } ?: return null
        val resolvedBody = bodyKey?.let { resolve(it, bodyArgs) } ?: return null
        return PushText(resolvedTitle, resolvedBody)
    }

    /**
     * Vrai si la notification du système ferait doublon. Au premier plan, l'application signale déjà elle-même
     * les messages, les demandes d'ami et les parties par correspondance proposées (bannières) et les défis (alerte « Défi reçu ») ; cette alerte étant
     * retenue pendant une partie en ligne, le défi garde alors sa notification. « À toi de jouer » se tait
     * quand la partie est à l'écran. Ami accepté et défi accepté s'affichent toujours.
     */
    fun isSilencedBy(screen: VisibleScreen): Boolean = when (kind) {
        PushKind.message, PushKind.friendRequest, PushKind.correspondence -> screen.isForeground
        PushKind.challenge -> screen.isForeground && !screen.onlineGameOpen
        PushKind.yourTurn -> screen.isForeground && gameId != null && gameId == screen.gameId
        PushKind.friendAccept, PushKind.challengeAccept, PushKind.correspondenceAccept -> false
    }

    companion object {
        /** `null` pour un type inconnu (serveur plus récent que l'application) : rien n'est affiché. */
        fun parse(data: Map<String, String>): PushMessage? {
            val kind = PushKind.entries.firstOrNull { it.rawValue == data["kind"] } ?: return null
            fun field(name: String): String? = data[name]?.takeIf { it.isNotEmpty() }
            return PushMessage(
                kind = kind,
                userId = field("userId"),
                gameId = field("gameId"),
                challengeId = field("challengeId"),
                title = field("title"),
                body = field("body"),
                titleKey = field("titleKey"),
                bodyKey = field("bodyKey"),
                bodyArgs = parseArgs(data["bodyArgs"]),
            )
        }

        /** `bodyArgs` est un tableau JSON encodé dans une chaîne ; illisible ou absent : aucun argument. */
        private fun parseArgs(text: String?): List<String> {
            if (text.isNullOrBlank()) return emptyList()
            return runCatching { Json.parseToJsonElement(text).jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList())
        }
    }
}

/** Les quatorze clés de texte du contrat ; les ressources de `strings.xml` portent exactement ces noms. */
object PushTexts {
    val ids: Map<String, Int> = mapOf(
        "push_friend_request_title" to R.string.push_friend_request_title,
        "push_friend_request_body" to R.string.push_friend_request_body,
        "push_friend_accept_title" to R.string.push_friend_accept_title,
        "push_friend_accept_body" to R.string.push_friend_accept_body,
        "push_challenge_title" to R.string.push_challenge_title,
        "push_challenge_body" to R.string.push_challenge_body,
        "push_challenge_accept_title" to R.string.push_challenge_accept_title,
        "push_challenge_accept_body" to R.string.push_challenge_accept_body,
        "push_correspondence_title" to R.string.push_correspondence_title,
        "push_correspondence_body" to R.string.push_correspondence_body,
        "push_correspondence_accept_title" to R.string.push_correspondence_accept_title,
        "push_correspondence_accept_body" to R.string.push_correspondence_accept_body,
        "push_your_turn_title" to R.string.push_your_turn_title,
        "push_your_turn_body" to R.string.push_your_turn_body,
    )

    private val placeholder = Regex("""%(\d+)\$""")

    /** Résolution d'une clé par les textes du module ; `null` si la clé est inconnue ou s'il manque un argument. */
    fun resolver(texts: Texts): (String, List<String>) -> String? = resolver@{ key, args ->
        val id = ids[key] ?: return@resolver null
        runCatching {
            val raw = texts.get(id)
            val needed = placeholder.findAll(raw).maxOfOrNull { it.groupValues[1].toInt() } ?: 0
            when {
                needed > args.size -> null
                needed == 0 -> raw
                else -> texts.get(id, *args.toTypedArray())
            }
        }.getOrNull()
    }
}
