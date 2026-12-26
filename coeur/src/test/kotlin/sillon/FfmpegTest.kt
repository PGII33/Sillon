package sillon

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** Avec le vrai ffmpeg, quand il est là. */
class FfmpegTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private fun son(nom: String, vararg format: String) = File(musique, nom).also { f ->
        val code = runCatching { ProcessBuilder(listOf("ffmpeg", "-nostdin", "-v", "quiet", "-f", "lavfi", "-i", "sine=frequency=440:duration=3") + format + f.path).inheritIO().start().waitFor() }.getOrDefault(-1)
        assumeTrue(code == 0, "pas de ffmpeg")
    }

    @Test fun `un aac brut, même nommé mp3, devient m4a sans que son son change, puis s'étiquette`() {
        val brut = arrayOf("-c:a", "aac", "-f", "adts")
        for (f in listOf(son("signal.aac", *brut), son("Bedroom Dreams - Camellia.mp3", *brut))) {
            val original = f.readBytes(); val donnees = File(racine, f.name); val audio = Ffmpeg()
            val propositions = Propositions(donnees)
            val retouches = Retouches(donnees, Bibliotheque(musique), audio, propositions)
            val m4a = retouches.reparer(f).vers
            assertEquals("m4a", m4a.extension); assertFalse(f.exists()); assertTrue(audio.lire(m4a)!!.conforme)
            retouches.appliquer(Proposition(m4a, m4a.length(), m4a.lastModified(), true, listOf(Changement(Champ.TITRE, null, "Camellia"))))
            assertEquals("Camellia", audio.lire(m4a)!!.tags[Champ.TITRE])
            retouches.annulables().forEach(retouches::annuler)
            assertContentEquals(original, f.readBytes())
        }
    }

    @Test fun `deux sons différents n'ont pas le même sceau`() {
        val a = son("a.aac", "-c:a", "aac", "-f", "adts"); val b = son("b.aac", "-af", "volume=0.5", "-c:a", "aac", "-f", "adts")
        assertNotEquals(Ffmpeg().sceau(a), Ffmpeg().sceau(b)); assertNotNull(Ffmpeg().sceau(son("c.mp3", "-c:a", "libmp3lame")))
    }
}
