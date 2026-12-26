package sillon

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

data class Rangement(val fichier: File, val vers: File)

/** Ce qu'une interface montre de la bibliothèque et du travail en cours sur elle. */
data class SuiviBibliotheque(
    /** Ce qui se passe, ou null au repos. */
    val travail: String? = null,
    val fait: Int = 0,
    val total: Int? = null,
    /** Faux tant que les résultats gardés sur disque n'ont pas été relus. */
    val lue: Boolean = false,
    /** Morceaux déjà scannés et inchangés depuis. */
    val connus: Int = 0,
    val nonReconnus: Int = 0,
    /** Les sûres d'abord. */
    val propositions: List<Proposition> = emptyList(),
    val aReparer: List<Proposition> = emptyList(),
    val doublons: List<List<Proposition>> = emptyList(),
    /** Ceux que l'utilisateur ne veut plus voir signalés. */
    val doublonsIgnores: List<List<Proposition>> = emptyList(),
    /** Nul tant que [Etabli.chercherRangements] n'a pas été demandé. */
    val rangements: List<Rangement>? = null,
    val retouches: List<Retouche> = emptyList(),
    /** Fichiers qu'on ne peut réparer qu'en perdant leur vidéo. */
    val avecVideo: List<File> = emptyList(),
    /** Résultat du dernier travail. */
    val bilan: String? = null,
    /** Fichiers laissés tels quels par le dernier travail, services en panne. */
    val remarques: List<String> = emptyList(),
    val erreur: String? = null,
) {
    /** Celles qu'[Etabli.appliquerSures] écrira. Un fichier à la fausse extension doit d'abord être réparé. */
    val pretes: List<Proposition> get() = propositions.filter { it.prete }
}

/** S'applique sans rien demander. */
val Proposition.prete: Boolean get() = cible == null && changements.any(::coche)
/** Peut recevoir ses métadonnées : un fichier à la fausse extension doit d'abord être réparé. */
val Proposition.applicable: Boolean get() = cible == null && changements.isNotEmpty()

/**
 * Travaille sur les morceaux existants pour une interface graphique, une tâche à la fois, et la rend visible par [suivi].
 * Chaque tâche s'exécute jusqu'au bout sur le fil appelant.
 */
class Etabli(
    private val espace: Espace,
    private val outils: Outils,
    private val fiches: () -> ChercheurDeFiches = espace::metadonnees,
) {
    private val etat = MutableStateFlow(SuiviBibliotheque())
    val suivi: StateFlow<SuiviBibliotheque> = etat
    private val fil = AtomicReference<Thread>()
    @Volatile private var arret = false
    @Volatile private var interruptible = false

    /** Relit les résultats gardés sur disque, sans rien chercher. */
    fun relire() = travailler(null) { _, _ -> null }

    fun scanner() = travailler("Scan", preparer = true, lecture = true) { dossier, propositions ->
        val recherche = fiches()
        val bilan = Scan(Bibliotheque(dossier), espace.exclusions, outils.audio, recherche, propositions)
            .lancer(annoncer = { total -> etat.update { it.copy(total = total) } }) { fait, total, _ -> avancer(fait, total) }
        val avis = (recherche as? Metadonnees)?.avis.orEmpty()
        etat.update { it.copy(remarques = avis.map { a -> "$a." }) }
        if (bilan.lus == 0) "Rien de nouveau depuis le dernier scan" else "${morceaux(bilan.lus)} ${pluriel(bilan.lus, "scanné")}"
    }

    /** Applique ce qui est coché dans les propositions sûres. Le reste attend toujours un avis. */
    fun appliquerSures() = travailler("Écriture des métadonnées", preparer = true) { dossier, propositions ->
        val sures = propositions.enAttente().filter { it.prete }
        val r = retouches(dossier, propositions)
        passer(sures, { it.fichier }) { r.appliquer(it, garderReste = true).vers }.let { "${morceaux(it)} ${pluriel(it, "complété")}" }
    }

    /** L'utilisateur accepte tout d'un coup, correspondances douteuses et corrections comprises. */
    fun toutAppliquer() = travailler("Écriture des métadonnées", preparer = true) { dossier, propositions ->
        val r = retouches(dossier, propositions)
        passer(propositions.enAttente().filter { it.applicable }, { it.fichier }) { r.appliquer(it, it.changements).vers }.let { "${morceaux(it)} ${pluriel(it, "modifié")}" }
    }

    /** L'avis de l'utilisateur sur un morceau : [changements] vide pour tout écarter. */
    fun trancher(p: Proposition, changements: List<Changement>) = travailler("Écriture des métadonnées", preparer = changements.isNotEmpty()) { dossier, propositions ->
        val r = retouches(dossier, propositions)
        if (changements.isEmpty()) r.classer(p.fichier) else passer(listOf(p), { it.fichier }) { r.appliquer(it, changements).vers }
        null
    }

    /** [abandonnerVideo] : ne traite que ceux qui contiennent une vidéo, et accepte de la perdre. */
    fun reparer(abandonnerVideo: Boolean = false) = travailler("Réparation", preparer = true) { dossier, propositions ->
        val videos = etat.value.avecVideo.toSet()
        etat.update { it.copy(avecVideo = emptyList()) }
        val r = retouches(dossier, propositions)
        val choisis = propositions.connus().filter { it.cible != null && (!abandonnerVideo || it.fichier in videos) }
        passer(choisis, { it.fichier }) { p ->
            try { r.reparer(p.fichier, abandonnerVideo).vers } catch (_: VideoPerdue) {
                etat.update { it.copy(avecVideo = it.avecVideo + p.fichier) }
                null
            }
        }.let { "${morceaux(it)} ${pluriel(it, "réparé")}" }
    }

    /** Cherche les morceaux qui seraient mieux rangés, sans rien déplacer. */
    fun chercherRangements() = travailler("Lecture des étiquettes", preparer = true, lecture = true) { dossier, propositions ->
        val r = retouches(dossier, propositions)
        val tous = Bibliotheque(dossier).morceaux(espace.exclusions)
        val reservees = HashSet<String>()
        val trouves = tous.mapIndexedNotNull { i, f ->
            if (Thread.interrupted()) throw InterruptedException()
            avancer(i + 1, tous.size)
            r.placeIdeale(f, reservees)?.let { reservees += it.path; Rangement(f, it) }
        }
        etat.update { it.copy(rangements = trouves) }
        null
    }

    fun ranger(choisis: List<Rangement>) = travailler("Rangement") { dossier, propositions ->
        val r = retouches(dossier, propositions)
        passer(choisis, { it.fichier }) { choix ->
            r.deplacer(choix.fichier, choix.vers).vers.also { etat.update { s -> s.copy(rangements = s.rangements?.minus(choix)) } }
        }.let { "${morceaux(it)} ${pluriel(it, "rangé")}" }
    }

    /** Efface un exemplaire d'un morceau en double, jamais le dernier. Annulable comme une retouche. */
    fun supprimerDoublon(fichier: File) = travailler("Suppression") { dossier, propositions ->
        val r = retouches(dossier, propositions)
        val garde = propositions.doublons().find { g -> g.any { it.fichier == fichier } }?.map { it.fichier }?.firstOrNull { it != fichier && it.exists() }
        passer(listOf(fichier), { it }) { r.supprimer(it, garde ?: throw RetoucheRefusee("${it.name} n'est plus en double")).fichier }
            .let { if (it > 0) "Supprimé. Annulable pendant 90 jours dans Modifications faites" else null }
    }

    /** [ignorer] faux : le doublon est de nouveau signalé. Immédiat, même pendant un travail. */
    fun ignorerDoublon(groupe: List<Proposition>, ignorer: Boolean) {
        espace.doublonsIgnores.noter(groupe, ignorer)
        etat.update { s -> trierDoublons(s.doublons + s.doublonsIgnores).let { (ignores, signales) -> s.copy(doublons = signales, doublonsIgnores = ignores) } }
    }

    private fun trierDoublons(tous: List<List<Proposition>>) = tous.sortedBy { it.first().fichier }.partition(espace.doublonsIgnores::contains)

    /** De la plus récente à la plus ancienne : un morceau retouché deux fois revient à son origine. */
    fun annuler(choisies: List<Retouche>) = travailler("Annulation") { dossier, propositions ->
        val r = retouches(dossier, propositions)
        val ids = choisies.map { it.id }.toSet()
        passer(r.annulables().filter { it.id in ids }, { it.vers }) { r.annuler(it); it.fichier }
            .let { "$it ${pluriel(it, "modification")} ${pluriel(it, "annulée")}" }
    }

    /** Pochette d'un morceau, à demander hors du fil de l'interface. */
    fun pochette(fichier: File): ByteArray? {
        if (!fichier.exists()) return null
        outils.preparerAudio()
        return outils.audio.pochette(fichier)
    }

    /** Paroles d'un morceau : les siennes, ou celles du fichier .lrc voisin si elles sont mieux calées. À demander hors du fil de l'interface. */
    fun paroles(fichier: File): Paroles? {
        if (!fichier.exists()) return null
        outils.preparerAudio()
        val siennes = outils.audio.lire(fichier)?.tags?.get(Champ.PAROLES)?.let(Paroles::lire)
        if (siennes?.calees == true) return siennes
        val voisines = File(fichier.path.removeSuffix(fichier.extension) + "lrc").takeIf { it.exists() }?.let { Paroles.lire(it.readText()) }
        return voisines?.takeIf { it.calees || siennes == null } ?: siennes
    }

    /** Ce qui est fait le reste. Une écriture en cours va toujours à son terme. */
    fun arreter() {
        val actuel = fil.get() ?: return
        arret = true
        etat.update { it.copy(travail = "Arrêt en cours") }
        if (interruptible) actuel.interrupt()
    }

    private fun retouches(dossier: File, propositions: Propositions) = espace.retouches(Bibliotheque(dossier), outils.audio, propositions)

    private fun avancer(fait: Int, total: Int) = etat.update { it.copy(fait = maxOf(it.fait, fait), total = total) }

    /** Rend le nombre de réussites. [action] rend l'emplacement final, ou null si le fichier n'a pas été touché. */
    private fun <T> passer(liste: List<T>, fichier: (T) -> File, action: (T) -> File?): Int {
        var reussis = 0
        for ((i, element) in liste.withIndex()) {
            if (arret) break
            avancer(i, liste.size)
            val avant = fichier(element)
            try {
                val apres = action(element) ?: continue
                reussis++
                outils.change(apres)
                if (apres != avant) outils.change(avant)
            } catch (e: RetoucheRefusee) { refuser(e.message!!) } catch (e: IOException) { refuser("${avant.name} : ${e.message}") }
        }
        return reussis
    }

    private fun refuser(raison: String) = etat.update { it.copy(remarques = it.remarques + "$raison.") }

    /** [lecture] : rien n'est écrit dans la bibliothèque, on peut tout couper net. [travail] nul : assez rapide pour ne rien montrer. */
    private fun travailler(travail: String?, preparer: Boolean = false, lecture: Boolean = false, action: (File, Propositions) -> String?) {
        if (!fil.compareAndSet(null, Thread.currentThread())) return
        arret = false
        interruptible = lecture
        if (travail != null) etat.update { it.copy(travail = travail, fait = 0, total = null, bilan = null, remarques = emptyList(), erreur = null) }
        try {
            val dossier = espace.bibliotheque ?: throw IOException("aucun dossier de musique choisi")
            if (travail != null) {
                if (!dossier.isDirectory) throw IOException("le dossier $dossier est introuvable")
                if (preparer) outils.preparerAudio()
                val bilan = avecVerrou(espace.donnees) { action(dossier, espace.propositions()) }
                etat.update { it.copy(bilan = bilan) }
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            etat.update { it.copy(erreur = expliquer(e)) }
        } finally {
            interruptible = false
            Thread.interrupted()
            // Une récolte peut tenir le verrou : la lecture des propositions s'en passe, celle des retouches non.
            val propositions = espace.propositions()
            val connus = propositions.connus()
            val annulables = espace.bibliotheque?.let { dossier ->
                try { avecVerrou(espace.donnees) { retouches(dossier, propositions).annulables() } } catch (_: Exception) { null }
            }
            val (ignores, signales) = trierDoublons(propositions.doublons())
            etat.update { s ->
                s.copy(
                    travail = null, lue = true, connus = connus.size, nonReconnus = connus.count { it.note != null },
                    propositions = propositions.enAttente().sortedWith(compareBy({ !it.sure }, { it.fichier })),
                    aReparer = connus.filter { it.cible != null }, doublons = signales, doublonsIgnores = ignores,
                    rangements = s.rangements?.filter { it.fichier.exists() }, retouches = annulables ?: s.retouches,
                )
            }
            fil.set(null)
        }
    }

    private companion object {
        fun morceaux(n: Int) = if (n < 2) "$n morceau" else "$n morceaux"
        fun pluriel(n: Int, mot: String) = if (n < 2) mot else mot + "s"
    }
}
