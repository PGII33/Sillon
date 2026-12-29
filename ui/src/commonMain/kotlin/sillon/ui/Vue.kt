package sillon.ui

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import sillon.*
import java.io.File

/** Ce que l'interface demande au système. */
interface Plateforme {
    /** Faux tant que l'utilisateur n'a pas autorisé l'accès à ses fichiers. */
    val accesFichiers: StateFlow<Boolean>
    fun demanderAcces()
    /** Lance la récolte à l'écart de l'interface, pour qu'elle survive à la fermeture de l'écran. */
    fun recolter(toutReessayer: Boolean)
    fun ouvrir(url: String)
    suspend fun choisirDossier(): File?
    /** Contenu d'un fichier JSON choisi par l'utilisateur. */
    suspend fun choisirJson(): String?
    /** Exécute [action] sans que le système suspende l'appli, même si le navigateur passe devant. */
    suspend fun <T> enFond(message: String, action: () -> T): T
    /** Image JPEG ou PNG, réduite si elle dépasse nettement [cote] pixels. */
    fun decoder(image: ByteArray, cote: Int): ImageBitmap
    /** Null si le système ne propose pas de récolte quotidienne ici. */
    val programmerQuotidienne: ((Boolean) -> Unit)?
    val lecteur: Lecteur
    /** Null si cette installation ne se met pas à jour elle-même. */
    val misesAJour: MisesAJour?
}

enum class Onglet(val titre: String) { Recolte("Récolte"), Conseils("Conseillés"), Ecouter("Écouter"), Verifier("À vérifier"), Bibliotheque("Bibliothèque") }

/** Écrans ouverts par-dessus un onglet. */
enum class Ecran(val titre: String) {
    Reglages("Réglages"), Playlists("Playlists à vider"), Historique("Historique des retraits"), Examen("Vérification"), Reparations("Extensions à réparer"),
    Doublons("Doublons"), Rangements("Rangement"), Retouches("Modifications faites"), Exclusions("Dossiers ignorés"),
    Lecture("Lecture"), Paroles("Paroles"), Album("Album"), Artiste("Artiste"), Groupe("Morceaux"),
}

/** Listes de l'onglet Conseillés. */
enum class Rayon(val titre: String) { Aimees("Likés"), Albums("Albums"), Artistes("Artistes"), PlusTard("Plus tard"), Ignores("Ignorés") }

/** État de l'interface. Vit aussi longtemps que l'appli, pas seulement que la fenêtre. */
class Vue(val espace: Espace, val atelier: Atelier, val etabli: Etabli, val conseiller: Conseiller, val plateforme: Plateforme) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var onglet by mutableStateOf(Onglet.Recolte); private set
    private val pile = mutableStateListOf<Ecran>()
    /** Écran ouvert, ou null pour l'onglet lui-même. */
    val ecran: Ecran? get() = pile.lastOrNull()
    /** Morceau dont on regarde la proposition, dans [Ecran.Examen]. */
    var examinee by mutableStateOf<File?>(null)

    fun aller(vers: Onglet) { pile.clear(); onglet = vers }
    /** Un écran déjà ouvert en dessous est retrouvé, pas empilé une seconde fois. */
    fun ouvrir(e: Ecran) { val i = pile.indexOf(e); if (i < 0) pile += e else pile.removeRange(i + 1, pile.size) }
    val peutRevenir: Boolean get() = pile.isNotEmpty() || onglet != Onglet.Recolte
    fun retour() { if (pile.isNotEmpty()) pile.removeAt(pile.lastIndex) else onglet = Onglet.Recolte }
    /** Échange l'écran ouvert contre un autre, sans rien ajouter au retour. */
    fun remplacer(e: Ecran) { if (pile.isNotEmpty()) pile[pile.lastIndex] = e else pile += e }
    fun examiner(p: Proposition) { examinee = p.fichier; ouvrir(Ecran.Examen) }

    val pochettes = Pochettes(etabli::pochette, espace::image, plateforme::decoder)
    /** Message passager, montré une fois. */
    var message by mutableStateOf<String?>(null)
    /** Erreur, montrée jusqu'à ce que l'utilisateur l'ait vue : elle peut arriver pendant que le navigateur est devant. */
    var erreur by mutableStateOf<String?>(null)
    /** Action en cours, à montrer. */
    var occupation by mutableStateOf<String?>(null)
        private set
    var playlists by mutableStateOf<List<Playlist>?>(null)
        private set
    var retraits by mutableStateOf<List<Retrait>?>(null)
        private set

    var client by mutableStateOf(false); private set
    /** Les dernières récoltes, ou null tant qu'elles ne sont pas lues. */
    var recoltes by mutableStateOf<List<Passage>?>(null); private set
    fun relireRecoltes() { portee.launch { recoltes = aCote { espace.recoltes() } } }

    var connecte by mutableStateOf(false); private set
    var sources by mutableStateOf(emptyList<PlaylistSource>()); private set
    var bibliotheque by mutableStateOf<File?>(null); private set
    var reglages by mutableStateOf(Reglages()); private set
    var cleAcoustId by mutableStateOf(false); private set
    var acoustIdRelie by mutableStateOf(false); private set

    var exclusions by mutableStateOf(emptyList<String>()); private set
    /** Dossiers de premier niveau de la bibliothèque. */
    var dossiers by mutableStateOf(emptyList<String>()); private set

    init {
        relire()
        plateforme.misesAJour?.let { m -> portee.launch { while (true) { if (reglages.majSeule) aCote { m.chercher(seule = true) }; delay(6 * 3_600_000L) } } }
    }

    fun relire() {
        client = espace.clientPresent
        connecte = espace.connecte
        sources = espace.sources.toutes()
        bibliotheque = espace.bibliotheque
        reglages = espace.reglages
        exclusions = espace.exclusions
        cleAcoustId = espace.clesAcoustId.application != null
        acoustIdRelie = espace.clesAcoustId.utilisateur != null
    }

    private fun agir(quoi: String?, action: suspend () -> Unit) {
        if (occupation != null) return
        occupation = quoi
        travail = portee.launch {
            try { action() } catch (e: CancellationException) { throw e } catch (e: Exception) { erreur = expliquer(e) } finally { occupation = null; relire() }
        }
    }

    private var travail: Job? = null
    /** Abandonne l'action en cours, par exemple une connexion que le navigateur n'a pas finie. */
    fun abandonner() { travail?.cancel() }

    private suspend fun <T> aCote(action: () -> T) = withContext(Dispatchers.IO) { action() }

    fun importerClient() = agir(null) { plateforme.choisirJson()?.let { json -> aCote { espace.importerClient(json) } } }

    fun connecter() = agir("Connexion à Google : continue dans le navigateur") {
        plateforme.enFond("Connexion à Google") { espace.connexion().connecter(ouvrirNavigateur = plateforme::ouvrir) }
        message = "Compte Google connecté"
    }

    fun choisirDossier() = agir(null) {
        val dossier = plateforme.choisirDossier() ?: return@agir
        if (!aCote { espace.choisirBibliotheque(dossier) }) erreur = "Impossible d'écrire dans ce dossier"
    }

    fun ouvrirPlaylists() {
        ouvrir(Ecran.Playlists)
        agir("Lecture de tes playlists") { playlists = aCote { espace.youtube().miennes() } }
    }

    fun activer(p: Playlist, active: Boolean) {
        if (active) espace.sources.activer(PlaylistSource(p.id, p.titre)) else espace.sources.desactiver(p.id)
        relire()
    }

    fun ouvrirHistorique() {
        ouvrir(Ecran.Historique)
        retraits = null
        agir(null) { retraits = lireRetraits() }
    }

    private suspend fun lireRetraits() = aCote { espace.historique().tous().filter { it.etat != EtatRetrait.PREVU }.reversed() }

    fun remettre(r: Retrait) = agir("Retour dans « ${r.playlist.titre} »") {
        aCote { avecVerrou(espace.donnees) { espace.historique().remettre(r.video, espace.youtube()) } }
        retraits = lireRetraits()
        message = "« ${r.titre} » est de retour dans sa playlist"
    }

    // ---- Bibliothèque

    /** L'établi refuse une seconde tâche : on attend son tour, sinon une demande serait perdue sans rien dire. */
    private val tour = Mutex()

    /** [long] : doit continuer écran éteint. */
    private fun surEtabli(long: String, action: Etabli.() -> Unit) {
        portee.launch {
            tour.withLock { plateforme.enFond(long) { etabli.action() } }
            val s = etabli.suivi.value
            s.erreur?.let { erreur = it }
            s.bilan?.let { message = it }
            relireCatalogue()
        }
    }

    /** Inutile si un travail est en cours : il relit tout en finissant. */
    fun relireBibliotheque() {
        portee.launch { if (tour.tryLock()) try { aCote { etabli.relire() } } finally { tour.unlock() } }
    }
    fun scanner() = surEtabli("Scan") { scanner() }
    fun appliquerSures() = surEtabli("Écriture des métadonnées") { appliquerSures() }
    /** Vrai tant que l'utilisateur n'a pas confirmé, ou renoncé à, [toutAccepter]. */
    var confirmerTout by mutableStateOf(false)
    fun toutAccepter() { confirmerTout = false; surEtabli("Écriture des métadonnées") { toutAppliquer() } }
    fun reparer(abandonnerVideo: Boolean = false) = surEtabli("Réparation") { reparer(abandonnerVideo) }
    fun chercherRangements() = surEtabli("Lecture des étiquettes") { chercherRangements() }
    fun ranger(liste: List<Rangement>) = surEtabli("Rangement") { ranger(liste) }
    fun supprimerDoublon(fichier: File) = surEtabli("Suppression") { supprimerDoublon(fichier) }
    fun ignorerDoublon(groupe: List<Proposition>, ignorer: Boolean) { portee.launch { aCote { etabli.ignorerDoublon(groupe, ignorer) } } }
    fun annulerRetouches(liste: List<Retouche>) = surEtabli("Annulation") { annuler(liste) }

    /** Morceaux déjà tranchés, dont l'écriture attend son tour. */
    private val tranches = mutableStateListOf<File>()
    val ecritEnFond: Boolean get() = tranches.isNotEmpty()

    /** Ce qui attend un avis : d'abord ce qui en a vraiment besoin, puis ce qu'il faut réparer avant, puis ce qui est sûr. */
    fun aVerifier(s: SuiviBibliotheque): List<Proposition> =
        s.propositions.filter { it.fichier !in tranches }.sortedBy { if (it.prete) 2 else if (it.cible != null) 1 else 0 }

    /** L'écriture se fait en fond : on peut trancher le suivant sans attendre. */
    fun trancher(p: Proposition, changements: List<Changement>) {
        tranches += p.fichier
        portee.launch {
            try {
                tour.withLock { aCote { etabli.trancher(p, changements) } }
            } finally { tranches -= p.fichier }
            // L'écran montre déjà un autre morceau : un refus doit se voir.
            val s = etabli.suivi.value
            (s.erreur ?: s.remarques.firstOrNull())?.let { erreur = it }
            if (!ecritEnFond) relireCatalogue()
        }
    }

    fun ouvrirExclusions() {
        ouvrir(Ecran.Exclusions)
        portee.launch {
            dossiers = aCote { bibliotheque?.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.map { it.name } }
        }
    }

    fun exclure(dossier: String, ignore: Boolean) {
        espace.exclusions = if (ignore) exclusions + dossier else exclusions - dossier
        relire()
        relireBibliotheque()
    }

    fun exclureAutre() = agir(null) {
        val choisi = plateforme.choisirDossier()?.normalize() ?: return@agir
        val racine = bibliotheque ?: return@agir
        if (!choisi.startsWith(racine) || choisi == racine) erreur = "Ce dossier n'est pas dans ta bibliothèque" else exclure(choisi.relativeTo(racine).path, true)
    }

    // ---- Écoute

    val catalogue: Catalogue get() = conseiller.catalogue
    val lecteur: Lecteur get() = plateforme.lecteur
    var recherche by mutableStateOf("")
    /** Façon de parcourir l'onglet Écouter. Nul : tous les morceaux. */
    var classement by mutableStateOf<Classement?>(null)
    /** Ce que montre [Ecran.Groupe]. */
    var groupe by mutableStateOf<Pair<Classement, String>?>(null); private set
    fun ouvrirGroupe(par: Classement, g: Groupe) { groupe = par to g.cle; ouvrir(Ecran.Groupe) }

    private var dernieresParoles: Pair<File, Paroles?>? = null
    suspend fun paroles(m: Morceau): Paroles? = dernieresParoles?.takeIf { it.first == m.fichier }?.second
        ?: try { aCote { m.conseil?.let(conseiller::paroles) ?: if (m.conseil == null) etabli.paroles(m.fichier) else null }.also { dernieresParoles = m.fichier to it } }
        // Une panne passagère ne vaut pas « pas de paroles » : on redemandera.
        catch (_: java.io.IOException) { null } catch (_: IllegalArgumentException) { null }

    /** Les étiquettes se lisent en fond ; une panne n'enlève que les détails, pas les morceaux. */
    fun relireCatalogue() { portee.launch { try { aCote { catalogue.relire() } } catch (e: java.io.IOException) { erreur = expliquer(e) } } }

    fun ecouter(liste: List<Morceau>, depart: Int) = lecteur.jouer(liste, depart)
    /** Des fichiers qui ne sont peut-être pas encore dans le catalogue. */
    fun ecouterFichiers(fichiers: List<File>, depart: File) {
        val connus = catalogue.suivi.value.morceaux.associateBy { it.fichier }
        val liste = fichiers.filter { it.exists() }.map { connus[it] ?: Morceau.depuisNom(it, bibliotheque) }
        val index = liste.indexOfFirst { it.fichier == depart }
        if (index < 0) erreur = "Ce fichier n'est plus dans la bibliothèque" else ecouter(liste, index)
    }

    // ---- Conseils

    var rayon by mutableStateOf(Rayon.Aimees)
    var tri by mutableStateOf(TriDAlbums.COMPLETS)
    /** Artistes par ordre alphabétique, sinon ceux dont on a le plus de morceaux d'abord. */
    var artistesParNom by mutableStateOf(false)
    /** Ce que montre [Ecran.Album]. */
    var album by mutableStateOf<Conseil?>(null); private set
    fun ouvrirAlbum(c: Conseil) { album = c; ouvrir(Ecran.Album) }
    fun chargerAlbum(c: Conseil) { portee.launch { try { aCote { conseiller.charger(c) } } catch (e: java.io.IOException) { erreur = expliquer(e) } } }
    private var recherchesDArtiste: Job? = null
    /** Tout ce qu'un artiste de la bibliothèque a sorti, dans [Ecran.Artiste]. */
    fun ouvrirArtiste(nom: String) {
        ouvrir(Ecran.Artiste)
        recherchesDArtiste?.cancel()
        recherchesDArtiste = portee.launch { runInterruptible(Dispatchers.IO) { conseiller.ouvrirArtiste(nom) } }
    }

    private val tourConseils = Mutex()
    fun chercherConseils(force: Boolean = false) {
        portee.launch { if (tourConseils.tryLock()) try { aCote { conseiller.chercher(force) } } catch (e: java.io.IOException) { erreur = expliquer(e) } finally { tourConseils.unlock() } }
    }

    /** Lecture ou pause. */
    fun basculer() { val e = lecteur.etat.value; val c = e.courant?.conseil; if (c != null && e.erreur != null) essayer(c) else lecteur.basculer() }

    /** Musique cherchée par son nom, dans l'onglet Conseillés. */
    var demande by mutableStateOf(""); private set
    private var recherches: Job? = null
    fun ecrireDemande(texte: String) { demande = texte; if (texte.isBlank()) { recherches?.cancel(); conseiller.oublierRecherche() } }
    fun chercherMusique(texte: String = demande) {
        if (texte.isBlank()) return
        demande = texte
        recherches?.cancel()
        recherches = portee.launch { try { runInterruptible(Dispatchers.IO) { conseiller.chercherMusique(texte) } } catch (e: java.io.IOException) { erreur = expliquer(e) } }
    }

    private var avance: Job? = null
    /** Les essais de [liste] se préparent sans que rien ne s'affiche. */
    fun preparerEssais(liste: List<Conseil>) {
        avance?.cancel()
        avance = portee.launch { runInterruptible(Dispatchers.IO) { conseiller.preparerEssais(liste) } }
    }

    private var essai: Job? = null
    /** Écoute un conseil sans l'ajouter à la bibliothèque. Une seconde demande le met en pause, ou renonce s'il se prépare encore. */
    fun essayer(c: Conseil) {
        // Après une panne, l'adresse a pu expirer : il en faut une autre.
        if (lecteur.etat.value.let { it.courant?.conseil?.cle == c.cle && it.erreur == null }) return lecteur.basculer()
        val renonce = conseiller.suivi.value.essai == c.cle
        essai?.cancel()
        if (!renonce) essai = portee.launch { plateforme.enFond("Préparation de l'écoute") { conseiller.essayer(c) }?.let { ecouter(listOf(it), 0) } }
    }

    fun obtenir(liste: List<Conseil>) {
        conseiller.demander(liste)
        portee.launch { plateforme.enFond("Téléchargement") { conseiller.telecharger() }; relireRecoltes() }
    }
    fun decider(c: Conseil, choix: Choix?) { portee.launch { aCote { conseiller.decider(c, choix) } } }
    fun voirSurYoutube(v: Video) = plateforme.ouvrir("https://www.youtube.com/watch?v=${v.id}")

    // ---- Réglages

    fun regler(r: Reglages) {
        if (r.quotidienne != reglages.quotidienne) plateforme.programmerQuotidienne?.invoke(r.quotidienne)
        espace.reglages = r
        relire()
    }

    // ---- Mises à jour

    /** Version que l'utilisateur ne veut pas voir rappelée pour l'instant. */
    var majPlusTard by mutableStateOf<Version?>(null)
    fun chercherMaj() { plateforme.misesAJour?.let { m -> portee.launch { aCote { m.chercher(seule = false) } } } }
    fun installerMaj() { plateforme.misesAJour?.let { m -> portee.launch { aCote { m.installer() } } } }
    /** Rien ne serait coupé si l'appli s'arrêtait maintenant. */
    val calme: Boolean get() = travail?.isActive != true && !atelier.suivi.value.enCours && etabli.suivi.value.travail == null && !ecritEnFond && conseiller.suivi.value.let { it.enCours.isEmpty() && it.essai == null }

    // ---- Clavier

    /** Un champ de texte a la main. */
    var ecrit by mutableStateOf(false)
    /** Le champ de recherche doit prendre la main. */
    var viserRecherche by mutableStateOf(false)

    fun choisirCle(cle: String) = agir(null) { aCote { espace.choisirCleAcoustId(cle) } }

    fun relierAcoustId() = agir("AcoustID : approuve la demande dans le navigateur") {
        val approuve = plateforme.enFond("Accord AcoustID") {
            espace.clesAcoustId.relier(appareil = "Sillon") { url, code ->
                occupation = "AcoustID : approuve la demande dans le navigateur, code $code"
                plateforme.ouvrir(url)
            }
        }
        if (approuve) message = "AcoustID est relié" else erreur = "La demande n'a pas été approuvée"
    }
}
