package sillon

import java.io.File
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class AtelierTest {
    private val racine = createTempDirectory().toFile()
    private val espace = Espace(File(racine, "config"), File(racine, "donnees"), File(racine, "musique"))
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private val videos = LinkedHashMap<String, Video>()
    private val youtube = object : PlaylistsYoutube {
        override fun miennes() = error("inutile ici")
        override fun entrees(playlist: String) = videos.values.map { Entree("E${it.id}", it.id, it.titre) }
        override fun details(videos: List<String>) = this@AtelierTest.videos.filterKeys { it in videos }
        override fun retirer(entree: String) {}
        override fun ajouter(playlist: String, video: String) = error("inutile ici")
    }
    private var bloquer = false
    private val outils = object : Outils {
        override val telechargeur = object : Telechargeur {
            override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) = videos.forEach { id ->
                // Un vrai programme, qui ne rend la main que si on l'arrête.
                if (bloquer) suivreProcessus(ProcessBuilder("sleep", "60").start()) {}
                suivi(id, Telechargement.Recu(File(dossier, "$id.opus").apply { writeText("200") }))
            }
        }
        override val audio = object : OutilsAudio {
            override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
        override fun sceau(fichier: File) = error("inutile ici")
        override fun lire(fichier: File) = error("inutile ici")
        override fun ecouter(fichier: File) = Ecoute(videos.getValue(fichier.nameWithoutExtension).duree.toDouble(), null)
            override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = destination.writeText(fiche.titre)
        }
    }
    private val atelier = Atelier(espace, outils, { youtube }, { ChercheurDeFiches { _, _ -> null } })

    private fun video(id: String, duree: Int = 200) { videos[id] = Video(id, "A - $id", "Chaîne", duree) }
    private fun attendre(quoi: () -> Boolean) {
        val limite = System.currentTimeMillis() + 10_000
        while (!quoi()) { check(System.currentTimeMillis() < limite) { "trop long : ${atelier.suivi.value}" }; Thread.sleep(5) }
    }
    init { espace.sources.activer(PlaylistSource("PL", "Test")) }

    @Test fun `une récolte se suit jusqu'au bilan`() {
        video("a"); video("b")
        assertTrue(atelier.recolter())
        val s = atelier.suivi.value
        assertEquals(2, espace.recoltes().single().sorts.size)
        assertEquals(2, s.total); assertEquals(2, s.sorts.size); assertEquals(2, s.bilan!!.retraits.faits); assertFalse(s.enCours)
    }

    @Test fun `une même réponse peut valoir pour toutes les questions`() {
        repeat(3) { video("v$it", duree = 3600) }
        val fil = thread { atelier.recolter() }
        attendre { atelier.suivi.value.question != null }
        Thread.sleep(50); atelier.repondre(Reponse.LAISSER, pourToutes = true)
        fil.join(10_000)
        assertEquals(3, atelier.suivi.value.bilan!!.resultats.values.count { it == Resultat.Ecarte })
    }

    @Test fun `une réponse pour toutes ne déborde pas sur un autre genre de question`() {
        listOf("a", "b").forEach { n -> video(n); File(racine, "musique/A - $n.mp3").apply { parentFile.mkdirs(); writeText("ancien") } }
        video("long", duree = 3600)
        val fil = thread { atelier.recolter() }
        attendre { atelier.suivi.value.question is Question.Ressemble }
        Thread.sleep(50); atelier.repondre(Reponse.RETIRER, pourToutes = true)
        attendre { atelier.suivi.value.question is Question.TropLongue }
        Thread.sleep(50); atelier.repondre(Reponse.LAISSER)
        fil.join(10_000)
        val bilan = atelier.suivi.value.bilan!!
        assertEquals(2, bilan.resultats.values.count { it is Resultat.DejaAcquis }); assertEquals(2, bilan.retraits.faits); assertEquals(Resultat.Ecarte, bilan.resultats["long"])
    }

    @Test fun `seule, une récolte n'attend personne`() {
        video("a", duree = 3600)
        atelier.recolter(seule = true)
        assertEquals(Resultat.Ecarte, atelier.suivi.value.sorts.single().resultat)
    }

    @Test fun `arrêter coupe les programmes et la suivante reprend`() {
        video("a"); bloquer = true
        var fini: Boolean? = null
        val fil = thread { fini = atelier.recolter() }
        attendre { atelier.suivi.value.total != null }
        Thread.sleep(200); atelier.arreter()
        fil.join(5_000)
        assertEquals(false, fini)
        assertEquals(emptyList(), atelier.suivi.value.sorts)
        assertNull(atelier.suivi.value.erreur)
        bloquer = false
        assertTrue(atelier.recolter())
        assertIs<Resultat.Acquis>(atelier.suivi.value.sorts.single().resultat)
    }

    @Test fun `une panne avant de commencer est expliquée`() {
        val sansCompte = Atelier(espace, outils)
        assertTrue(sansCompte.recolter())
        assertContains(sansCompte.suivi.value.erreur!!, "client_secret.json")
    }

    @Test fun `les choix sont gardés, un mauvais client Google est refusé`() {
        espace.reglages = Reglages(mp3 = true, quotidienne = true)
        assertEquals(Reglages(mp3 = true, quotidienne = true), espace.reglages)
        assertFailsWith<ConnexionRequise> { espace.importerClient("""{"web":{}}""") }
        assertFalse(espace.clientPresent)
        espace.importerClient("""{"installed":{"client_id":"a","client_secret":"b","auth_uri":"c","token_uri":"d"}}""")
        assertTrue(espace.clientPresent)
        assertFalse(espace.choisirBibliotheque(File(racine, "absent")))
    }
}
