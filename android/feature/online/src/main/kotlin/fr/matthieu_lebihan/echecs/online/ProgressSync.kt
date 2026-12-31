package fr.matthieu_lebihan.echecs.online

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.matthieu_lebihan.echecs.common.data.JsonFile
import fr.matthieu_lebihan.echecs.common.data.ProgressVault
import fr.matthieu_lebihan.echecs.common.data.syncKey
import fr.matthieu_lebihan.echecs.common.data.syncValue
import fr.matthieu_lebihan.echecs.common.data.toSavedGame
import fr.matthieu_lebihan.echecs.core.SyncLedger
import fr.matthieu_lebihan.echecs.core.SyncRequest
import fr.matthieu_lebihan.echecs.core.SyncResponse
import fr.matthieu_lebihan.echecs.network.JsonBody
import fr.matthieu_lebihan.echecs.network.OnlineApi
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** `POST /me/progress` : ajoutée ici, `:network` ne connaissant pas les modèles de `:core`. */
private suspend fun OnlineApi.syncProgress(body: SyncRequest): SyncResponse =
    request("POST", "/me/progress", body = JsonBody.of(body), timeoutSeconds = 20)

/**
 * Synchronise la progression (problèmes, leçons, missions, succès, historique) avec le compte en ligne.
 * Contrat et règles de fusion : docs/SYNCHRONISATION.md.
 *
 * Sans compte, rien n'est envoyé ni retenu. Hors connexion, tout reste sur l'appareil et part à la prochaine occasion.
 */
class ProgressSync(
    private val account: AccountModel,
    private val vault: ProgressVault,
    directory: File,
    private val scope: CoroutineScope,
    private val delayMillis: Long = 2000,
) {
    enum class Status {
        /** Pas encore d'échange depuis le lancement. */
        waiting,
        syncing,
        done,
        failed,

        /** La progression de cet appareil appartient à un autre compte : le joueur doit choisir. */
        otherAccount,
    }

    var status: Status by mutableStateOf(Status.waiting)
        private set

    private val file = JsonFile(File(directory, "sync.json"), SyncLedger.serializer())
    private var ledger: SyncLedger = file.load() ?: SyncLedger()
    private var isRunning = false
    private var runAgain = false
    private var pending: Job? = null

    init {
        vault.onLocalChange = { schedule() }
        vault.onPlayerDelete = { games ->
            save(ledger.noteDeleted(games.map { it.syncKey }))
            schedule()
        }
    }

    /** L'état ne s'affiche que pour un compte ouvert sur un serveur qui sait synchroniser. */
    val isAvailable: Boolean get() = account.user != null && account.progressAvailable

    /** Une suppression sur cet appareil vaut-elle pour tout le compte ? */
    val isLinked: Boolean get() = ledger.owner != null

    /** Demande une synchronisation après un changement local ; plusieurs changements rapprochés n'en font qu'une. */
    fun schedule() {
        if (!account.isSignedIn) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMillis)
            // Détachée : un changement suivant annule l'attente, jamais un échange commencé.
            scope.launch { synchronize() }
        }
    }

    suspend fun synchronize() {
        if (!account.isSignedIn) return
        if (!account.progressAvailable) account.refreshCapabilities()
        if (account.user == null) account.refresh()
        val user = account.user?.id ?: return
        if (!account.progressAvailable) return
        if (isRunning) {
            runAgain = true
            return
        }
        if (ledger.owner == null) {
            // Une progression née sans compte n'impose pas son niveau à celui, daté, du compte.
            vault.forgetLevelDate()
            save(ledger.link(user))
        }
        if (ledger.owner != user) {
            status = Status.otherAccount
            return
        }

        isRunning = true
        status = Status.syncing
        try {
            // Borne de sécurité : un historique plein tient en cent échanges dans chaque sens.
            for (round in 0 until 250) {
                runAgain = false
                val again = exchange(user) ?: break
                if (!again && !runAgain) break
            }
            status = if (ledger.owner == user && account.user?.id == user) Status.done else Status.waiting
        } catch (e: CancellationException) {
            status = Status.waiting
            throw e
        } catch (e: Exception) {
            status = if (account.isSignedIn) Status.failed else Status.waiting
        } finally {
            isRunning = false
        }
    }

    /** Un aller-retour. Vrai s'il en faut un autre ; `null` si la réponse ne concerne plus cet appareil. */
    private suspend fun exchange(user: String): Boolean? {
        val games = vault.games.asSequence().filter { it.syncKey !in ledger.sent }.mapNotNull { it.syncValue }
        val request = ledger.request(vault.today, vault.training, vault.engagement, games)
        val response = account.api.syncProgress(request)
        // Le compte ou le choix du joueur a changé pendant l'échange.
        if (account.user?.id != user || ledger.owner != user || ledger.device != request.device) return null

        val (next, changes) = ledger.absorb(response, request, vault.games.mapTo(HashSet()) { it.syncKey })
        vault.merge(response, changes.added.mapNotNull { it.toSavedGame() }, changes.removed, request.day)
        // Écrit après l'historique : interrompue entre les deux, l'application redemanderait les mêmes parties.
        save(next)
        // Les progressions réunies ont pu débloquer un succès ou finir les missions : le compte doit le savoir.
        val state = vault.engagement
        val gained = state.unlocked.keys.any { it !in response.engagement.unlocked && it !in request.engagement.unlocked } ||
            state.perfectDays.any { it !in response.engagement.perfectDays && it !in request.engagement.perfectDays }
        return changes.again || gained
    }

    // Changement de compte

    /** La progression de cet appareil rejoint aussi le compte ouvert. */
    suspend fun addToCurrentAccount() {
        detach()
        synchronize()
    }

    /** Efface la progression de cet appareil et la remplace par celle du compte ouvert. */
    suspend fun replaceWithCurrentAccount() {
        save(SyncLedger())
        vault.clear()
        synchronize()
    }

    /** Le compte n'existe plus : la progression reste sur l'appareil, sans propriétaire. */
    fun detach() {
        vault.absorbOthers()
        save(SyncLedger())
        status = Status.waiting
    }

    private fun save(value: SyncLedger) {
        ledger = value
        file.save(value)
    }
}
