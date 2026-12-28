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
import sillon.ui.Rayon
import sillon.ui.Vue
import sillon.ui.raccourci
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
            override fun chercher(requete: String) = listOf(Video("y1", "Genesis (Concert à la Cigale)", "Justice", 251), Video("y2", "Genesis reprise au piano", "Un pianiste", 198))
        }
        override val audio = object : OutilsAudio {
            override fun ecouter(fichier: File) = error("inutile ici")
            override fun lire(fichier: File): Lecture {
                val (artiste, album, titre) = fichier.path.removePrefix("$musique/").removeSuffix(".opus").split('/').let { if (it.size == 3) it else listOf(it.first(), "", it.last()) }
                return Lecture(mapOf(Champ.ARTISTE to artiste, Champ.TITRE to titre.replace(Regex("^\\d\\d "), "")) + if (album.isEmpty()) emptyMap() else mapOf(Champ.ALBUM to album, Champ.GENRE to if (artiste < "J") "Électronique" else "Rock", Champ.PAROLES to PAROLES), true, false, duree = 180.0 + titre.length)
            }
            override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = error("inutile ici")
            override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) = error("inutile ici")
            override fun sceau(fichier: File) = error("inutile ici")
            override fun pochette(fichier: File) = if ("sans" in fichier.path) null else pochette(fichier.name.hashCode())
        }
    }

    private val youtube = object : PlaylistsYoutube {
        override fun miennes() = listOf(Playlist("PL", "to dl", 12), Playlist("P2", "Soirée", 48))
        override fun aimees() = listOf(
            Video("l1", "Daft Punk - Digital Love (Official Video)", "Daft Punk", 265), Video("l2", "Sweet Dreams", "La Femme - Topic", 218), Video("l3", "Un nom de musique vraiment long qui ne tient pas sur une ligne", "Une chaîne au nom long elle aussi", 4210),
            Video("l4", "Midnight City", "M83 - Topic", 243), Video("l5", "Polo & Pan - Nanã (Clip officiel)", "Polo & Pan", 232), Video("l6", "Moderat - Bad Kingdom", "Monkeytown", 261), Video("l7", "Bonobo - Kerala", "Bonobo", 238), Video("l8", "Around the World", "Daft Punk - Topic", 429),
        )
        override fun entrees(playlist: String) = listOf(Entree("E", "g", "Justice - Genesis (Official Video)"))
        override fun details(videos: List<String>) = mapOf("g" to Video("g", "Justice - Genesis (Official Video)", "Justice", 235))
        override fun retirer(entree: String) = error("inutile ici")
        override fun ajouter(playlist: String, video: String) = error("inutile ici")
    }
    private val albums = object : ChercheurDAlbums {
        override fun album(artiste: String, titre: String): Pair<AlbumConnu, List<Conseil>>? {
            val pistes = mapOf("Discovery" to listOf("One More Time", "Aerodynamic", "Harder, Better, Faster, Stronger", "Crescendolls", "Nightvision", "Superheroes"), "Moon Safari" to listOf("La femme d'argent", "Sexy Boy", "All I Need"), "†" to listOf("Genesis", "Let There Be Light", "D.A.N.C.E", "Newjack"))[titre] ?: return null
            val album = AlbumConnu(titre, titre, artiste, 2001)
            return album to pistes.mapIndexed { i, t -> Conseil(t, artiste, 200 + i * 7, album = album, piste = i + 1) }
        }
        override fun chercherAlbums(texte: String) = listOf(AlbumConnu("j1", "Genesis", "Busta Rhymes", 2001), AlbumConnu("j2", "Genesis", "Genesis", 1983), AlbumConnu("j3", "Genesis (Deluxe Edition)", "Un artiste au nom long", 2019), AlbumConnu("j4", "Genesis", "Justice", 2007, type = TypeDeSortie.SINGLE))
        override fun pistes(album: AlbumConnu) = album to (1..if (album.type == TypeDeSortie.SINGLE) 2 else 9).map { Conseil(if (it == 1) album.titre else "${album.titre} $it", album.artiste, 190 + it, album = album, piste = it) }
        override fun sorties(artiste: String) = listOf("Moon Safari" to 1998, "10 000 Hz Legend" to 2001, "Talkie Walkie" to 2004, "Pocket Symphony" to 2007, "Love 2" to 2009).map { (t, a) -> AlbumConnu("s$t", t, artiste, a) } +
            AlbumConnu("sp", "Premiers symptômes", artiste, 1997, type = TypeDeSortie.EP) + listOf("Sexy Boy", "Kelly Watch the Stars", "Radio #1").map { AlbumConnu("s$it", it, artiste, 1998, type = TypeDeSortie.SINGLE) }
        override fun paroles(c: Conseil) = PAROLES
        override fun chercher(texte: String) = listOf("Justice" to 235, "Phil Collins" to 201, "Grimes" to 255).map { (a, d) -> Conseil("Genesis", a, d, album = AlbumConnu(a, "Album", a)) }
        override fun fiche(piste: Conseil) = error("inutile ici")
    }
    private class FauxLecteur : Lecteur {
        override val etat = kotlinx.coroutines.flow.MutableStateFlow(EtatLecteur())
        override fun jouer(file: List<Morceau>, depart: Int) { etat.value = EtatLecteur(file, depart, true, 71_000, 212_000, charge = file[depart].adresse != null) }
        override fun basculer() { etat.value = etat.value.let { it.copy(joue = !it.joue) } }
        override fun suivant() {}
        override fun precedent() {}
        override fun aller(position: Long) {}
        override fun choisir(index: Int) {}
        override fun fermer() { etat.value = EtatLecteur() }
    }

    private val PAROLES get() = "Une ligne avant la voix, puis une autre assez longue pour passer à la ligne sur un téléphone/Et la suite//Refrain/Encore le refrain/Une dernière fois/Un couplet/Deux couplets/Trois couplets/Fin"
        .split('/').mapIndexed { i, t -> "[%02d:%02d.00]%s".format((50 + i * 6) / 60, (50 + i * 6) % 60, t) }.joinToString("\n")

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
        while (System.currentTimeMillis() < fin) { surInterface { render(System.nanoTime()).close() }; Thread.sleep(15) }
    }
    /** Comme dans la vraie fenêtre, tout ce qui touche à l'écran passe par un seul fil. */
    private fun <T> surInterface(action: () -> T): T = runBlocking { withContext(Dispatchers.Main) { action() } }

    private fun montrer(vue: Vue, nom: String, largeur: Int, hauteur: Int, sombre: Boolean, lettres: Float = 1f, etapes: ImageComposeScene.((String) -> Unit) -> Unit) {
        val scene = try { surInterface { ImageComposeScene(largeur * 2, hauteur * 2, Density(2f, lettres), coroutineContext = Dispatchers.Main) { App(vue, ROBOTO, sombre) } } } catch (e: LinkageError) { assumeTrue(false, "pas de bibliothèque graphique : $e"); return }
        try {
            scene.laisserVivre(1500)
            scene.etapes { etape ->
                scene.laisserVivre()
                captures?.apply { mkdirs() }?.let { File(it, "$nom-$etape.png").writeBytes(surInterface { scene.render(System.nanoTime()).encodeToData()!!.bytes }) }
            }
        } finally { surInterface { scene.close() } }
    }
    private fun nouvelleVue(): Vue { val atelier = Atelier(espace, outils, { youtube }); return Vue(espace, atelier, Etabli(espace, outils), Conseiller(espace, outils, Catalogue(espace, outils), { youtube }, { albums }), Bureau(atelier, FauxLecteur())) }

    @Test fun `tous les écrans s'affichent, sur téléphone et sur PC`() {
        remplir()
        for ((nom, taille) in mapOf("tel" to (390 to 844), "moyen" to (700 to 640), "pc" to (1240 to 800), "grand" to (1920 to 1080))) for (sombre in if (nom == "tel" || nom == "pc") listOf(false, true) else listOf(false)) {
            val vue = nouvelleVue()
            montrer(vue, nom + if (sombre) "-sombre" else "", taille.first, taille.second, sombre) { capturer ->
                capturer("recolte")
                assertEquals(3, vue.recoltes!!.size, "deux récoltes notées, et un retrait plus ancien qu'elles")
                surInterface { vue.aller(Onglet.Conseils) }; capturer("conseils-likes")
                val s = vue.conseiller.suivi
                assertEquals(7, s.value.aimeesProposees.size, "« Midnight City » est déjà là"); assertEquals(3, s.value.albumsProposes.size)
                surInterface { vue.decider(s.value.aimeesProposees[1], Choix.IGNORE); vue.decider(s.value.aimeesProposees[2], Choix.PLUS_TARD); vue.decider(s.value.albumsProposes.last().conseil, Choix.PLUS_TARD); vue.rayon = Rayon.Albums }; capturer("conseils-albums")
                surInterface { vue.rayon = Rayon.PlusTard }; capturer("conseils-plus-tard")
                surInterface { vue.rayon = Rayon.Ignores }; capturer("conseils-ignores")
                surInterface { vue.ouvrirAlbum(s.value.albumsProposes.first().conseil) }; capturer("album")
                surInterface { vue.aller(Onglet.Conseils); vue.rayon = Rayon.Artistes }; capturer("conseils-artistes")
                surInterface { vue.ouvrirArtiste("Air") }; capturer("artiste-sorties")
                assertEquals(9, s.value.artiste!!.sorties.size); assertFalse(s.value.artiste!!.enCours)
                surInterface { vue.aller(Onglet.Ecouter); vue.ecouter(vue.catalogue.suivi.value.morceaux, 4) }; capturer("ecouter")
                surInterface { vue.recherche = "justice" }; capturer("recherche"); surInterface { vue.recherche = "" }
                for (c in Classement.entries) { surInterface { vue.classement = c }; capturer("ecouter-" + c.name.lowercase()) }
                surInterface { vue.ouvrirGroupe(Classement.ARTISTE, vue.catalogue.suivi.value.morceaux.grouper(Classement.ARTISTE).first { it.morceaux.size > 2 }) }; capturer("artiste")
                surInterface { vue.classement = null; vue.ouvrir(Ecran.Lecture) }; capturer("lecture")
                surInterface { vue.ouvrir(Ecran.Paroles) }; capturer("paroles")
                val essaye = s.value.aimees!!.first()
                surInterface { vue.ecouter(listOf(Morceau(File(donnees, "essais/x"), essaye.titre, essaye.artiste, duree = 265, conseil = essaye, adresse = "https://exemple")), 0); vue.ouvrir(Ecran.Lecture) }; capturer("essai")
                assertNotNull(runBlocking { vue.paroles(vue.lecteur.etat.value.courant!!) }, "un essai a ses paroles"); surInterface { vue.ouvrir(Ecran.Paroles) }; capturer("essai-paroles")
                surInterface { vue.aller(Onglet.Conseils); vue.rayon = Rayon.Aimees }; capturer("conseils-essai")
                surInterface { vue.chercherMusique("genesis") }; capturer("conseils-recherche")
                val trouve = s.value.trouvailles!!.albums; assertEquals(4, trouve.size)
                surInterface { vue.ouvrirAlbum(trouve[1]) }; capturer("album-trouve"); assertEquals(9, s.value.album(trouve[1].cle)!!.pistes.size); surInterface { vue.retour() }
                assertEquals(listOf(true, false, false), s.value.trouvailles!!.morceaux.map { it.present != null }); surInterface { vue.ecrireDemande("") }
                surInterface { s.value.decisions.values.forEach { vue.decider(it.conseil, null) } }
                surInterface { vue.aller(Onglet.Verifier) }; capturer("verifier")
                surInterface { vue.examiner(vue.aVerifier(vue.etabli.suivi.value).first()) }; capturer("examen")
                surInterface { vue.confirmerTout = true }; capturer("tout-accepter"); surInterface { vue.confirmerTout = false }
                surInterface { vue.aller(Onglet.Bibliotheque) }; capturer("bibliotheque")
                for (e in Ecran.entries - setOf(Ecran.Examen, Ecran.Groupe, Ecran.Paroles, Ecran.Lecture, Ecran.Album, Ecran.Artiste)) {
                    surInterface {
                        vue.aller(Onglet.Bibliotheque)
                        when (e) { Ecran.Historique -> vue.ouvrirHistorique(); Ecran.Exclusions -> vue.ouvrirExclusions(); else -> vue.ouvrir(e) }
                    }
                   ; capturer(e.name.lowercase()) }
            }
        }
        montrer(nouvelleVue(), "tel-grand", 390, 844, false, lettres = 1.3f) { capturer -> capturer("recolte") }
    }

    @Test fun `un morceau déjà là peut quitter sa playlist`() {
        remplir()
        for ((nom, largeur) in mapOf("tel" to 390, "pc" to 1040)) {
            val vue = nouvelleVue()
            val fil = kotlin.concurrent.thread { vue.atelier.recolter() }
            montrer(vue, nom, largeur, 760, false) { capturer -> assertIs<Question.Ressemble>(vue.atelier.suivi.value.question); capturer("question") }
            vue.atelier.arreter(); fil.join(5_000)
        }
    }

    @Test fun `la première utilisation guide, une connexion perdue se répare`() {
        montrer(nouvelleVue(), "tel", 390, 844, false) { it("debut") }
        remplir(); File(config, "jeton").delete()
        montrer(nouvelleVue(), "tel", 390, 844, false) { it("deconnecte") }
    }

    @Test fun `les raccourcis valent partout, sauf en écrivant`() {
        remplir()
        val vue = nouvelleVue()
        montrer(vue, "clavier", 1240, 800, false) { _ ->
            fun touche(k: Key, ctrl: Boolean = false) = surInterface { vue.raccourci(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl)) }.also { laisserVivre(300) }
            assertFalse(touche(Key.Spacebar), "rien à lire")
            assertTrue(touche(Key.Three, ctrl = true)); assertEquals(Onglet.Ecouter, vue.onglet)
            surInterface { vue.ecouter(vue.catalogue.suivi.value.morceaux, 0) }
            assertTrue(touche(Key.Spacebar)); assertFalse(vue.lecteur.etat.value.joue)
            touche(Key.F, ctrl = true); assertTrue(vue.ecrit); assertFalse(touche(Key.Spacebar)); assertFalse(vue.lecteur.etat.value.joue)
            touche(Key.Comma, ctrl = true); assertEquals(Ecran.Reglages, vue.ecran); assertFalse(vue.ecrit); touche(Key.Escape); assertNull(vue.ecran)
        }
        assertEquals(true, lireTheme("v v u 1\n")); assertEquals(false, lireTheme("v u 2")); assertNull(lireTheme("v v u 0")); assertNull(lireTheme(""))
    }

    @Test fun `la vérification se fait au clavier`() {
        remplir()
        val vue = nouvelleVue()
        montrer(vue, "clavier", 1040, 760, false) { _ ->
            val (a, b) = vue.aVerifier(vue.etabli.suivi.value)
            surInterface { vue.examiner(a) }; laisserVivre()
            fun ImageComposeScene.touche(k: Key) { surInterface { sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown)); sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp)) }; laisserVivre() }
            touche(Key.DirectionRight); assertEquals(b.fichier, vue.examinee)
            touche(Key.DirectionLeft); assertEquals(a.fichier, vue.examinee)
            touche(Key.Delete); assertEquals(b.fichier, vue.examinee)
            assertTrue(vue.etabli.suivi.value.propositions.none { it.fichier == a.fichier })
            touche(Key.Escape); assertNull(vue.ecran)
        }
    }
}
