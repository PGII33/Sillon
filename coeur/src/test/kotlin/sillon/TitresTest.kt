package sillon

import kotlin.test.*

class TitresTest {
    private fun verifier(titre: String, chaine: String, attendu: TitreArtiste) = assertEquals(attendu, deduire(titre, chaine))

    @Test fun `titre et artiste sont déduits du titre de la vidéo`() {
        verifier("BoyWithUke - Ghost (Lyrics)", "X", TitreArtiste("Ghost", "BoyWithUke"))
        verifier("Cafuné - Tek It (I Watch The Moon) [Official Video]", "X", TitreArtiste("Tek It (I Watch The Moon)", "Cafuné"))
        verifier("Alok x Mondello – LET’S GO (Official Visualizer)", "X", TitreArtiste("LET’S GO", "Alok x Mondello"))
        verifier("CHRYSTAL - THE DAYS (NOTION REMIX)", "X", TitreArtiste("THE DAYS (NOTION REMIX)", "CHRYSTAL"))
    }

    @Test fun `sans séparateur, l'artiste est la chaîne`() {
        verifier("Basique", "OrelsanVEVO", TitreArtiste("Basique", "Orelsan"))
        verifier("Sous-titre a-b", "Moi", TitreArtiste("Sous-titre a-b", "Moi"))
        verifier("A - B", "Orelsan - Topic", TitreArtiste("A - B", "Orelsan"))
        verifier("Take Me To Church - BBC", "BBC", TitreArtiste("Take Me To Church", "BBC"))
        verifier("(Lyrics)", "Moi", TitreArtiste("(Lyrics)", "Moi"))
    }

    @Test fun `les noms de fichiers sont acceptés partout`() {
        assertEquals("AC_DC_ live_", nomDeFichier("AC/DC: live?."))
        assertEquals("_", nomDeFichier("..."))
        assertTrue(nomDeFichier("é".repeat(300)).toByteArray().size <= 180)
        assertFalse(nomDeFichier("🎵".repeat(100)).last().isHighSurrogate())
    }
}
