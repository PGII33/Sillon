package sillon

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.atomic.AtomicReference

data class Sort(val titre: String, val resultat: Resultat)

/** Ce qu'une interface montre d'une récolte. */
data class Suivi(
    val enCours: Boolean = false,
    /** Ce qui se passe avant les téléchargements, ou pendant l'arrêt. */
    val etape: String? = null,
    /** Nombre de vidéos, connu une fois les playlists lues. */
    val total: Int? = null,
    /** Du plus récent au plus ancien. */
    val sorts: List<Sort> = emptyList(),
    /** Attend [Atelier.repondre]. */
    val question: Question? = null,
    val bilan: Bilan? = null,
    /** Pourquoi la récolte s'est arrêtée avant la fin. */
    val erreur: String? = null,
    val avis: List<String> = emptyList(),
)

/** Les programmes externes, propres à chaque système. */
interface Outils {
    val telechargeur: Telechargeur
    val audio: OutilsAudio
    /** Met les programmes en état de marche. Rend un avis à montrer, ou null. */
    fun preparer(etape: (String) -> Unit): String? = null
    /** Comme [preparer], quand seul [audio] va servir. */
    fun preparerAudio() {}
    /** Un morceau de la bibliothèque vient d'apparaître, de changer ou de disparaître. */
    fun change(fichier: File) {}
}

/** Mène une récolte à la fois pour une interface graphique, et la rend visible par [suivi]. */
class Atelier(
    private val espace: Espace,
    private val outils: Outils,
    private val youtube: () -> PlaylistsYoutube = espace::youtube,
    private val fiches: () -> ChercheurDeFiches = espace::metadonnees,
) {
    private val etat = MutableStateFlow(Suivi())
    val suivi: StateFlow<Suivi> = etat
    private val reponses = SynchronousQueue<Pair<Reponse, Boolean>>()
    private val fil = AtomicReference<Thread>()

    /**
     * Récolte jusqu'au bout, sur le fil appelant. Rend vrai si elle est allée à son terme, erreur comprise.
     * [seule] : personne n'est là pour répondre, les vidéos douteuses attendront.
     */
    fun recolter(seule: Boolean = false, toutReessayer: Boolean = false): Boolean {
        if (!fil.compareAndSet(null, Thread.currentThread())) return true
        etat.value = Suivi(enCours = true, etape = "Préparation")
        var recherche: ChercheurDeFiches? = null
        var arretee = false
        try {
            val avis = outils.preparer { e -> etat.update { it.copy(etape = e) } }
            etat.update { it.copy(etape = "Lecture des playlists", avis = listOfNotNull(avis)) }
            val dossier = espace.bibliothequeOuverte()
            val choix = espace.reglages
            recherche = fiches()
            // Une réponse pour toutes ne vaut que pour le même genre de question.
            val memesReponses = HashMap<Class<out Question>, Reponse>()
            val bilan = Recolte(
                youtube(), outils.telechargeur, outils.audio, Bibliotheque(dossier), espace.donnees,
                Options(mp3 = choix.mp3, lrc = choix.lrc, toutReessayer = toutReessayer), recherche,
            ).lancer(
                espace.sources.toutes(),
                demander = { question ->
                    if (seule) Reponse.LAISSER else memesReponses[question.javaClass] ?: run {
                        etat.update { it.copy(question = question) }
                        val (reponse, pourToutes) = reponses.take()
                        etat.update { it.copy(question = null) }
                        if (pourToutes) memesReponses[question.javaClass] = reponse
                        reponse
                    }
                },
                suivi = { titre, r ->
                    if (r is Resultat.Acquis) outils.change(r.fichier)
                    etat.update { it.copy(etape = null, sorts = listOf(Sort(titre, r)) + it.sorts) }
                },
                annoncer = { total -> etat.update { it.copy(total = total, etape = null) } },
            )
            etat.update { it.copy(bilan = bilan) }
        } catch (_: InterruptedException) {
            arretee = true
        } catch (e: Exception) {
            etat.update { it.copy(erreur = expliquer(e)) }
        } finally {
            fil.set(null)
            Thread.interrupted()
            val avis = (recherche as? Metadonnees)?.avis.orEmpty()
            etat.update { it.copy(enCours = false, etape = null, question = null, avis = it.avis + avis) }
        }
        return !arretee
    }

    /** [pourToutes] : même réponse aux questions semblables de cette récolte. */
    fun repondre(reponse: Reponse, pourToutes: Boolean = false) { reponses.offer(reponse to pourToutes) }

    /** Arrête la récolte. Ce qui est acquis le reste, la prochaine reprend la suite. */
    fun arreter() {
        val actuel = fil.get() ?: return
        etat.update { it.copy(etape = "Arrêt en cours") }
        actuel.interrupt()
    }
}
