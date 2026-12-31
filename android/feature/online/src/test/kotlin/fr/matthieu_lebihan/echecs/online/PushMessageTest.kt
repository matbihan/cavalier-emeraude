package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.online.push.PushData
import fr.matthieu_lebihan.echecs.online.push.PushDestination
import fr.matthieu_lebihan.echecs.online.push.PushFamily
import fr.matthieu_lebihan.echecs.online.push.PushKind
import fr.matthieu_lebihan.echecs.online.push.PushMessage
import fr.matthieu_lebihan.echecs.online.push.PushText
import fr.matthieu_lebihan.echecs.online.push.PushTexts
import fr.matthieu_lebihan.echecs.online.push.VisibleScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Données reçues → titre, corps, écran à ouvrir, silence au premier plan (contrat : docs/NOTIFICATIONS.md). */
class PushMessageTest {
    private val resolve = PushTexts.resolver(frenchTexts())

    /** Données d'un type à clés, telles que le serveur les envoie (toutes des chaînes). */
    private fun keyed(kind: String, args: String, vararg more: Pair<String, String>) = mapOf(
        "kind" to kind, "userId" to "u2",
        "titleKey" to "push_${kind}_title", "bodyKey" to "push_${kind}_body", "bodyArgs" to args,
    ) + more

    private fun text(data: Map<String, String>): PushText? = PushMessage.parse(data)?.text(resolve)

    @Test
    fun `un message porte le pseudo en titre et ouvre la conversation`() {
        val message = PushMessage.parse(mapOf("kind" to "message", "userId" to "u2", "title" to "bruno", "body" to "Bien joué !"))!!
        assertEquals(PushText("bruno", "Bien joué !"), message.text(resolve))
        assertEquals(PushDestination.Conversation("u2"), message.destination)
        assertEquals(PushFamily.message, message.kind.family)
    }

    @Test
    fun `les textes des cinq types a cles sont ceux du contrat`() {
        assertEquals(PushText("Demande d'ami", "bruno veut t'ajouter en ami."), text(keyed("friend_request", """["bruno"]""")))
        assertEquals(PushText("Nouvel ami", "bruno a accepté ta demande."), text(keyed("friend_accept", """["bruno"]""")))
        assertEquals(PushText("Défi reçu", "bruno te défie en 5+3."), text(keyed("challenge", """["bruno","5+3"]""", "challengeId" to "c1")))
        assertEquals(
            PushText("Défi accepté", "bruno a accepté ton défi : la partie commence."),
            text(keyed("challenge_accept", """["bruno"]""", "gameId" to "g1")),
        )
        assertEquals(PushText("À toi de jouer", "bruno a joué."), text(keyed("your_turn", """["bruno"]""", "gameId" to "g1")))
    }

    @Test
    fun `les quatorze cles du contrat sont des ressources du meme nom`() {
        val contract = listOf("friend_request", "friend_accept", "challenge", "challenge_accept", "correspondence", "correspondence_accept", "your_turn")
            .flatMap { listOf("push_${it}_title", "push_${it}_body") }
        assertEquals(contract.toSet(), PushTexts.ids.keys)
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        for ((key, id) in PushTexts.ids) assertEquals(key, names[id])
    }

    @Test
    fun `chaque type ouvre l'ecran prevu`() {
        fun destination(vararg data: Pair<String, String>) = PushMessage.parse(mapOf(*data))!!.destination
        assertEquals(PushDestination.Friends, destination("kind" to "friend_request", "userId" to "u2"))
        assertEquals(PushDestination.Friends, destination("kind" to "friend_accept", "userId" to "u2"))
        assertEquals(PushDestination.Friends, destination("kind" to "challenge", "userId" to "u2", "challengeId" to "c1"))
        assertEquals(PushDestination.Game("g1"), destination("kind" to "challenge_accept", "userId" to "u2", "gameId" to "g1"))
        assertEquals(PushDestination.Game("g1"), destination("kind" to "your_turn", "userId" to "u2", "gameId" to "g1"))
        assertEquals(PushDestination.Correspondence, destination("kind" to "correspondence", "userId" to "u2"))
        assertEquals(PushDestination.Game("g1"), destination("kind" to "correspondence_accept", "userId" to "u2", "gameId" to "g1"))
        // Identifiant manquant : la liste d'amis plutôt qu'un écran vide.
        assertEquals(PushDestination.Friends, destination("kind" to "your_turn", "userId" to "u2"))
        assertEquals(PushDestination.Friends, destination("kind" to "message", "title" to "bruno", "body" to "…"))
    }

    @Test
    fun `la destination survit au passage par l'intention de la notification`() {
        for (destination in listOf(PushDestination.Conversation("u2"), PushDestination.Friends, PushDestination.Correspondence, PushDestination.Game("g:1"))) {
            assertEquals(destination, PushDestination.decode(destination.encoded))
        }
        assertNull(PushDestination.decode(null))
        assertNull(PushDestination.decode("game:"))
        assertNull(PushDestination.decode("ailleurs"))
    }

    @Test
    fun `un type ou une cle inconnus n'affichent rien`() {
        assertNull(PushMessage.parse(mapOf("kind" to "tournament_start", "userId" to "u2")))
        assertNull(PushMessage.parse(mapOf("userId" to "u2")))
        assertNull(text(mapOf("kind" to "your_turn", "titleKey" to "push_inconnu_title", "bodyKey" to "push_your_turn_body", "bodyArgs" to """["bruno"]""")))
        // Clés absentes, ou message sans texte.
        assertNull(text(mapOf("kind" to "friend_request", "userId" to "u2")))
        assertNull(text(mapOf("kind" to "message", "userId" to "u2", "title" to "bruno")))
    }

    @Test
    fun `des arguments illisibles ou manquants n'affichent pas un texte troue`() {
        assertNull(text(keyed("challenge", """["bruno"]""")))
        assertNull(text(keyed("friend_request", "pas du JSON")))
        assertNull(text(keyed("friend_request", "")))
        assertEquals(emptyList<String>(), PushMessage.parse(keyed("friend_request", """{"a":1}"""))!!.bodyArgs)
    }

    @Test
    fun `en arriere-plan tout s'affiche`() {
        for (screen in listOf(VisibleScreen(), VisibleScreen(isForeground = false, gameId = "g1", onlineGameOpen = true))) {
            for (kind in PushKind.entries) assertFalse(PushMessage(kind, userId = "u2", gameId = "g1").isSilencedBy(screen))
        }
    }

    @Test
    fun `au premier plan message et demande d'ami sont tus, l'application les signale elle-meme`() {
        val message = PushMessage(PushKind.message, userId = "u2", title = "bruno", body = "Salut")
        val request = PushMessage(PushKind.friendRequest, userId = "u2")
        for (screen in listOf(VisibleScreen(isForeground = true), VisibleScreen(isForeground = true, gameId = "g1", onlineGameOpen = true))) {
            assertTrue(message.isSilencedBy(screen))
            assertTrue(request.isSilencedBy(screen))
        }
    }

    @Test
    fun `au premier plan un defi est tu, sauf pendant une partie en ligne ou l'alerte attend`() {
        val challenge = PushMessage(PushKind.challenge, userId = "u2", challengeId = "c1")
        assertTrue(challenge.isSilencedBy(VisibleScreen(isForeground = true)))
        assertFalse(challenge.isSilencedBy(VisibleScreen(isForeground = true, gameId = "g1", onlineGameOpen = true)))
        assertFalse(challenge.isSilencedBy(VisibleScreen(isForeground = true, onlineGameOpen = true)))
    }

    @Test
    fun `a toi de jouer est tu quand la partie est a l'ecran, pas une autre`() {
        val turn = PushMessage(PushKind.yourTurn, userId = "u2", gameId = "g1")
        assertTrue(turn.isSilencedBy(VisibleScreen(isForeground = true, gameId = "g1", onlineGameOpen = true)))
        assertFalse(turn.isSilencedBy(VisibleScreen(isForeground = true, gameId = "g2", onlineGameOpen = true)))
        assertFalse(turn.isSilencedBy(VisibleScreen(isForeground = true)))
        assertFalse(PushMessage(PushKind.yourTurn, userId = "u2").isSilencedBy(VisibleScreen(isForeground = true)))
    }

    @Test
    fun `ami accepte et defi accepte s'affichent toujours`() {
        val screen = VisibleScreen(isForeground = true, gameId = "g1", onlineGameOpen = true)
        for (kind in listOf(PushKind.friendAccept, PushKind.challengeAccept)) {
            assertFalse(PushMessage(kind, userId = "u2", gameId = "g1").isSilencedBy(screen))
            assertFalse(PushMessage(kind, userId = "u2", gameId = "g1").isSilencedBy(VisibleScreen(isForeground = true)))
        }
    }

    @Test
    fun `une meme conversation ou une meme partie remplace sa notification`() {
        val first = PushMessage(PushKind.message, userId = "u2", title = "bruno", body = "Un")
        val second = PushMessage(PushKind.message, userId = "u2", title = "bruno", body = "Deux")
        assertEquals(first.tag, second.tag)
        assertNotEquals(first.tag, PushMessage(PushKind.message, userId = "u3", title = "chloe", body = "Un").tag)
        assertNotEquals(
            PushMessage(PushKind.yourTurn, userId = "u2", gameId = "g1").tag,
            PushMessage(PushKind.yourTurn, userId = "u2", gameId = "g2").tag,
        )
    }

    @Test
    fun `le contenu dechiffre est un objet JSON de chaines`() {
        assertEquals(
            mapOf("kind" to "your_turn", "bodyArgs" to """["Élodie"]"""),
            PushData.decode("""{"kind":"your_turn","bodyArgs":"[\"Élodie\"]"}"""),
        )
        for (text in listOf("", "bonjour", "[1]", """{"kind":{"a":1}}""")) assertEquals(emptyMap<String, String>(), PushData.decode(text))
    }
}
