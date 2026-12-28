package fr.matthieu_lebihan.echecs.online

import fr.matthieu_lebihan.echecs.network.ApiError
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorTextsTest {
    private val texts = frenchTexts()

    @Test
    fun `le message du serveur est affiche tel quel`() {
        assertEquals("Ce pseudo est déjà pris.", texts.describe(ApiError(409, "username_taken", "Ce pseudo est déjà pris.")))
    }

    @Test
    fun `les erreurs du client sont decrites en francais`() {
        assertEquals("Connexion au serveur impossible. Vérifie ta connexion.", texts.describe(ApiError.unreachable()))
        assertEquals("Le serveur multijoueur n'est pas configuré dans cette version.", texts.describe(ApiError.notConfigured()))
        assertEquals("Réponse du serveur illisible.", texts.describe(ApiError(200, "decoding")))
        assertEquals("Connexion requise.", texts.describe(ApiError.unauthenticated()))
        assertEquals("Le serveur a répondu par une erreur (503).", texts.describe(ApiError(503, "http_503")))
    }

    @Test
    fun `un message vide du serveur ne masque pas l'erreur`() {
        assertEquals("Le serveur a répondu par une erreur (500).", texts.describe(ApiError(500, "http_500", " ")))
    }

    @Test
    fun `une erreur inconnue est presentee comme une panne de connexion`() {
        assertEquals("Connexion au serveur impossible. Vérifie ta connexion.", texts.describe(IOException("boom")))
    }
}
