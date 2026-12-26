package sillon

import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** Seul point d'entrée des tests de récolte : le cœur, avec de faux YouTube, yt-dlp et ffmpeg. */
class RecolteTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    private val donnees = File(racine, "donnees")
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private val videos = LinkedHashMap<String, Video>()
    private val invisibles = LinkedHashSet<String>()
    private fun video(id: String, titre: String = "Artiste - $id", duree: Int = 200) { videos[id] = Video(id, titre, "Chaîne", duree) }

    private val youtube = object : PlaylistsYoutube {
        override fun miennes() = error("inutile ici")
        override fun entrees(playlist: String) = (videos.keys + invisibles).map { Entree("E$it", it, videos[it]?.titre ?: "Private video") }
        override fun details(videos: List<String>) = this@RecolteTest.videos.filterKeys { it in videos }
        override fun retirer(entree: String) = error("aucun retrait attendu")
        override fun ajouter(playlist: String, video: String) = error("inutile ici")
    }

    /** Le faux fichier contient sa durée ; [sort] décide du résultat de chaque essai. */
    private val essais = ArrayList<Pair<String, Boolean>>()
    private var sort: (id: String, complet: Boolean) -> Telechargement.Rate? = { _, _ -> null }
    private var dureeRecue: (String) -> Int = { videos.getValue(it).duree }
    private val telechargeur = object : Telechargeur {
        override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) = videos.forEach { id ->
            synchronized(essais) { essais += id to complet }
            suivi(id, sort(id, complet) ?: Telechargement.Recu(File(dossier, "$id.opus").apply { writeText("${dureeRecue(id)}") }))
        }
    }
    private val audio = object : OutilsAudio {
        override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
        override fun sceau(fichier: File) = error("inutile ici")
        override fun lire(fichier: File) = error("inutile ici")
        override fun ecouter(fichier: File) = fichier.readText().toDoubleOrNull()?.let { Ecoute(it, null) }
        override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = destination.writeText("${fiche.tags()}")
    }

    private fun recolter(options: Options = Options(), demander: (Question) -> Reponse = { error("question inattendue : $it") }) =
        Recolte(youtube, telechargeur, audio, Bibliotheque(musique), donnees, options.copy(attentesMs = listOf(0, 0), retirer = false))
            .lancer(listOf(PlaylistSource("PL", "Test")), demander) { _, _ -> }.resultats

    private fun fichiers() = musique.walk().filter { it.isFile }.map { it.relativeTo(musique).path }.sorted().toList()
    private val panne = Telechargement.Rate("réseau", definitif = false)
    private val bloquee = Telechargement.Rate("bloquée", definitif = true)

    @Test fun `les morceaux sont vérifiés, tagués et rangés`() {
        repeat(12) { video("v$it") }
        val r = recolter()
        assertTrue(r.values.all { it is Resultat.Acquis })
        assertEquals(12, fichiers().size)
        assertEquals("{title=v0, artist=Artiste, comment=https://youtu.be/v0}", File(musique, "Artiste/v0.opus").readText())
        assertEquals(emptyList(), File(donnees, "attente").list()!!.toList())
    }

    @Test fun `une seconde récolte ne retélécharge rien`() {
        video("a"); recolter(); essais.clear()
        assertIs<Resultat.DejaAcquis>(recolter()["a"])
        assertEquals(emptyList(), essais)
    }

    @Test fun `un morceau effacé de la bibliothèque est repris`() {
        video("a"); recolter(); File(musique, "Artiste/a.opus").delete()
        assertIs<Resultat.Acquis>(recolter()["a"])
    }

    @Test fun `une erreur réseau est essayée trois fois sans arrêter les autres`() {
        video("a"); video("b")
        sort = { id, _ -> panne.takeIf { id == "a" } }
        val r = recolter()
        assertEquals(Resultat.Echec("réseau", false), r["a"])
        assertIs<Resultat.Acquis>(r["b"])
        assertEquals(listOf(false, false, true), essais.filter { it.first == "a" }.map { it.second }, "la méthode lente en dernier")
        sort = { _, _ -> null }
        assertIs<Resultat.Acquis>(recolter()["a"], "retentée à la récolte suivante")
    }

    @Test fun `un échec de la méthode rapide est confirmé par la méthode complète`() {
        video("a"); video("b")
        sort = { id, complet -> bloquee.takeIf { id == "b" || !complet } }
        val r = recolter()
        assertIs<Resultat.Acquis>(r["a"])
        assertEquals(Resultat.Echec("bloquée", true), r["b"])
        assertEquals(listOf(false, true), essais.filter { it.first == "b" }.map { it.second })
    }

    @Test fun `un échec définitif n'est retenté que sur demande`() {
        invisibles += "x"
        assertEquals(Resultat.Echec("Vidéo privée ou supprimée", true), recolter()["x"])
        invisibles.clear(); video("x")
        assertIs<Resultat.Echec>(recolter()["x"])
        assertIs<Resultat.Acquis>(recolter(Options(toutReessayer = true))["x"])
    }

    @Test fun `un fichier tronqué ou illisible n'entre pas dans la bibliothèque`() {
        video("a")
        dureeRecue = { 120 }
        assertContains((recolter()["a"] as Resultat.Echec).raison, "incomplet")
        assertEquals(emptyList(), fichiers())
    }

    @Test fun `une vidéo longue et une ressemblance demandent un avis`() {
        video("long", duree = 3600)
        video("dup", titre = "Orelsan - Basique (Clip officiel)")
        File(musique, "Orelsan - Basique.mp3").writeText("ancien")
        val questions = ArrayList<Question>()
        val r = recolter { questions += it; if (it is Question.TropLongue) Reponse.TELECHARGER else Reponse.LAISSER }
        assertEquals(setOf("long", "dup"), questions.map { it.video.id }.toSet())
        assertIs<Resultat.Acquis>(r["long"])
        assertEquals(Resultat.Ecarte, r["dup"])
    }

    @Test fun `deux morceaux du même nom ne s'écrasent pas`() {
        video("a", titre = "X - Y"); video("b", titre = "X - Y")
        recolter()
        assertEquals(listOf("X/Y (2).opus", "X/Y.opus"), fichiers())
    }

    @Test fun `une récolte coupée reprend sans retélécharger`() {
        video("fini"); video("recu"); video("partiel"); video("range")
        File(donnees, "attente").mkdirs()
        File(donnees, "attente/recu.opus").writeText("200")
        File(donnees, "attente/partiel.opus").writeText("abîmé")
        val place = File(musique, "Artiste/range.opus").apply { parentFile.mkdirs(); writeText("ok") }
        Journal(File(donnees, "journal.jsonl")).noter(Avancement("range", Etat.RANGEMENT, place.path))
        File(donnees, "journal.jsonl").appendText("""{"video":"ran""")
        val r = recolter()
        assertTrue(r.values.all { it is Resultat.Acquis }, "$r")
        assertEquals(setOf("fini", "partiel"), essais.map { it.first }.toSet())
        assertIs<Resultat.DejaAcquis>(recolter()["fini"])
    }

    @Test fun `une panne de yt-dlp arrête la récolte et libère le verrou`() {
        video("a")
        val casse = object : Telechargeur {
            override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) = throw IOException("yt-dlp absent")
        }
        assertFailsWith<IOException> {
            Recolte(youtube, casse, audio, Bibliotheque(musique), donnees, Options(retirer = false)).lancer(listOf(PlaylistSource("PL", "T")), { Reponse.TELECHARGER }) { _, _ -> }
        }
        assertIs<Resultat.Acquis>(recolter()["a"])
    }

    @Test fun `une seule récolte à la fois`() {
        video("long", duree = 3600)
        recolter { assertFailsWith<RecolteEnCours> { recolter() }; Reponse.TELECHARGER }
    }

    @Test fun `les erreurs de yt-dlp sont comprises`() {
        val (id, privee) = YtDlp.lireErreur("ERROR: [youtube] aaaaaaaaaaa: Private video. Sign in if you've been granted access")
        assertEquals("aaaaaaaaaaa", id)
        assertTrue(privee.definitif)
        assertFalse(YtDlp.lireErreur("ERROR: [youtube] aaaaaaaaaaa: Unable to download API page: timed out (caused by X)").second.definitif)
        assertNull(YtDlp.lireErreur("ERROR: ffmpeg not found").first)
    }
}
