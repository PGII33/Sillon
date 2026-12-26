package sillon

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** L'adresse d'un essai, avec un faux yt-dlp et un faux YouTube. */
class YtDlpTest {
    private val racine = createTempDirectory().toFile()
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    @Test fun `une adresse qui ne donne pas la fin du son est remplacée, une bonne est gardée`() {
        val demandes = ArrayList<String>()
        FauxServeur { chemin, _, _ -> synchronized(demandes) { demandes += chemin }; (if (chemin == "/mauvaise") 403 else 206) to "x" }.use { s ->
            // La première adresse est mauvaise, la suivante est bonne.
            val compte = File(racine, "compte")
            val faux = Programme(listOf("sh", "-c", """echo x >> "$compte"; [ $(wc -l < "$compte") = 1 ] && a=mauvaise || a=bonne; printf 'SILLON\t${s.url}/%s?clen=500\n' ${'$'}a""", "yt-dlp"))
            val yt = YtDlp(faux)
            assertEquals("${s.url}/bonne?clen=500", yt.adresse("abc")); assertEquals(listOf("/mauvaise", "/bonne"), demandes)
            yt.adresse("abc"); assertEquals(2, compte.readLines().size, "réécouter ne redemande rien à yt-dlp")
        }
    }

    @Test fun `une vidéo refusée dit pourquoi`() {
        val yt = YtDlp(Programme(listOf("sh", "-c", "echo 'ERROR: [youtube] abcdefghijk: Private video'", "yt-dlp")))
        assertTrue("robot" in YtDlp.lireErreur("ERROR: [youtube] abcdefghijk: Sign in to confirm you’re not a bot. Use --cookies").second.raison)
        assertEquals("Private video", assertFailsWith<SonIndisponible> { yt.adresse("abcdefghijk") }.message)
    }
}
