package sillon

import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.*

class RetouchesTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    private val donnees = File(racine, "donnees")
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    /** Faux format : une ligne d'étiquettes, le son, une fin variable. */
    private val son = Random(1).nextBytes(200_000)
    private val original = "vieilles étiquettes\n".toByteArray() + son + "FIN".toByteArray()
    private val morceau = File(musique, "a.mp3").apply { writeBytes(original); setLastModified(1_500_000_000_000) }
    private var abime = false
    private var vraie = "mp3"
    private val audio = object : OutilsAudio {
        override fun ecouter(fichier: File) = error("inutile ici")
        override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = error("inutile ici")
        override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) =
            destination.writeBytes("$tags, une ligne bien plus longue\n".toByteArray() + (if (abime) son.copyOf(100) else son))
        override fun sceau(fichier: File) = fichier.readBytes().let { o -> val d = o.indexOf('\n'.code.toByte()) + 1; o.copyOfRange(d, minOf(o.size, d + son.size)).contentHashCode().toString() }
        override fun lire(fichier: File) = Lecture(mapOf(Champ.ALBUM to "Album"), pochette = false, image = false, vraie)
    }
    private var maintenant = Instant.parse("2026-12-24T12:00:00Z")
    private val propositions = Propositions(donnees)
    private fun retouches() = Retouches(donnees, Bibliotheque(musique), audio, propositions) { maintenant }
    private fun proposition(f: File = morceau) = Proposition(f, f.length(), f.lastModified(), sure = true, listOf(Changement(Champ.ALBUM, null, "Album"))).also(propositions::noter)
    private fun sauvegardes() = File(donnees, "sauvegardes").listFiles().orEmpty().toList()

    @Test fun `appliquer puis annuler rend le fichier à l'octet près, date comprise`() {
        retouches().appliquer(proposition())
        assertFalse(original.contentEquals(morceau.readBytes()))
        assertEquals(emptyList(), propositions.enAttente(), "le morceau retouché n'est plus proposé")
        assertTrue(sauvegardes().single().length() < 1_000, "le son n'est pas gardé deux fois")
        val r = retouches().annulables().single()
        retouches().annuler(r)
        assertContentEquals(original, morceau.readBytes()); assertEquals(1_500_000_000_000, morceau.lastModified())
        assertEquals(emptyList(), retouches().annulables()); assertEquals(emptyList(), sauvegardes())
    }

    @Test fun `deux retouches s'annulent l'une après l'autre`() {
        retouches().appliquer(proposition()); maintenant += Duration.ofMinutes(1)
        val p = proposition().let { it.copy(changements = listOf(Changement(Champ.ALBUM, "x", "Autre"))) }
        retouches().appliquer(p, p.changements)
        val t = retouches(); t.annulables().forEach(t::annuler)
        assertContentEquals(original, morceau.readBytes())
    }

    @Test fun `un morceau modifié entre-temps n'est jamais écrasé`() {
        val p = proposition(); morceau.appendText("autre")
        assertFailsWith<RetoucheRefusee> { retouches().appliquer(p) }
        retouches().appliquer(proposition()); morceau.appendText("encore")
        val contenu = morceau.readBytes()
        assertFailsWith<RetoucheRefusee> { retouches().let { it.annuler(it.annulables().single()) } }
        assertContentEquals(contenu, morceau.readBytes())
    }

    @Test fun `si le son changeait, rien n'est écrit`() {
        abime = true
        assertFailsWith<IOException> { retouches().appliquer(proposition()) }
        assertContentEquals(original, morceau.readBytes()); assertEquals(emptyList(), sauvegardes())
    }

    @Test fun `une coupure avant ou après l'écriture est comprise au lancement suivant`() {
        retouches().appliquer(proposition())
        val journal = File(donnees, "retouches.jsonl")
        journal.writeText(journal.readLines().first() + "\n") // la note FAITE est perdue
        assertEquals(EtatRetouche.FAITE, retouches().annulables().single().etat)
        journal.writeText(journal.readLines().first() + "\n"); morceau.writeBytes(original) // l'écriture n'a pas eu lieu
        assertEquals(emptyList(), retouches().annulables())
    }

    @Test fun `les sauvegardes s'effacent après 90 jours`() {
        retouches().appliquer(proposition())
        maintenant += Duration.ofDays(89); assertEquals(1, retouches().annulables().size)
        maintenant += Duration.ofDays(2); assertEquals(0, retouches().annulables().size); assertEquals(emptyList(), sauvegardes())
    }

    @Test fun `un faux mp3 est refusé`() {
        vraie = "m4a"
        assertContains(assertFailsWith<RetoucheRefusee> { retouches().appliquer(proposition()) }.message!!, "m4a")
        assertContentEquals(original, morceau.readBytes())
    }

    @Test fun `un format sans étiquettes est refusé`() {
        vraie = "webm"
        val f = File(musique, "b.webm").apply { writeText("x") }
        assertFailsWith<RetoucheRefusee> { retouches().appliquer(proposition(f)) }
    }
}
