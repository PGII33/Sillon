package sillon.bureau

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import sillon.*
import sillon.ui.App
import sillon.ui.Ecran
import sillon.ui.Onglet
import sillon.ui.Vue
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** Affiche chaque écran, hors de l'écran, sur une bibliothèque inventée. Avec -Pcaptures, en garde une image. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class EcransTest {
    private val racine = createTempDirectory().toFile()
    private val musique = File(racine, "Musique")
    private val donnees = File(racine, "donnees")
    private val config = File(racine, "config").apply { mkdirs() }
    private val espace = Espace(config, donnees, musique)
    private val captures = System.getProperty("captures")?.let(::File)

    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    private val couleurs = listOf(0xFF17130F to 0xFFF2C879, 0xFF1B2350 to 0xFFE4577A, 0xFFE9B7A4 to 0xFFA8433A, 0xFFCFD6D2 to 0xFF2F4A48, 0xFFF3A531 to 0xFF0E7C7B, 0xFFDED3EA to 0xFF5C3D8C, 0xFF7FC8A9 to 0xFF16423C, 0xFFF6F0D8 to 0xFFD1495B)
    private fun pochette(graine: Int): ByteArray = Surface.makeRasterN32Premul(600, 600).use { s ->
        val (fond, encre) = couleurs[graine.mod(couleurs.size)]
        s.canvas.clear(fond.toInt())
        val p = Paint().apply { color = encre.toInt(); isAntiAlias = true }
        when (graine.mod(4)) {
            0 -> { s.canvas.drawRect(Rect.makeXYWH(250f, 90f, 100f, 420f), p); s.canvas.drawRect(Rect.makeXYWH(130f, 210f, 340f, 90f), p) }
            1 -> { s.canvas.drawCircle(300f, 260f, 150f, p); s.canvas.drawRect(Rect.makeXYWH(80f, 470f, 440f, 24f), p) }
            2 -> s.canvas.drawCircle(560f, 600f, 420f, p)
            else -> repeat(5) { s.canvas.drawRect(Rect.makeXYWH(70f + it * 100, 90f + it * 60, 60f, 420f - it * 60), p) }
        }
        s.makeImageSnapshot().encodeToData()!!.bytes
    }

    private val outils = object : Outils {
        override val telechargeur = object : Telechargeur {
            override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) = error("inutile ici")
        }
        override val audio = object : OutilsAudio {
            override fun ecouter(fichier: File) = error("inutile ici")
            override fun lire(fichier: File) = error("inutile ici")
            override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = error("inutile ici")
            override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
            override fun sceau(fichier: File) = error("inutile ici")
            override fun pochette(fichier: File) = if ("sans" in fichier.path) null else pochette(fichier.name.hashCode())
        }
    }

    private fun morceau(chemin: String) = File(musique, chemin).apply { parentFile.mkdirs(); writeText(chemin) }
    private fun recolte(debut: Instant, vararg lignes: String) = File(donnees.apply { mkdirs() }, "recoltes.jsonl")
        .appendText(lignes.joinToString("") { """{"recolte":"$debut",$it}""" + "\n" })
    private fun acquis(chemin: String, aCompleter: Boolean = false) =
        """"video":"${chemin.hashCode()}","titre":"$chemin","fichier":"${morceau(chemin)}"""" + if (aCompleter) ""","aCompleter":true""" else ""

    private fun remplir() {
        File(config, "client_secret.json").writeText("{}"); File(config, "jeton").writeText("x")
        espace.sources.activer(PlaylistSource("PL", "to dl"))
        val maintenant = Instant.now()
        recolte(
            maintenant.minus(1, ChronoUnit.DAYS), acquis("Air/Moon Safari/03 All I Need.opus"), acquis("Daft Punk/Discovery/04 Harder, Better, Faster, Stronger.opus"),
            acquis("Polo & Pan/Caravelle/02 Canopée.opus"), acquis("Phoenix/Wolfgang Amadeus Phoenix/01 Lisztomania.opus"), """"faits":4,"manques":0""",
        )
        recolte(
            maintenant, """"video":"x1","titre":"Concert complet, 2 h 14","raison":"Vidéo privée ou supprimée","definitif":true""",
            """"video":"x2","titre":"Session acoustique","raison":"This video is not available in your country","definitif":true""",
            """"video":"x3","titre":"Mix d'été, 3 heures"""",
            acquis("Françoise Hardy/Comment te dire adieu/01 Comment te dire adieu.opus"), acquis("L'Impératrice/Matahari/05 Agitations tropicales.opus"),
            acquis("Breakbot/By Your Side/03 Baby I'm Yours.opus"), acquis("Cassius/1999/02 Feeling for You.opus"), acquis("M83/Hurry Up, We're Dreaming/02 Midnight City.opus"),
            acquis("Un artiste au nom vraiment très long pour une seule ligne/Un titre qui n'en finit pas de se dérouler, version longue remasterisée.opus", aCompleter = true),
            acquis("Laurent Garnier/Unreasonable Behaviour/07 The Man With the Red Face.opus"), acquis("Justice/†/04 D.A.N.C.E..opus"),
            acquis("Massive Attack/Mezzanine/03 Teardrop.opus"), acquis("Sébastien Tellier/Politics/06 La Ritournelle.opus"),
            acquis("Remix trouvé sans pochette.opus", aCompleter = true), acquis("Kavinsky/OutRun/02 Nightcall.opus"), acquis("Justice/†/01 Genesis.opus"),
            """"faits":13,"manques":2,"motif":"quota YouTube atteint"""",
        )
        espace.historique().noter(listOf("Genesis", "Nightcall", "Teardrop").mapIndexed { i, t ->
            Retrait("E$i", PlaylistSource("PL", "to dl"), "v$i", t, "/m/$t", maintenant.minus(i * 20L, ChronoUnit.HOURS), if (i == 1) EtatRetrait.REMIS else EtatRetrait.FAIT)
        })
        val propositions = espace.propositions()
        File(donnees, "pochettes").apply { mkdirs() }.let { d -> repeat(4) { File(d, "p$it").writeBytes(pochette(it + 3)) } }
        fun proposer(chemin: String, sure: Boolean, vararg c: Changement, cible: String? = null, identite: String? = null, duree: Int = 0) = morceau(chemin).let {
            propositions.noter(Proposition(it, it.length(), it.lastModified(), sure, c.toList(), cible = cible, identite = identite, duree = duree))
        }
        fun vide(champ: Champ, apres: String) = Changement(champ, null, apres)
        proposer(
            "Vrac/Superbus - Butterfly.mp3", false, Changement(Champ.TITRE, "Superbus - Butterfly (clip officiel)", "Butterfly"), Changement(Champ.ARTISTE, "SuperbusVEVO", "Superbus"),
            vide(Champ.ALBUM, "Wow"), vide(Champ.ANNEE, "2006"), vide(Champ.PISTE, "3"), vide(Champ.GENRE, "Rock"), vide(Champ.POCHETTE, "p0"), vide(Champ.PAROLES, "[00:12.00] Première ligne\n[00:15.00] Deuxième ligne\n[00:18.00] Troisième ligne"),
        )
        proposer("Vrac/Le temps est bon.mp3", false, vide(Champ.ARTISTE, "Isabelle Pierre"), vide(Champ.ANNEE, "1971"), vide(Champ.POCHETTE, "p1"))
        repeat(6) { proposer("Air/Talkie Walkie/0${it + 1} Morceau ${it + 1}.opus", true, vide(Champ.ANNEE, "2004"), vide(Champ.GENRE, "Électronique"), vide(Champ.POCHETTE, "p2")) }
        proposer("Vrac/sans/Vieux fichier.mp3", true, vide(Champ.ALBUM, "Inconnu"), cible = "m4a")
        proposer("A/Double.opus", true, identite = "a double", duree = 201); proposer("B/Double.opus", true, identite = "a double", duree = 202)
    }

    private fun ImageComposeScene.laisserVivre(ms: Long = 900) {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { render(System.nanoTime()).close(); Thread.sleep(15) }
    }
    private fun surInterface(action: () -> Unit) = runBlocking { withContext(Dispatchers.Main) { action() } }

    private fun montrer(vue: Vue, nom: String, largeur: Int, hauteur: Int, sombre: Boolean, lettres: Float = 1f, etapes: ImageComposeScene.((String) -> Unit) -> Unit) {
        val scene = try { ImageComposeScene(largeur * 2, hauteur * 2, Density(2f, lettres)) { App(vue, ROBOTO, sombre) } } catch (e: LinkageError) { assumeTrue(false, "pas de bibliothèque graphique : $e"); return }
        try {
            scene.laisserVivre(1500)
            scene.etapes { etape ->
                scene.laisserVivre()
                captures?.apply { mkdirs() }?.let { File(it, "$nom-$etape.png").writeBytes(scene.render(System.nanoTime()).encodeToData()!!.bytes) }
            }
        } finally { scene.close() }
    }
    private fun nouvelleVue(): Vue { val atelier = Atelier(espace, outils); return Vue(espace, atelier, Etabli(espace, outils), Bureau(atelier)) }

    @Test fun `tous les écrans s'affichent, sur téléphone et sur PC`() {
        remplir()
        for ((nom, taille) in mapOf("tel" to (390 to 844), "pc" to (1040 to 760))) for (sombre in listOf(false, true)) {
            val vue = nouvelleVue()
            montrer(vue, nom + if (sombre) "-sombre" else "", taille.first, taille.second, sombre) { capturer ->
                capturer("recolte")
                assertEquals(3, vue.recoltes!!.size, "deux récoltes notées, et un retrait plus ancien qu'elles")
                surInterface { vue.aller(Onglet.Verifier) }; capturer("verifier")
                surInterface { vue.examiner(vue.aVerifier(vue.etabli.suivi.value).first()) }; capturer("examen")
                surInterface { vue.aller(Onglet.Bibliotheque) }; capturer("bibliotheque")
                for (e in Ecran.entries - Ecran.Examen) {
                    surInterface {
                        vue.aller(Onglet.Bibliotheque)
                        when (e) { Ecran.Historique -> vue.ouvrirHistorique(); Ecran.Exclusions -> vue.ouvrirExclusions(); else -> vue.ouvrir(e) }
                    }
                   ; capturer(e.name.lowercase()) }
            }
        }
        montrer(nouvelleVue(), "tel-grand", 390, 844, false, lettres = 1.3f) { capturer -> capturer("recolte") }
    }

    @Test fun `la première utilisation guide, une connexion perdue se répare`() {
        montrer(nouvelleVue(), "tel", 390, 844, false) { it("debut") }
        remplir(); File(config, "jeton").delete()
        montrer(nouvelleVue(), "tel", 390, 844, false) { it("deconnecte") }
    }

    @Test fun `la vérification se fait au clavier`() {
        remplir()
        val vue = nouvelleVue()
        montrer(vue, "clavier", 1040, 760, false) { _ ->
            val (a, b) = vue.aVerifier(vue.etabli.suivi.value)
            surInterface { vue.examiner(a) }; laisserVivre()
            fun ImageComposeScene.touche(k: Key) { sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown)); sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp)); laisserVivre() }
            touche(Key.DirectionRight); assertEquals(b.fichier, vue.examinee)
            touche(Key.DirectionLeft); assertEquals(a.fichier, vue.examinee)
            touche(Key.Delete); assertEquals(b.fichier, vue.examinee)
            assertTrue(vue.etabli.suivi.value.propositions.none { it.fichier == a.fichier })
            touche(Key.Escape); assertNull(vue.ecran)
        }
    }
}
