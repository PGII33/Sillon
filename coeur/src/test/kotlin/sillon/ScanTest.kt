package sillon

import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class ScanTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    private val donnees = File(racine, "donnees")
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private val lectures = HashMap<String, Lecture>()
    private val audio = object : OutilsAudio {
        override fun ecouter(fichier: File) = if (fichier.readText() == "abîmé") null else Ecoute(200.4, "AQ")
        override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
        override fun sceau(fichier: File) = error("inutile ici")
        override fun lire(fichier: File) = lectures[fichier.name] ?: Lecture(emptyMap(), pochette = false, image = false)
        override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = error("un scan n'écrit jamais")
    }
    private val cherches = ConcurrentLinkedQueue<Video>()
    private var trouver: (Video) -> Trouvaille? = { Trouvaille(Fiche("Titre", "Artiste", "Artiste", "Album", 2020, 4), sure = true) }

    private fun morceau(chemin: String, contenu: String = "son") = File(musique, chemin).apply { parentFile.mkdirs(); writeText(contenu) }
    private fun scanner(exclusions: List<String> = emptyList()): Pair<BilanScan, List<Proposition>> {
        val propositions = Propositions(donnees)
        val bilan = Scan(Bibliotheque(musique), exclusions, audio, { v, _ -> cherches += v; trouver(v) }, propositions).lancer { _, _, _ -> }
        return bilan to Propositions(donnees).enAttente()
    }

    @Test fun `un vide est coché, une correction jamais, un détail est ignoré`() {
        morceau("a.mp3")
        lectures["a.mp3"] = Lecture(mapOf(Champ.TITRE to "TITRE", Champ.ARTISTE to "Autre", Champ.ANNEE to "2020-05-01", Champ.PISTE to "4/12", Champ.GENRE to "Rap"), false, false)
        val p = scanner().second.single()
        assertEquals(setOf(Champ.ARTISTE, Champ.ARTISTE_ALBUM, Champ.ALBUM), p.changements.map { it.champ }.toSet())
        assertEquals(setOf(Champ.ARTISTE_ALBUM, Champ.ALBUM), p.changements.filter(p::coche).map { it.champ }.toSet())
    }

    @Test fun `la piste d'un autre album n'est pas cochée`() {
        morceau("a.mp3"); lectures["a.mp3"] = Lecture(mapOf(Champ.ALBUM to "Autre album"), false, false)
        val p = scanner().second.single()
        assertEquals(setOf(Champ.TITRE, Champ.ARTISTE, Champ.ANNEE), p.changements.filter(p::coche).map { it.champ }.toSet())
    }

    @Test fun `rien n'est coché dans une proposition douteuse`() {
        morceau("a.mp3"); trouver = { Trouvaille(Fiche("T", "A"), sure = false) }
        val p = scanner().second.single()
        assertTrue(p.changements.isNotEmpty() && p.changements.none(p::coche))
    }

    @Test fun `aucun fichier ne change, même la date`() {
        val f = morceau("a.mp3"); f.setLastModified(1_000_000_000)
        trouver = { Trouvaille(Fiche("T", "A", pochette = byteArrayOf(1, 2)), true) }
        val p = scanner().second.single()
        assertEquals(listOf("a.mp3"), musique.list()!!.toList()); assertEquals("son", f.readText()); assertEquals(1_000_000_000, f.lastModified())
        assertContentEquals(byteArrayOf(1, 2), Propositions(donnees).pochette(p.changements.single { it.champ == Champ.POCHETTE }).readBytes())
    }

    @Test fun `une pochette présente n'est pas remplacée`() {
        morceau("a.mp3"); lectures["a.mp3"] = Lecture(emptyMap(), pochette = true, image = false)
        trouver = { Trouvaille(Fiche("T", "A", pochette = byteArrayOf(1)), true) }
        assertTrue(scanner().second.single().changements.none { it.champ == Champ.POCHETTE })
    }

    @Test fun `seuls les fichiers nouveaux ou modifiés sont relus`() {
        val a = morceau("a.mp3"); morceau("b.mp3")
        assertEquals(BilanScan(2, 0), scanner().first)
        assertEquals(BilanScan(0, 2), scanner().first)
        a.writeText("autre son"); morceau("c.mp3")
        assertEquals(BilanScan(2, 1), scanner().first)
    }

    @Test fun `après une panne, le fichier est repris au scan suivant`() {
        morceau("a.mp3"); trouver = { Trouvaille(null, false, panne = true) }
        scanner()
        assertEquals(1, scanner().first.lus)
    }

    @Test fun `les dossiers exclus sont ignorés`() {
        morceau("PGII/a.mp3"); morceau("PGII 2/b.mp3"); morceau("x/PGII/c.mp3")
        assertEquals(2, scanner(listOf("PGII")).first.lus)
    }

    @Test fun `l'identité vient des tags, sinon du nom et du dossier`() {
        morceau("Avicci/03 Levels.mp3"); morceau("Divers/Daft Punk - One More Time.mp3"); morceau("x.mp3"); morceau("99 Luftballons.mp3"); morceau("Nena/Album/12 Clip.mp3")
        lectures["x.mp3"] = Lecture(mapOf(Champ.TITRE to "T", Champ.ARTISTE to "A"), false, false)
        scanner()
        assertEquals(setOf("Avicci - Levels", "Daft Punk - One More Time", "A - T", "99 Luftballons", "Nena - Clip"), cherches.map { it.titre }.toSet())
        assertTrue(cherches.all { it.duree == 200 })
    }

    @Test fun `les doublons sont repérés, pas les autres versions`() {
        for ((nom, titre) in mapOf("a" to "Titre", "b" to "Titre (Official Video)", "c" to "Titre (Remix)", "d" to "Autre")) {
            morceau("$nom.mp3"); lectures["$nom.mp3"] = Lecture(mapOf(Champ.TITRE to titre, Champ.ARTISTE to "Artiste"), false, false)
        }
        trouver = { null }; scanner()
        assertEquals(listOf(setOf("a.mp3", "b.mp3")), Propositions(donnees).doublons().map { g -> g.map { it.fichier.name }.toSet() })
    }

    @Test fun `sans artiste, une correspondance douteuse suffit à repérer un doublon`() {
        for (nom in listOf("Perfect (Lyrics).mp3", "Non Trié/Perfect.mp3", "Non Trié/Perfect (Remix).mp3")) morceau(nom)
        trouver = { Trouvaille(Fiche("Perfect", "Ed Sheeran"), false) }; scanner()
        assertEquals(listOf(setOf("Perfect (Lyrics).mp3", "Perfect.mp3")), Propositions(donnees).doublons().map { g -> g.map { it.fichier.name }.toSet() })
    }

    @Test fun `un fichier abîmé est signalé sans arrêter les autres`() {
        morceau("a.mp3", "abîmé"); morceau("b.mp3")
        assertEquals(1, scanner().second.size)
        assertEquals("Fichier illisible ou abîmé", Propositions(donnees)[File(musique, "a.mp3")]!!.note)
    }

    @Test fun `un scan interrompu garde ce qui est fait`() {
        repeat(20) { morceau("$it.mp3") }
        trouver = { Thread.sleep(50); Trouvaille(Fiche("T", "A"), true) }
        val fil = thread { try { scanner() } catch (_: InterruptedException) {} }
        Thread.sleep(250); fil.interrupt(); fil.join(5_000)
        val faits = 20 - scanner().first.lus
        assertTrue(faits in 1..19, "$faits")
    }
}
