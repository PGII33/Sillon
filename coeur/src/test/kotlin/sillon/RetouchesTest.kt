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
    private var vraie: String? = "mp3"
    private var film = false
    private var etiquettes = mapOf(Champ.ALBUM to "Album")
    private val audio = object : OutilsAudio {
        override fun ecouter(fichier: File) = error("inutile ici")
        override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = error("inutile ici")
        override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) =
            destination.writeBytes("$tags, une ligne bien plus longue\n".toByteArray() + (if (abime) son.copyOf(100) else son))
        override fun sceau(fichier: File) = fichier.readBytes().let { o -> val d = o.indexOf('\n'.code.toByte()) + 1; o.copyOfRange(d, minOf(o.size, d + son.size)).contentHashCode().toString() }
        override fun lire(fichier: File) = Lecture(etiquettes, pochette = false, image = film, vraie, fichier.extension == vraie)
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

    @Test fun `les corrections non cochées restent proposées après l'application des sûres`() {
        val correction = Changement(Champ.TITRE, "vieux", "neuf")
        val p = proposition().let { it.copy(changements = it.changements + correction) }.also(propositions::noter)
        retouches().appliquer(p, garderReste = true)
        assertEquals(listOf(correction), propositions.enAttente().single().changements)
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
        assertContains(assertFailsWith<RetoucheRefusee> { retouches().appliquer(proposition()) }.message!!, "répare")
        assertContentEquals(original, morceau.readBytes())
    }

    @Test fun `réparer change l'extension, garde la proposition et s'annule`() {
        vraie = "m4a"; propositions.noter(proposition().copy(cible = "m4a"))
        File(musique, "a.lrc").writeText("paroles")
        retouches().reparer(morceau)
        val m4a = File(musique, "a.m4a")
        assertFalse(morceau.exists()); assertTrue(m4a.exists())
        assertEquals(m4a, propositions.enAttente().single().fichier); assertNull(propositions[m4a]!!.cible)
        retouches().appliquer(propositions.enAttente().single())
        val t = retouches(); t.annulables().forEach(t::annuler)
        assertFalse(m4a.exists()); assertContentEquals(original, morceau.readBytes()); assertEquals("m4a", propositions[morceau]!!.cible)
        assertEquals("paroles", File(musique, "a.lrc").readText())
    }

    @Test fun `une vidéo n'est perdue qu'avec accord, un voisin n'est pas écrasé`() {
        vraie = "m4a"; film = true; File(musique, "a.m4a").writeText("autre")
        assertFailsWith<RetoucheRefusee> { retouches().reparer(morceau) }
        assertEquals("a (2).m4a", retouches().reparer(morceau, abandonnerImage = true).vers.name)
        assertEquals("autre", File(musique, "a.m4a").readText())
    }

    @Test fun `un morceau rangé ailleurs reste acquis, et revient à sa place`() {
        val f = File(musique, "vrac/b.mp3").apply { parentFile.mkdirs(); writeBytes(original) }
        Journal(File(donnees, "journal.jsonl")).noter(Avancement("v", Etat.ACQUIS, f.path))
        val vers = File(musique, "Artiste/Album/04 Titre.mp3")
        retouches().deplacer(f, vers)
        assertFalse(f.parentFile.exists(), "le dossier vidé disparaît")
        assertEquals(vers.path, Journal(File(donnees, "journal.jsonl"))["v"]!!.fichier)
        retouches().let { it.annuler(it.annulables().single()) }
        assertContentEquals(original, f.readBytes()); assertFalse(File(musique, "Artiste").exists())
        assertEquals(f.path, Journal(File(donnees, "journal.jsonl"))["v"]!!.fichier)
    }

    @Test fun `les droits du fichier suivent un déplacement et son annulation`() {
        fun droits(f: File) = java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(f.toPath()))
        java.nio.file.Files.setPosixFilePermissions(morceau.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        val vers = File(musique, "x/c.mp3"); val r = retouches().deplacer(morceau, vers)
        assertEquals("rw-------", droits(vers)); retouches().annuler(r); assertEquals("rw-------", droits(morceau))
    }

    @Test fun `seules des étiquettes fiables décident d'une place`() {
        etiquettes = mapOf(Champ.TITRE to "Titre", Champ.ARTISTE to "Une chaîne")
        assertNull(retouches().placeIdeale(morceau), "jamais confirmé")
        propositions.noter(proposition().copy(changements = listOf(Changement(Champ.ARTISTE, "Une chaîne", "Artiste"))))
        assertNull(retouches().placeIdeale(morceau), "à trancher d'abord")
        retouches().classer(morceau)
        assertEquals("Une chaîne/Titre.mp3", retouches().placeIdeale(morceau)!!.relativeTo(musique).path)
    }

    @Test fun `une coupure avant d'effacer l'ancien nom ne laisse pas deux copies`() {
        val vers = File(musique, "c.mp3"); retouches().deplacer(morceau, vers)
        val journal = File(donnees, "retouches.jsonl"); journal.writeText(journal.readLines().first() + "\n")
        morceau.writeBytes(original)
        assertEquals(1, retouches().annulables().size); assertFalse(morceau.exists()); assertTrue(vers.exists())
    }

    @Test fun `un doublon supprimé revient à l'octet près, l'autre exemplaire prend sa place dans le journal`() {
        val garde = File(musique, "x/b.mp3").apply { parentFile.mkdirs(); writeText("autre") }
        val double = File(musique, "y/a.mp3").apply { parentFile.mkdirs(); writeBytes(original); setLastModified(1_500_000_000_000) }
        Journal(File(donnees, "journal.jsonl")).noter(Avancement("v", Etat.ACQUIS, double.path))
        assertFailsWith<RetoucheRefusee> { retouches().supprimer(double, double) }
        retouches().supprimer(double, garde)
        assertFalse(double.parentFile.exists()); assertEquals(garde.path, Journal(File(donnees, "journal.jsonl"))["v"]!!.fichier)
        val r = retouches().annulables().single(); assertTrue(r.suppression)
        double.parentFile.mkdirs(); double.writeText("nouveau"); assertFailsWith<RetoucheRefusee> { retouches().annuler(r) }; double.delete()
        retouches().annuler(r)
        assertContentEquals(original, double.readBytes()); assertEquals(1_500_000_000_000, double.lastModified()); assertEquals(emptyList(), sauvegardes())
    }

    @Test fun `une suppression coupée est comprise au lancement suivant`() {
        val garde = File(musique, "b.mp3").apply { writeText("autre") }
        retouches().supprimer(morceau, garde)
        val journal = File(donnees, "retouches.jsonl"); val prevue = journal.readLines().first() + "\n"
        journal.writeText(prevue); assertEquals(1, retouches().annulables().size)
        journal.writeText(prevue); morceau.writeBytes(original); assertEquals(0, retouches().annulables().size); assertTrue(morceau.exists())
    }

    @Test fun `un format sans étiquettes est refusé`() {
        vraie = null
        val f = File(musique, "b.webm").apply { writeText("x") }
        assertFailsWith<RetoucheRefusee> { retouches().appliquer(proposition(f)) }
    }
}
