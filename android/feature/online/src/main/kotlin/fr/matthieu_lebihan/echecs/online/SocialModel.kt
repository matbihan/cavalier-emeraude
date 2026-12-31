package fr.matthieu_lebihan.echecs.online

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.AppBanner
import fr.matthieu_lebihan.echecs.network.InboxResponse
import fr.matthieu_lebihan.echecs.network.RemoteChallenge
import kotlinx.coroutines.delay

/**
 * Ce qui attend le joueur en ligne : demandes d'ami, messages non lus, défis.
 * Tant que l'application est au premier plan, le serveur est interrogé régulièrement ; en arrière-plan, seules
 * les notifications distantes (`push`), si elles sont configurées et activées, préviennent le joueur.
 */
class SocialModel(
    private val account: AccountModel,
    private val texts: Texts,
    /** Affiche une bannière (demande d'ami, message reçu). */
    private val onBanner: (AppBanner) -> Unit,
    private val pollIntervalMs: Long = 8000,
) {
    var inbox: InboxResponse? by mutableStateOf(null)
        private set

    /** Défi reçu à présenter au joueur. */
    var incomingChallenge: RemoteChallenge? by mutableStateOf(null)
        private set

    /** Conversation ouverte à l'écran : ses messages ne déclenchent pas de bannière. */
    var openConversationId: String? = null

    private var knownRequests: Set<String>? = null
    private var knownThreads: Map<String, Long> = emptyMap()
    private val handledChallenges = HashSet<String>()

    /** Nombre de nouveautés : demandes d'ami, messages non lus et défis. */
    val badgeCount: Int
        get() = inbox?.let { inbox -> inbox.requests.size + inbox.unread.sumOf { it.count } + inbox.challenges.size } ?: 0

    /** Interroge le serveur jusqu'à l'annulation de la coroutine. */
    suspend fun run() {
        while (true) {
            refresh()
            delay(pollIntervalMs)
        }
    }

    suspend fun refresh() {
        if (!account.isSignedIn) {
            reset()
            return
        }
        val new = attempt { account.api.inbox() } ?: run {
            // Session refusée pendant l'appel : plus rien à afficher.
            if (!account.isSignedIn) reset()
            return
        }
        announce(new)
        inbox = new
        if (account.activeGameId != new.activeGameId) account.noteActiveGame(new.activeGameId)
    }

    fun reset() {
        inbox = null
        incomingChallenge = null
        knownRequests = null
        knownThreads = emptyMap()
    }

    fun markChallengeHandled(id: String) {
        handledChallenges.add(id)
        if (incomingChallenge?.id == id) incomingChallenge = null
    }

    private fun announce(new: InboxResponse) {
        // Au premier relevé, les demandes déjà en attente n'apparaissent que dans les pastilles.
        knownRequests?.let { known ->
            for (user in new.requests) {
                if (user.id in known) continue
                onBanner(
                    AppBanner(
                        symbol = "person.fill",
                        title = texts.get(R.string.online_banner_friend_request_title),
                        text = texts.get(R.string.online_banner_friend_request_text, user.username),
                        route = OnlineRoutes.friends,
                    ),
                )
            }
            for (thread in new.unread) {
                if (thread.latestAt <= (knownThreads[thread.from.id] ?: 0) || thread.from.id == openConversationId) continue
                onBanner(
                    AppBanner(
                        symbol = "paperplane.fill",
                        title = thread.from.username,
                        text = thread.preview,
                        route = OnlineRoutes.conversation(thread.from.id),
                    ),
                )
            }
        }
        knownRequests = new.requests.map { it.id }.toSet()
        knownThreads = new.unread.associate { it.from.id to it.latestAt }
        val current = incomingChallenge
        if (current == null) {
            incomingChallenge = new.challenges.firstOrNull { it.id !in handledChallenges }
        } else if (new.challenges.none { it.id == current.id }) {
            incomingChallenge = null
        }
    }
}
