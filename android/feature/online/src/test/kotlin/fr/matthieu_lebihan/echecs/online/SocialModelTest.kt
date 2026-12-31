package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.common.AppBanner
import fr.matthieu_lebihan.echecs.network.CorrespondenceWaiting
import fr.matthieu_lebihan.echecs.network.InboxResponse
import fr.matthieu_lebihan.echecs.network.RemoteChallenge
import fr.matthieu_lebihan.echecs.network.SocialUser
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SocialModelTest {
    private val server = MockWebServer()
    private val api = FakeApi()
    private val banners = ArrayList<AppBanner>()
    private val bruno = SocialUser("u2", "bruno", "star.fill")
    private val chloe = SocialUser("u3", "chloe", "bolt.fill")
    private val me = SocialUser("u1", "alice", "crown.fill")

    @Volatile private var inbox = InboxResponse(emptyList(), emptyList(), emptyList())

    @Before
    fun start() {
        server.dispatcher = api
        server.start()
        api.on("GET /inbox") { json(inbox) }
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun model(token: String? = "jeton"): Pair<AccountModel, SocialModel> {
        val account = AccountModel(server.client(), MemoryTokenStore(token))
        return account to SocialModel(account, frenchTexts(), onBanner = { banners.add(it) })
    }

    private fun challenge(id: String) = RemoteChallenge(id, bruno, me, 300_000, 0, "pending", null, 1_798_000_300_000)

    @Test
    fun `le premier releve remplit les pastilles sans banniere`() = runBlocking {
        inbox = InboxResponse(
            requests = listOf(bruno),
            unread = listOf(InboxResponse.Thread(chloe, 2, "Salut !", 1000)),
            challenges = emptyList(),
            activeGameId = "g9",
        )
        val (account, social) = model()
        social.refresh()
        assertEquals(3, social.badgeCount)
        assertTrue(banners.isEmpty())
        assertEquals("g9", account.activeGameId)
    }

    @Test
    fun `une nouvelle demande et un nouveau message font chacun une banniere`() = runBlocking {
        val (_, social) = model()
        social.refresh()
        inbox = InboxResponse(listOf(bruno), listOf(InboxResponse.Thread(chloe, 1, "Une partie ?", 2000)), emptyList())
        social.refresh()

        assertEquals(2, banners.size)
        assertEquals("Demande d'ami", banners[0].title)
        assertEquals("bruno souhaite t'ajouter.", banners[0].text)
        assertEquals(OnlineRoutes.friends, banners[0].route)
        assertEquals("chloe", banners[1].title)
        assertEquals("Une partie ?", banners[1].text)

        // Rien de neuf au relevé suivant : pas de répétition.
        social.refresh()
        assertEquals(2, banners.size)

        inbox = InboxResponse(listOf(bruno), listOf(InboxResponse.Thread(chloe, 2, "Alors ?", 3000)), emptyList())
        social.refresh()
        assertEquals(3, banners.size)
        assertEquals("Alors ?", banners[2].text)
    }

    @Test
    fun `la conversation ouverte ne fait pas de banniere`() = runBlocking {
        val (_, social) = model()
        social.refresh()
        social.openConversationId = "u3"
        inbox = InboxResponse(emptyList(), listOf(InboxResponse.Thread(chloe, 1, "Coucou", 2000)), emptyList())
        social.refresh()
        assertTrue(banners.isEmpty())
        assertEquals(1, social.badgeCount)
    }

    @Test
    fun `un defi recu est presente une fois`() = runBlocking {
        val (_, social) = model()
        inbox = InboxResponse(emptyList(), emptyList(), listOf(challenge("c1")))
        social.refresh()
        assertEquals("c1", social.incomingChallenge?.id)
        assertEquals(1, social.badgeCount)

        social.markChallengeHandled("c1")
        assertNull(social.incomingChallenge)
        social.refresh()
        assertNull("Un défi déjà traité n'est pas représenté", social.incomingChallenge)

        inbox = InboxResponse(emptyList(), emptyList(), listOf(challenge("c1"), challenge("c2")))
        social.refresh()
        assertEquals("c2", social.incomingChallenge?.id)

        // Défi retiré ou expiré côté serveur : l'alerte disparaît.
        inbox = InboxResponse(emptyList(), emptyList(), emptyList())
        social.refresh()
        assertNull(social.incomingChallenge)
    }

    @Test
    fun `hors session rien n'est demande et tout est remis a zero`() = runBlocking {
        val (_, social) = model(token = null)
        social.refresh()
        assertTrue(api.calls.isEmpty())
        assertEquals(0, social.badgeCount)
    }

    @Test
    fun `une session refusee vide la boite`() = runBlocking {
        inbox = InboxResponse(listOf(bruno), emptyList(), listOf(challenge("c1")))
        val (account, social) = model()
        social.refresh()
        assertEquals(2, social.badgeCount)
        api.on("GET /inbox") { apiError(401, "unauthenticated", "Session expirée.") }
        social.refresh()
        assertEquals(false, account.isSignedIn)
        assertEquals(0, social.badgeCount)
        assertNull(social.incomingChallenge)
    }

    @Test
    fun `une panne reseau garde le dernier releve`() = runBlocking {
        inbox = InboxResponse(listOf(bruno), emptyList(), emptyList())
        val (account, social) = model()
        social.refresh()
        server.shutdown()
        social.refresh()
        assertEquals(1, social.badgeCount)
        assertTrue(account.isSignedIn)
    }

    @Test
    fun `les parties par correspondance ont leur pastille et leur banniere`() = runBlocking {
        val (_, social) = model()
        inbox = InboxResponse(emptyList(), emptyList(), emptyList())
        social.refresh()
        assertEquals("Serveur plus ancien : rien ne s'affiche", false, social.correspondenceAvailable)
        assertEquals(0, social.correspondenceBadge)

        inbox = InboxResponse(emptyList(), emptyList(), emptyList(), correspondence = CorrespondenceWaiting(yourTurn = 2, received = 1))
        social.refresh()
        assertTrue(social.correspondenceAvailable)
        assertEquals(3, social.correspondenceBadge)
        assertEquals(0, social.badgeCount)
        assertEquals(listOf(OnlineRoutes.correspondence), banners.map { it.route })
        social.refresh()
        assertEquals("Pas de répétition", 1, banners.size)
    }
}
