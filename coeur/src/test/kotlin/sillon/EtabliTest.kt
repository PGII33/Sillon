package sillon

import java.io.File
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class EtabliTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    private val espace = Espace(File(racine, "config"), File(racine, "donnees"), musique)
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    /** Faux format : le contenu est « vraie extension|image ? », suivi des étiquettes ajoutées. */
    private var lent = false
    private val audio = object : OutilsAudio {
        override fun ecouter(fichier: File): Ecoute { if (lent) Thread.sleep(100); return Ecoute(200.0, null) }
        override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = error("inutile ici")
        override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) =
            destination.writeText(source.readText() + tags.map { "\n${it.key}=${it.value}" }.joinToString(""))
        override fun sceau(fichier: File) = fichier.readLines().first()
        override fun lire(fichier: File): Lecture {
            val lignes = fichier.readLines(); val (vraie, image) = lignes.first().split('|')
            return Lecture(lignes.drop(1).associate { l -> l.split('=').let { Champ.valueOf(it[0]) to it[1] } }, false, image == "film", vraie, fichier.extension == vraie)
        }
    }
    private val changes = ArrayList<String>()
    private val etabli = Etabli(espace, object : Outils {
        override val telechargeur get() = error("inutile ici")
        override val audio = this@EtabliTest.audio
        override fun change(fichier: File) { changes += fichier.name }
    }, { ChercheurDeFiches { v, _ -> Trouvaille(Fiche("Titre ${v.titre.last()}", "Artiste", "Artiste", "Album", 2020), sure = !v.titre.contains("doute")) } })
    private val s get() = etabli.suivi.value
    private fun morceau(nom: String, contenu: String = "mp3|") = File(musique, nom).apply { parentFile.mkdirs(); writeText(contenu) }

    @Test fun `scanner, appliquer les sûres, trancher, ranger puis tout annuler`() {
        val fichiers = listOf(morceau("a.mp3"), morceau("b.mp3", "mp3|\nARTISTE=Autre"), morceau("doute c.mp3"), morceau("d.mp3", "m4a|"))
        val avant = fichiers.associateWith { it.readText() }
        etabli.scanner()
        assertEquals("4 morceaux scannés", s.bilan)
        assertEquals(4, s.propositions.size); assertEquals(listOf("a.mp3", "b.mp3"), s.pretes.map { it.fichier.name }); assertEquals("d.mp3", s.aReparer.single().fichier.name)

        etabli.appliquerSures()
        assertEquals("2 morceaux complétés", s.bilan); assertEquals(emptyList(), s.remarques)
        assertEquals(setOf("b.mp3", "doute c.mp3", "d.mp3"), s.propositions.map { it.fichier.name }.toSet(), "une correction attend un avis")

        s.propositions.single { it.fichier.name == "doute c.mp3" }.let { etabli.trancher(it, it.changements) }
        s.propositions.single { it.fichier.name == "b.mp3" }.let { etabli.trancher(it, emptyList()) }
        etabli.reparer()
        assertEquals(listOf("d.m4a"), s.propositions.map { it.fichier.name }); assertTrue("d.mp3" in changes && "d.m4a" in changes)

        etabli.chercherRangements()
        assertEquals(setOf("a.mp3", "b.mp3", "doute c.mp3"), s.rangements!!.map { it.fichier.name }.toSet())
        etabli.ranger(s.rangements!!)
        assertEquals(emptyList(), s.rangements); assertTrue(File(musique, "Artiste/Album/Titre a.mp3").exists())

        etabli.annuler(s.retouches)
        assertEquals("7 modifications annulées", s.bilan)
        assertEquals(avant, musique.walk().filter { it.isFile }.associateWith { it.readText() })
        assertEquals(emptyList(), s.pretes)
        etabli.scanner(); assertEquals(1, s.pretes.count { it.fichier.name == "a.mp3" }, "un nouveau scan repropose ce qui a été annulé")
    }

    @Test fun `tout accepter écrit aussi le douteux et les corrections, et s'annule`() {
        val fichiers = listOf(morceau("a.mp3"), morceau("b.mp3", "mp3|\nARTISTE=Autre"), morceau("doute c.mp3"), morceau("d.mp3", "m4a|"))
        val avant = fichiers.associateWith { it.readText() }
        etabli.scanner(); etabli.toutAppliquer()
        assertEquals("3 morceaux modifiés", s.bilan); assertEquals(emptyList(), s.remarques)
        assertEquals(listOf("d.mp3"), s.propositions.map { it.fichier.name }, "à réparer d'abord")
        assertTrue(File(musique, "b.mp3").readText().endsWith("ANNEE=2020") && "ARTISTE=Artiste" in File(musique, "b.mp3").readText())
        etabli.annuler(s.retouches)
        assertEquals(avant, fichiers.associateWith { it.readText() })
    }

    @Test fun `une vidéo n'est perdue qu'après accord`() {
        morceau("a.mp3", "m4a|film"); morceau("b.mp3", "m4a|"); etabli.scanner()
        etabli.reparer(); assertEquals(listOf("a.mp3"), s.avecVideo.map { it.name }); assertTrue(File(musique, "b.m4a").exists())
        etabli.reparer(abandonnerVideo = true); assertTrue(File(musique, "a.m4a").exists()); assertEquals(emptyList(), s.avecVideo)
    }

    @Test fun `un doublon se supprime ou s'ignore, un exemplaire de plus est signalé`() {
        morceau("X/a.mp3"); morceau("Y/a.mp3"); etabli.scanner()
        val groupe = s.doublons.single()
        etabli.ignorerDoublon(groupe, true); assertEquals(emptyList(), s.doublons); assertEquals(listOf(groupe), s.doublonsIgnores)
        etabli.relire(); assertEquals(emptyList(), s.doublons); assertTrue(groupe in DoublonsIgnores(espace.donnees), "retenu d'une fois sur l'autre")
        morceau("Z/a.mp3"); etabli.scanner(); assertEquals(3, s.doublons.single().size)
        etabli.ignorerDoublon(s.doublons.single(), true); etabli.ignorerDoublon(s.doublonsIgnores.single(), false); assertEquals(3, s.doublons.single().size)
        etabli.supprimerDoublon(File(musique, "X/a.mp3")); etabli.supprimerDoublon(File(musique, "Y/a.mp3"))
        assertEquals(emptyList(), s.doublons); assertNotNull(s.bilan)
        etabli.supprimerDoublon(File(musique, "Z/a.mp3")); assertTrue(File(musique, "Z/a.mp3").exists(), "jamais le dernier"); assertEquals(1, s.remarques.size)
        etabli.annuler(s.retouches); assertEquals(3, s.doublons.single().size)
    }

    @Test fun `les paroles calées du fichier voisin passent avant celles qui ne le sont pas`() {
        val f = morceau("a.mp3", "mp3|\nPAROLES=simples"); assertEquals(false, etabli.paroles(f)!!.calees)
        morceau("a.lrc", "[00:01.00]calées"); assertEquals("calées", etabli.paroles(f)!!.lignes.single().texte)
        assertNull(etabli.paroles(morceau("b.mp3")))
    }

    @Test fun `un dossier ignoré disparaît des résultats`() {
        morceau("a.mp3"); morceau("PGII/b.mp3"); etabli.scanner(); assertEquals(2, s.connus)
        espace.exclusions = listOf("PGII"); etabli.relire()
        assertEquals(listOf("a.mp3"), s.propositions.map { it.fichier.name })
    }

    @Test fun `un scan arrêté garde ce qui est fait`() {
        repeat(20) { morceau("$it.mp3") }; lent = true
        val fil = thread { etabli.scanner() }
        while (s.fait < 3) Thread.sleep(5)
        etabli.arreter(); fil.join(5_000)
        assertNull(s.travail); assertNull(s.erreur); assertTrue(s.connus in 3..19, "${s.connus}")
    }
}
