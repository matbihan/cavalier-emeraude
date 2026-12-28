package fr.matthieu_lebihan.echecs.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteLinksTest {
    @Test
    fun `le lien d'invitation est celui de l'application iOS`() {
        assertEquals("chessarena://invite/AB12CD", InviteLinks.url("AB12CD"))
        assertEquals("AB12CD", InviteLinks.code("chessarena://invite/AB12CD"))
        assertEquals("AB12CD", InviteLinks.code(" chessarena://invite/ab12cd "))
    }

    @Test
    fun `une adresse https n'est acceptee que sur l'hote du serveur`() {
        assertEquals("AB12CD", InviteLinks.code("https://jeu.example.test/x/invite/AB12CD", "jeu.example.test"))
        assertNull(InviteLinks.code("https://ailleurs.example.test/invite/AB12CD", "jeu.example.test"))
        assertNull(InviteLinks.code("https://jeu.example.test/invite/AB12CD"))
    }

    @Test
    fun `les autres adresses sont refusees`() {
        assertNull(InviteLinks.code("chessarena://autre/AB12CD"))
        assertNull(InviteLinks.code("chessarena://invite/AB"))
        assertNull(InviteLinks.code("chessarena://invite/AB12CD/suite"))
        assertNull(InviteLinks.code("chessarena://invite/AB-2CD"))
        assertNull(InviteLinks.code("pas une adresse"))
    }

    @Test
    fun `un code fait quatre a huit lettres ou chiffres`() {
        assertTrue(InviteLinks.isValidCode("AB12"))
        assertTrue(InviteLinks.isValidCode("AB12CD34"))
        assertFalse(InviteLinks.isValidCode("AB1"))
        assertFalse(InviteLinks.isValidCode("AB12CD345"))
        assertFalse(InviteLinks.isValidCode("AB 2CD"))
    }
}
