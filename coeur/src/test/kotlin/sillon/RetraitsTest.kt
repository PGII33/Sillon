package sillon

import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class RetraitsTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "musique").apply { mkdirs() }
    private val donnees = File(racine, "donnees")
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private val playlists = sortedMapOf("P1" to mutableListOf<Entree>(), "P2" to mutableListOf())
    private fun entree(id: String, video: String, playlist: String = "P1") { playlists.getValue(playlist) += Entree(id, video, "Artiste - $video") }
    private fun restantes() = playlists.values.flatten().map { it.id }

    private var avantRetrait: (String) -> Unit = {}
    private var retraitsDemandes = 0
    private val youtube = object : PlaylistsYoutube {
        override fun miennes() = error("inutile ici")
        override fun entrees(playlist: String) = playlists.getValue(playlist).toList()
        override fun details(videos: List<String>) = videos.filter { it != "privee" }.associateWith { Video(it, "Artiste - $it", "C", if (it == "longue") 3600 else 200) }
        override fun retirer(entree: String) {
            retraitsDemandes++
            avantRetrait(entree)
            playlists.values.forEach { l -> l.removeAll { it.id == entree } }
        }
        override fun ajouter(playlist: String, video: String) = "remise-$video".also { entree(it, video, playlist) }
    }
    private var telecharges = 0
    private val telechargeur = object : Telechargeur {
        override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) = videos.forEach { id ->
            synchronized(this) { telecharges++ }
            suivi(id, when (id) {
                "reseau" -> Telechargement.Rate("réseau", false)
                "bloquee" -> Telechargement.Rate("bloquée", true)
                else -> Telechargement.Recu(File(dossier, "$id.opus").apply { writeText(if (id == "tronquee") "10" else "200") })
            })
        }
    }
    private val audio = object : OutilsAudio {
        override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
        override fun sceau(fichier: File) = error("inutile ici")
        override fun lire(fichier: File) = error("inutile ici")
        override fun ecouter(fichier: File) = fichier.readText().toDoubleOrNull()?.let { Ecoute(it, null) }
        override fun copierAvecTags(source: File, destination: File, fiche: Fiche) {
            if ("disque" in source.name) throw IOException("disque plein")
            source.copyTo(destination, overwrite = true)
        }
    }

    private fun recolter(sources: List<String> = listOf("P1", "P2"), retirer: Boolean = true, reponse: Reponse = Reponse.LAISSER) =
        Recolte(youtube, telechargeur, audio, Bibliotheque(musique), donnees, Options(attentesMs = listOf(0, 0), retirer = retirer))
            .lancer(sources.map { PlaylistSource(it, "Titre $it") }, { reponse }) { _, _ -> }.retraits
    private fun etats() = historique(donnees).tous().associate { it.entree to it.etat }

    @Test fun `une entrée est retirée seulement si son morceau est acquis`() {
        listOf("ok", "reseau", "bloquee", "tronquee", "disque", "privee", "longue").forEach { entree("E-$it", it) }
        assertEquals(BilanRetraits(1, 0, null), recolter())
        assertEquals(listOf("E-reseau", "E-bloquee", "E-tronquee", "E-disque", "E-privee", "E-longue"), restantes())
        assertEquals(mapOf("E-ok" to EtatRetrait.FAIT), etats())
    }

    @Test fun `un morceau reconnu par l'utilisateur quitte sa playlist sans être téléchargé, et peut y revenir`() {
        entree("E1", "ok")
        val titre = youtube.entrees("P1").single().titre
        val mien = File(musique, "$titre.mp3").apply { writeText("le mien") }
        assertEquals(0, recolter().faits, "laissé")
        assertEquals(1, recolter(reponse = Reponse.RETIRER).faits)
        assertEquals(listOf(mien), musique.walk().filter { it.isFile }.toList())
        assertEquals(mien.path, historique(donnees).tous().single().fichier); assertEquals(emptyList(), restantes())
    }

    @Test fun `le fichier est en place et l'historique écrit avant le retrait`() {
        entree("E1", "a")
        avantRetrait = {
            val r = historique(donnees).tous().single()
            assertEquals(EtatRetrait.PREVU, r.etat)
            assertTrue(File(r.fichier).exists())
        }
        assertEquals(1, recolter().faits)
    }

    @Test fun `toutes les entrées d'une vidéo sont retirées, dans chaque playlist`() {
        entree("E1", "a"); entree("E2", "a"); entree("E3", "a", "P2")
        assertEquals(3, recolter().faits)
        assertEquals(emptyList(), restantes())
        assertEquals(1, telecharges)
    }

    @Test fun `un retrait manqué est refait sans retélécharger`() {
        entree("E1", "a"); entree("E2", "b")
        avantRetrait = { if (it == "E1") throw IOException("coupure") }
        assertEquals(BilanRetraits(1, 1, "coupure"), recolter())
        avantRetrait = {}
        assertEquals(BilanRetraits(1, 0, null), recolter())
        assertEquals(2, telecharges)
        assertEquals(setOf(EtatRetrait.FAIT), etats().values.toSet())
    }

    @Test fun `le quota épuisé arrête les retraits, pas les téléchargements`() {
        repeat(6) { entree("E$it", "v$it") }
        avantRetrait = { throw QuotaEpuise() }
        val bilan = recolter()
        assertEquals(0 to 6, bilan.faits to bilan.manques)
        assertEquals(1, retraitsDemandes)
        assertEquals(6, telecharges)
        assertEquals(6, restantes().size)
    }

    @Test fun `une playlist désactivée ne subit plus de retrait`() {
        entree("E1", "a"); entree("E2", "a", "P2")
        avantRetrait = { throw IOException("coupure") }
        recolter()
        avantRetrait = {}
        recolter(listOf("P2"))
        assertEquals(listOf("E1"), restantes())
        assertEquals(EtatRetrait.PREVU, etats()["E1"])
    }

    @Test fun `une coupure juste après le retrait est rattrapée`() {
        historique(donnees).noter(listOf(Retrait("E1", PlaylistSource("P1", "T"), "a", "A", "/f", Instant.EPOCH)))
        recolter()
        assertEquals(mapOf("E1" to EtatRetrait.FAIT), etats())
    }

    @Test fun `sans retrait, la playlist reste intacte`() {
        entree("E1", "a")
        recolter(retirer = false)
        assertEquals(listOf("E1"), restantes())
        assertEquals(emptyMap(), etats())
    }

    @Test fun `une vidéo remise revient une fois par playlist et y reste`() {
        entree("E1", "a"); entree("E2", "a")
        recolter()
        assertEquals(2, historique(donnees).remettre("a", youtube).size)
        assertEquals(listOf("remise-a"), restantes())
        recolter()
        assertEquals(listOf("remise-a"), restantes())
        assertEquals(emptyList(), historique(donnees).remettre("a", youtube))
    }

    @Test fun `ajoutée de nouveau sur YouTube, une vidéo remise est encore retirée`() {
        entree("E1", "a"); recolter(); historique(donnees).remettre("a", youtube)
        playlists.getValue("P1").clear(); entree("E9", "a")
        recolter()
        assertEquals(emptyList(), restantes())
    }
}
