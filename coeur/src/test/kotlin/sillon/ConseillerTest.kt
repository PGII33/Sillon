package sillon

import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** Des conseils jusqu'aux morceaux, avec de faux YouTube, Deezer, yt-dlp et ffmpeg. */
class ConseillerTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    private val espace = Espace(File(racine, "config"), File(racine, "donnees"), musique)
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private var aimees = listOf<Video>()
    private var lecturesAimees = 0
    private val youtube = object : PlaylistsYoutube {
        override fun miennes() = error("inutile ici")
        override fun aimees() = this@ConseillerTest.aimees.also { lecturesAimees++ }
        override fun entrees(playlist: String) = error("aucune playlist ne doit être lue")
        override fun details(videos: List<String>) = error("inutile ici")
        override fun retirer(entree: String) = error("rien ne doit être retiré")
        override fun ajouter(playlist: String, video: String) = error("rien ne doit être ajouté")
    }

    private var bloquer = false
    private val surYoutube = ArrayList<Video>()
    private val telecharges = ConcurrentLinkedQueue<String>()
    private val lus = ConcurrentLinkedQueue<String>()
    private val outils = object : Outils {
        override val telechargeur = object : Telechargeur {
            override fun chercher(requete: String) = surYoutube
            override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) = videos.forEach { id ->
                if (bloquer) suivreProcessus(ProcessBuilder("sleep", "60").start()) {}
                telecharges += id
                suivi(id, Telechargement.Recu(File(dossier, "$id.opus").apply { writeText("${(aimees + surYoutube).first { it.id == id }.duree}") }))
            }
        }
        /** Le faux morceau contient ses étiquettes, une par ligne. */
        override val audio = object : OutilsAudio {
            override fun ecouter(fichier: File) = Ecoute(fichier.readText().toDouble(), null)
            override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
            override fun sceau(fichier: File) = error("inutile ici")
            override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = destination.writeText(fiche.tags().entries.joinToString("\n") { "${it.key}=${it.value}" })
            override fun lire(fichier: File): Lecture? {
                lus += fichier.name
                val tags = fichier.readLines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
                if (tags.isEmpty()) return null
                return Lecture(Champ.entries.mapNotNull { c -> tags[c.cle]?.let { c to it } }.toMap(), false, false, duree = 200.0, video = tags["comment"]?.substringAfterLast('/'))
            }
        }
    }

    private val discovery = AlbumConnu("1", "Discovery", "Daft Punk", 2001, "Electro")
    private val pistes = listOf("One More Time", "Aerodynamic", "Digital Love").mapIndexed { i, t -> Conseil(t, "Daft Punk", 300 + i, album = discovery, piste = i + 1) }
    private var panne = false
    private val albums = object : ChercheurDAlbums {
        override fun album(artiste: String, titre: String) = if (panne) throw ServiceIndisponible("Deezer ne répond pas") else (discovery to pistes).takeIf { titre == "Discovery" }
        override fun fiche(piste: Conseil) = Fiche(piste.titre, piste.artiste, discovery.artiste, discovery.titre, discovery.annee, piste.piste)
    }

    private val catalogue = Catalogue(espace, outils)
    private fun conseiller() = Conseiller(espace, outils, catalogue, { youtube }, { albums }, { ChercheurDeFiches { _, _ -> null } }, attenteVerrouMs = 20)

    private fun morceau(chemin: String, titre: String, artiste: String, album: String? = null) = File(musique, chemin).apply {
        parentFile.mkdirs(); writeText("title=$titre\nartist=$artiste" + album?.let { "\nalbum=$it" }.orEmpty())
    }
    private fun fichiers() = musique.walk().filter { it.isFile }.map { it.relativeTo(musique).path }.sorted().toList()
    private fun Conseiller.obtenir(vararg c: Conseil) { demander(c.toList()); telecharger() }

    @Test fun `une vidéo aimée déjà dans la bibliothèque n'est pas proposée`() {
        morceau("x.mp3", "Lisztomania", "Phoenix"); morceau("y.mp3", "Reprise", "Autre")
        File(musique, "z.mp3").writeText("title=Renommé\nartist=Quelqu'un\ncomment=https://youtu.be/v3")
        aimees = listOf(
            Video("v1", "Phoenix - Lisztomania (Official Video)", "wearephoenix", 250), Video("v2", "Lisztomania (Classixx Remix)", "Phoenix - Topic", 300),
            Video("v3", "Tout autre titre", "Chaîne", 200), Video("v4", "Genesis", "Justice - Topic", 230), Video("v5", "Justice - Genesis (Official Audio)", "Justice", 235),
        )
        val c = conseiller(); c.chercher()
        assertEquals(listOf("v2", "v4"), c.suivi.value.aimeesProposees.map { it.video!!.id }, "un remix est un autre morceau, deux vidéos du même n'en font qu'un")
    }

    @Test fun `ignorer et plus tard survivent au redémarrage, et s'annulent`() {
        aimees = listOf(Video("a", "A - Un", "A", 200), Video("b", "A - Deux", "A", 200), Video("c", "A - Trois", "A", 200))
        conseiller().apply { chercher(); val (a, b) = suivi.value.aimeesProposees; decider(a, Choix.IGNORE); decider(b, Choix.PLUS_TARD) }
        // La même musique, aimée sous une autre vidéo, reste ignorée.
        aimees = aimees + Video("a2", "A - Un (Lyrics)", "A", 201)
        val c = conseiller(); c.chercher()
        assertEquals(listOf("Trois"), c.suivi.value.aimeesProposees.map { it.titre })
        // Même sans réseau, elles gardent de quoi être montrées et téléchargées.
        assertEquals(aimees[0], c.suivi.value.ranges(Choix.IGNORE).single().video)
        c.decider(c.suivi.value.ranges(Choix.IGNORE).single(), null)
        assertEquals(listOf("Un", "Trois"), c.suivi.value.aimeesProposees.map { it.titre })
        assertEquals(listOf("Deux"), conseiller().apply { relireDecisions() }.suivi.value.ranges(Choix.PLUS_TARD).map { it.titre })
    }

    @Test fun `télécharger une vidéo aimée la range et la sort de Plus tard`() {
        aimees = listOf(Video("a", "Artiste - Un", "A", 200))
        val c = conseiller(); c.chercher()
        val un = c.suivi.value.aimeesProposees.single()
        c.decider(un, Choix.PLUS_TARD); c.obtenir(un)
        val s = c.suivi.value
        assertEquals(listOf("Artiste/Un.opus"), fichiers())
        assertEquals(File(musique, "Artiste/Un.opus"), s.acquis[un.cle])
        assertEquals(emptyList(), s.ranges(Choix.PLUS_TARD)); assertEquals(emptySet(), s.enCours); assertEquals(0, s.total)
        c.chercher()
        assertEquals(emptyList(), c.suivi.value.aimees); assertEquals(1, lecturesAimees, "relire YouTube à chaque fois coûterait du quota")
        val passage = espace.recoltes().single()
        assertTrue(passage.choisie); assertEquals(1, passage.sorts.size)
    }

    @Test fun `un album entamé propose ses pistes manquantes, une ou toutes`() {
        morceau("d.mp3", "One More Time (Remastered)", "Daft Punk", "Discovery"); morceau("e.mp3", "Autre", "Autre", "Inconnu")
        surYoutube += listOf(Video("faux", "Aerodynamic (Live)", "Daft Punk", 301), Video("clip", "Daft Punk - Aerodynamic (Official Video)", "Daft Punk", 340),
            Video("copie", "Daft Punk - Aerodynamic", "Fan", 301), Video("aero", "Aerodynamic", "Daft Punk - Topic", 302), Video("love", "Digital Love", "Daft Punk - Topic", 302))
        val c = conseiller(); c.chercher()
        val album = c.suivi.value.albumsProposes.single()
        assertEquals(listOf("Aerodynamic", "Digital Love"), album.manquantes.map { it.titre })
        c.obtenir(album.manquantes.first())
        assertEquals(listOf("aero"), telecharges.toList(), "même version, même durée, chaîne de l'artiste")
        c.decider(album.conseil, Choix.PLUS_TARD)
        c.obtenir(album.conseil)
        assertEquals(listOf("Daft Punk/Discovery/02 Aerodynamic.opus", "Daft Punk/Discovery/03 Digital Love.opus", "d.mp3", "e.mp3"), fichiers())
        assertEquals(listOf("aero", "love"), telecharges.toList(), "ce qui est acquis n'est pas repris")
        c.chercher()
        assertEquals(emptyList(), c.suivi.value.albums); assertEquals(emptyMap(), c.suivi.value.decisions)
    }

    @Test fun `une piste introuvable garde sa raison sans arrêter les autres`() {
        morceau("d.mp3", "One More Time", "Daft Punk", "Discovery"); surYoutube += Video("love", "Digital Love", "Daft Punk - Topic", 302)
        val c = conseiller(); c.chercher()
        c.obtenir(c.suivi.value.albumsProposes.single().conseil)
        assertEquals(mapOf(pistes[1].cle to "Introuvable sur YouTube"), c.suivi.value.echecs)
        assertEquals(setOf(pistes[2].cle), c.suivi.value.acquis.keys)
    }

    @Test fun `une panne de Deezer laisse les vidéos aimées`() {
        morceau("d.mp3", "One More Time", "Daft Punk", "Discovery"); panne = true; aimees = listOf(Video("a", "A - Un", "A", 200))
        val c = conseiller(); c.chercher()
        assertEquals("Deezer ne répond pas", c.suivi.value.erreurAlbums); assertEquals(1, c.suivi.value.aimeesProposees.size)
        panne = false; c.chercher()
        assertNull(c.suivi.value.erreurAlbums); assertEquals(1, c.suivi.value.albumsProposes.size)
    }

    @Test fun `un téléchargement attend la fin de la récolte, et s'arrête sur demande`() {
        aimees = listOf(Video("a", "Artiste - Un", "A", 200))
        val c = conseiller(); c.chercher(); c.demander(c.suivi.value.aimeesProposees)
        fun attendre(quoi: () -> Boolean) { val limite = System.currentTimeMillis() + 10_000; while (!quoi()) { check(System.currentTimeMillis() < limite) { "${c.suivi.value}" }; Thread.sleep(5) } }
        val fil = avecVerrou(espace.donnees) {
            thread { c.telecharger() }.also { attendre { c.suivi.value.etape?.startsWith("En attente") == true }; bloquer = true }
        }
        attendre { c.suivi.value.etape?.startsWith("En attente") == true && File(espace.donnees, "attente").exists() }
        Thread.sleep(200); c.arreter(); fil.join(5_000)
        assertFalse(fil.isAlive); assertEquals(emptySet(), c.suivi.value.enCours); assertEquals(emptyMap(), c.suivi.value.echecs)
        bloquer = false; c.obtenir(c.suivi.value.aimeesProposees.single())
        assertEquals(1, c.suivi.value.acquis.size)
    }

    @Test fun `le catalogue ne relit que ce qui a changé, et suit les noms sans étiquettes`() {
        morceau("B/Album/02 Deux.mp3", "Deux", "B", "Album"); val illisible = File(musique, "Éric - Truc.mp3").apply { writeText("rien") }
        catalogue.relire()
        assertEquals(listOf("Deux", "Truc"), catalogue.suivi.value.morceaux.map { it.titre }); assertEquals("Éric", catalogue.suivi.value.morceaux.last().artiste)
        assertEquals(listOf(illisible), catalogue.suivi.value.morceaux.chercher("eric TRUC").map { it.fichier })
        lus.clear(); val suivant = Catalogue(espace, outils)
        suivant.relire(); assertEquals(emptyList(), lus.toList()); assertEquals(catalogue.suivi.value.morceaux, suivant.suivi.value.morceaux)
        morceau("B/Album/02 Deux.mp3", "Deux bis", "B", "Album"); suivant.relire()
        assertEquals(listOf("02 Deux.mp3"), lus.toList()); assertEquals("Deux bis", suivant.suivi.value.morceaux.first().titre)
    }
}
