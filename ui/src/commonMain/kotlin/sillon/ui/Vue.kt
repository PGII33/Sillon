package sillon.ui

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow
import sillon.*
import java.io.File
import java.io.IOException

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
    /** Null si le système ne propose pas de récolte quotidienne ici. */
    val programmerQuotidienne: ((Boolean) -> Unit)?
}

enum class Ecran { Playlists, Historique }

/** État de l'interface. Vit aussi longtemps que l'appli, pas seulement que la fenêtre. */
class Vue(val espace: Espace, val atelier: Atelier, val plateforme: Plateforme) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Sous-écran ouvert, ou null pour les onglets. */
    var ecran by mutableStateOf<Ecran?>(null)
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
    var connecte by mutableStateOf(false); private set
    var sources by mutableStateOf(emptyList<PlaylistSource>()); private set
    var bibliotheque by mutableStateOf<File?>(null); private set
    var reglages by mutableStateOf(Reglages()); private set
    var cleAcoustId by mutableStateOf(false); private set
    var acoustIdRelie by mutableStateOf(false); private set

    init { relire() }

    fun relire() {
        client = espace.clientPresent
        connecte = espace.connecte
        sources = espace.sources.toutes()
        bibliotheque = espace.bibliotheque
        reglages = espace.reglages
        cleAcoustId = espace.clesAcoustId.application != null
        acoustIdRelie = espace.clesAcoustId.utilisateur != null
    }

    private fun agir(quoi: String?, action: suspend () -> Unit) {
        if (occupation != null) return
        occupation = quoi
        travail = portee.launch {
            try { action() } catch (e: CancellationException) { throw e } catch (e: IOException) {
                erreur = "Réseau ou fichier inaccessible : ${e.message ?: e.javaClass.simpleName}"
            } catch (e: Exception) { erreur = e.message ?: e.javaClass.simpleName } finally { occupation = null; relire() }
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
        ecran = Ecran.Playlists
        agir("Lecture de tes playlists") { playlists = aCote { espace.youtube().miennes() } }
    }

    fun activer(p: Playlist, active: Boolean) {
        if (active) espace.sources.activer(PlaylistSource(p.id, p.titre)) else espace.sources.desactiver(p.id)
        relire()
    }

    fun ouvrirHistorique() {
        ecran = Ecran.Historique
        retraits = null
        agir(null) { retraits = lireRetraits() }
    }

    private suspend fun lireRetraits() = aCote { espace.historique().tous().filter { it.etat != EtatRetrait.PREVU }.reversed() }

    fun remettre(r: Retrait) = agir("Retour dans « ${r.playlist.titre} »") {
        aCote { avecVerrou(espace.donnees) { espace.historique().remettre(r.video, espace.youtube()) } }
        retraits = lireRetraits()
        message = "« ${r.titre} » est de retour dans sa playlist"
    }

    fun regler(r: Reglages) {
        if (r.quotidienne != reglages.quotidienne) plateforme.programmerQuotidienne?.invoke(r.quotidienne)
        espace.reglages = r
        relire()
    }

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
