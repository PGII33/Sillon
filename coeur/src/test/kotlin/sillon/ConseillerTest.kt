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
            override fun adresse(video: String) = if (video == "privee") throw SonIndisponible("Vidéo privée") else "https://exemple/$video"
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
    private val inedit = Conseil("Musique", "Daft Punk", 400, album = AlbumConnu("9", "Musique", "Daft Punk", 2006, type = TypeDeSortie.SINGLE), piste = 1)
    private val albums = object : ChercheurDAlbums {
        override fun album(artiste: String, titre: String) = if (panne) throw ServiceIndisponible("Deezer ne répond pas") else (discovery to pistes).takeIf { titre == "Discovery" }
        override fun chercher(texte: String) = if (panne) throw ServiceIndisponible("Deezer ne répond pas") else pistes.filter { mots(texte) in mots(it.titre) }
        override fun chercherAlbums(texte: String) = if (panne) throw ServiceIndisponible("Deezer ne répond pas") else listOf(discovery).filter { mots(texte) in mots(it.titre) }
        override fun pistes(album: AlbumConnu) = when (album.id) { "1" -> discovery to pistes; "8" -> album to listOf(pistes[2].copy(album = album)); "9" -> inedit.album!! to listOf(inedit); else -> null }
        override fun sorties(artiste: String) = listOf(discovery, AlbumConnu("8", "Digital Love", "Daft Punk", 2001, type = TypeDeSortie.SINGLE), inedit.album!!).takeIf { artiste == "Daft Punk" }
        override fun paroles(c: Conseil) = "[00:01.00] la".takeIf { c.titre == "Aerodynamic" }
        override fun fiche(piste: Conseil) = Fiche(piste.titre, piste.artiste, discovery.artiste, discovery.titre, discovery.annee, piste.piste)
    }

    private val catalogue = Catalogue(espace, outils)
    private fun conseiller() = Conseiller(espace, outils, catalogue, { youtube }, { albums }, { ChercheurDeFiches { _, _ -> null } }, attenteVerrouMs = 20)

    private fun morceau(chemin: String, titre: String, artiste: String, album: String? = null) = File(musique, chemin).apply {
        parentFile.mkdirs(); writeText("title=$titre\nartist=$artiste" + album?.let { "\nalbum=$it" }.orEmpty())
    }
    private fun fichiers() = musique.walk().filter { it.isFile }.map { it.relativeTo(musique).path }.sorted().toList()
    private fun presence(vararg pistes: Conseil): List<File?> { catalogue.relire(); val p = Presence(catalogue.suivi.value.morceaux, musique); return pistes.map(p::de) }

    @Test fun `« et » vaut « & », et les crochets ne gênent pas la recherche`() {
        fun piste(titre: String, duree: Int) = Conseil(titre, "Bigflo & Oli", duree, album = discovery)
        val herite = Video("h", "Héritage", "Bigflo et Oli", 243); val rap = Video("r", "C'est pas du rap...", "Bigflo et Oli", 254)
        val videos = listOf(Video("x", "L'Héritage de Bigflo et Oli en live", "Paradox", 243), herite, rap)
        assertEquals(herite, meilleureVideo(piste("Héritage (Bonus)", 243), videos)); assertEquals(rap, meilleureVideo(piste("C'est pas du rap...", 253), videos))
        assertEquals("Héritage", titreAChercher("Héritage (Bonus)")); assertEquals("Titre (X Remix)", titreAChercher("Titre (X Remix)"))
        assertEquals(piste("Héritage", 1).cle, Conseil("Héritage", "Bigflo et Oli").cle)
    }

    @Test fun `un morceau mal étiqueté est reconnu à son nom de fichier ou à son album, pas une autre version`() {
        val nom = morceau("Bigflo & Oli/La cour des grands/BigFlo & Oli - C'est pas du rap....mp3", "Bigflo & Oli \" C'est pas du rap...\" - 08/06/2015", "C à vous")
        morceau("Bigflo & Oli/Le trac/BigFlo & Oli - Gangsta.mp3", "Gangsta (Live From Spotify)", "Bigflo & Oli")
        val invite = morceau("z.mp3", "Digital Love", "DJ Falcon", "Discovery")
        val absente = Conseil("Digital Love", "Autre", 200, album = discovery.copy(titre = "Ailleurs"))
        assertEquals(listOf(nom, null, invite, null), presence(Conseil("C'est pas du rap...", "Bigflo & Oli", album = discovery), Conseil("Gangsta", "Bigflo & Oli"), pistes[2], absente))
    }

    @Test fun `un essai préparé à l'avance ne cherche plus sa vidéo`() {
        surYoutube += Video("v", "One More Time", "Daft Punk - Topic", 300)
        val c = conseiller()
        c.preparerEssais(listOf(pistes[0]))
        surYoutube.clear()
        assertEquals("https://exemple/v", c.essayer(pistes[0])!!.adresse)
        assertTrue(telecharges.isEmpty()); assertEquals(emptyList<String>(), fichiers())
    }

    @Test fun `un essai s'écoute sans rien ajouter à la bibliothèque`() {
        val video = Video("a", "Artiste - Un", "A", 200); aimees = listOf(video)
        val c = conseiller(); c.chercher(); val un = c.suivi.value.aimeesProposees.single()
        val m = c.essayer(un)!!
        assertEquals("https://exemple/a", m.adresse); assertEquals(un, m.conseil); assertNull(c.suivi.value.essai)
        assertEquals(emptyList(), fichiers()); assertEquals(0, telecharges.size, "rien n'est enregistré")
        val privee = Conseil.de(Video("privee", "A - B", "A", 200)); assertNull(c.essayer(privee)); assertEquals("Vidéo privée", c.suivi.value.echecs[privee.cle])
        assertNull(c.essayer(pistes[0])); assertEquals("Introuvable sur YouTube", c.suivi.value.echecs[pistes[0].cle])
        c.obtenir(un); assertEquals(listOf("Artiste/Un.opus"), fichiers())
    }

    @Test fun `une recherche par nom donne Deezer puis YouTube, sans doublon ni oubli de ce qui est déjà là`() {
        val la = morceau("d.mp3", "Digital Love", "Daft Punk"); catalogue.relire()
        surYoutube += listOf(Video("love", "Daft Punk - Digital Love (Official Video)", "Daft Punk", 302), Video("rmx", "Digital Love (Boris Remix)", "Boris", 400))
        val c = conseiller(); c.chercherMusique(" digital love ")
        val t = c.suivi.value.trouvailles!!
        assertEquals("digital love", t.texte); assertFalse(t.enCours); assertEquals(emptyList(), t.erreurs)
        assertEquals(listOf(PisteDAlbum(pistes[2], la)), t.morceaux); assertEquals(listOf("rmx"), t.videos.map { it.conseil.video!!.id })
        c.obtenir(t.videos.single().conseil); assertEquals(listOf("rmx"), telecharges.toList())
        c.chercher(); assertNotNull(c.suivi.value.trouvailles!!.videos.single().present, "une fois rangé, il est reconnu")
        panne = true; c.chercherMusique("love")
        assertEquals(2, c.suivi.value.trouvailles!!.videos.size, "YouTube suffit"); assertEquals(1, c.suivi.value.trouvailles!!.erreurs.size)
        c.oublierRecherche(); assertNull(c.suivi.value.trouvailles)
    }

    @Test fun `un album trouvé par son nom se télécharge en entier`() {
        morceau("d.mp3", "One More Time", "Daft Punk"); catalogue.relire()
        surYoutube += listOf(Video("aero", "Aerodynamic", "Daft Punk - Topic", 301), Video("love", "Digital Love", "Daft Punk - Topic", 302))
        val c = conseiller(); c.chercherMusique("discovery")
        val album = c.suivi.value.trouvailles!!.albums.single()
        assertTrue(album.entier); assertNull(c.suivi.value.album(album.cle), "ses pistes ne se cherchent que sur demande")
        assertTrue(c.charger(album)); assertEquals(2, c.suivi.value.album(album.cle)!!.manquantes.size); assertEquals(emptySet(), c.suivi.value.charges)
        c.obtenir(album)
        assertEquals(listOf("Daft Punk/Discovery/02 Aerodynamic.opus", "Daft Punk/Discovery/03 Digital Love.opus", "d.mp3"), fichiers())
        c.chercher(); assertEquals(emptyList(), c.suivi.value.album(album.cle)!!.manquantes)
        assertFalse(c.charger(Conseil.de(AlbumConnu("0", "Effacé", "X"))))
    }

    @Test fun `un artiste montre ses singles inédits, pas ceux d'un album`() {
        morceau("d.mp3", "One More Time", "Daft Punk", "Discovery"); catalogue.relire()
        val c = conseiller(); c.ouvrirArtiste("Daft Punk")
        val a = c.suivi.value.artiste!!
        assertFalse(a.enCours); assertNull(a.erreur); assertEquals(listOf("Discovery", "Musique"), a.sorties.map { it.album.titre })
        assertEquals(listOf("Aerodynamic", "Digital Love", "Musique"), a.manquantes.map { it.titre })
        surYoutube += Video("musique", "Musique", "Daft Punk - Topic", 400); c.obtenir(a.sorties[1].conseil)
        assertEquals(listOf("musique"), telecharges.toList())
        c.decider(a.sorties[1].conseil, Choix.PLUS_TARD)
        assertEquals(a.sorties[1].conseil, conseiller().apply { relireDecisions() }.suivi.value.ranges(Choix.PLUS_TARD).single(), "un single reste un single")
        c.ouvrirArtiste("Personne"); assertNotNull(c.suivi.value.artiste!!.erreur)
    }

    @Test fun `les albums se trient, le plus complet d'abord`() {
        fun album(nom: String, la: Int, total: Int, annee: Int) = AlbumConnu(nom, nom, nom, annee).let { a -> AlbumConseille(Conseil.de(a), List(total) { PisteDAlbum(pistes[0], if (it < la) musique else null) }) }
        val tous = listOf(album("a", 1, 2, 2020), album("b", 9, 12, 2010), album("c", 1, 12, 2022))
        fun ordre(t: TriDAlbums) = tous.trier(t).joinToString("") { it.album.titre }
        assertEquals("bac", ordre(TriDAlbums.COMPLETS)); assertEquals("abc", ordre(TriDAlbums.MANQUES)); assertEquals("abc", ordre(TriDAlbums.ARTISTE)); assertEquals("cab", ordre(TriDAlbums.RECENTS))
    }

    @Test fun `un essai a ses paroles`() {
        val c = conseiller(); assertTrue(c.paroles(pistes[1])!!.calees); assertNull(c.paroles(pistes[0]))
    }

    @Test fun `la bibliothèque se parcourt par artiste, album et genre`() {
        morceau("a.mp3", "Un", "Air feat. X", "Moon"); morceau("b.mp3", "Deux", "AIR", "Moon"); morceau("c.mp3", "Trois", "Bigflo et Oli").appendText("\ngenre=Rap; Pop")
        morceau("d.mp3", "Quatre", "Bigflo & Oli", "Moon").appendText("\ngenre=pop")
        catalogue.relire(); val tous = catalogue.suivi.value.morceaux
        assertEquals(listOf(2, 2), tous.grouper(Classement.ARTISTE).map { it.morceaux.size })
        assertEquals(listOf(2, 1), tous.grouper(Classement.ALBUM).map { it.morceaux.size }.sortedDescending(), "deux albums du même nom ne se mêlent pas")
        assertEquals(mapOf("pop" to 2, "rap" to 1), tous.grouper(Classement.GENRE).associate { it.cle to it.morceaux.size })
    }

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
