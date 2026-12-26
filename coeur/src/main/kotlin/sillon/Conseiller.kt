package sillon

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Ce qu'une interface montre des conseils et de leurs téléchargements. Les ensembles et tables ont pour clé [Conseil.cle]. */
data class SuiviConseils(
    /** Vidéos aimées absentes de la bibliothèque, réponses comprises. Nul tant qu'elles ne sont pas lues. */
    val aimees: List<Conseil>? = null,
    /** Albums entamés, réponses comprises. Nul tant qu'ils ne sont pas cherchés. */
    val albums: List<AlbumConseille>? = null,
    val decisions: Map<String, Decision> = emptyMap(),
    val chercheAimees: Boolean = false,
    val chercheAlbums: Boolean = false,
    val erreurAimees: String? = null,
    val erreurAlbums: String? = null,
    /** Demandés, pas encore réglés. */
    val enCours: Set<String> = emptySet(),
    val acquis: Map<String, File> = emptyMap(),
    val echecs: Map<String, String> = emptyMap(),
    /** Ce qui se passe avant ou entre les téléchargements. */
    val etape: String? = null,
    val fait: Int = 0,
    val total: Int = 0,
    /** Ce que l'utilisateur doit savoir sur les derniers téléchargements. */
    val avis: Set<String> = emptySet(),
    /** Celui dont le son se prépare pour l'essayer. */
    val essai: String? = null,
) {
    val aimeesProposees: List<Conseil> by lazy { aimees.orEmpty().filter { it.cle !in decisions } }
    val albumsProposes: List<AlbumConseille> by lazy { albums.orEmpty().filter { it.conseil.cle !in decisions } }
    /** Les plus récents d'abord. */
    fun ranges(choix: Choix): List<Conseil> = decisions.values.filter { it.choix == choix }.map { it.conseil }.reversed()
}

/**
 * Suggère des morceaux à partir des vidéos aimées et des albums déjà entamés, et télécharge ceux que l'utilisateur choisit.
 * Les vidéos aimées sont seulement lues : rien n'est jamais changé sur YouTube. Chaque méthode longue s'exécute sur le fil appelant.
 */
class Conseiller(
    private val espace: Espace,
    private val outils: Outils,
    val catalogue: Catalogue,
    private val youtube: () -> PlaylistsYoutube = espace::youtube,
    private val albums: () -> ChercheurDAlbums = espace::metadonnees,
    private val fiches: () -> ChercheurDeFiches = espace::metadonnees,
    private val attenteVerrouMs: Long = 2_000,
) {
    private val decisions by lazy { Decisions(espace.donnees) }
    private val etat = MutableStateFlow(SuiviConseils())
    val suivi: StateFlow<SuiviConseils> = etat

    // ---- Réponses

    fun relireDecisions() = etat.update { it.copy(decisions = decisions.toutes()) }
    /** [choix] nul : le conseil est de nouveau proposé. */
    fun decider(c: Conseil, choix: Choix?) { decisions.noter(c, choix); relireDecisions() }

    // ---- Recherche

    private var videosAimees: List<Video>? = null
    private var lues = 0L
    private var vu: List<Morceau>? = null

    /** Met les conseils à jour d'après la bibliothèque. [force] : relit aussi les vidéos aimées, sinon une fois par heure suffit. */
    @Synchronized fun chercher(force: Boolean = false) {
        relireDecisions()
        if (!catalogue.suivi.value.lu || force) catalogue.relire()
        val morceaux = catalogue.suivi.value.morceaux
        val change = morceaux != vu
        val presence = Presence(morceaux, espace.bibliotheque)
        val perimees = force || videosAimees == null || System.currentTimeMillis() - lues > HEURE_MS
        if (change || perimees) chercherAimees(presence, perimees)
        if (change || force || etat.value.erreurAlbums != null) chercherAlbums(morceaux, presence)
        vu = morceaux
        // Ce qui vient d'arriver a quitté les listes : inutile de le signaler encore.
        if (change) etat.update { s -> s.copy(acquis = s.acquis.filterValues { f -> morceaux.none { it.fichier == f } }) }
    }

    private fun chercherAimees(presence: Presence, relire: Boolean) {
        if (relire) {
            etat.update { it.copy(chercheAimees = true, erreurAimees = null) }
            try { videosAimees = youtube().aimees(); lues = System.currentTimeMillis() }
            catch (e: InterruptedException) { etat.update { it.copy(chercheAimees = false) }; throw e }
            catch (e: Exception) { etat.update { it.copy(erreurAimees = expliquer(e)) } }
        }
        val aimees = videosAimees?.map(Conseil::de)?.distinctBy { it.cle }?.filter { presence.de(it) == null }
        etat.update { it.copy(chercheAimees = false, aimees = aimees) }
    }

    private fun chercherAlbums(morceaux: List<Morceau>, presence: Presence) {
        etat.update { it.copy(chercheAlbums = true, erreurAlbums = null) }
        val premiere = etat.value.albums == null
        // Les albums dont on a déjà le plus de morceaux d'abord.
        val entames = morceaux.filter { it.album != null }.groupBy { mots(premierArtiste(it)) to mots(it.album!!) }.values.sortedByDescending { it.size }
        val trouves = ConcurrentHashMap<Int, AlbumConseille>()
        fun liste() = trouves.toSortedMap().values.distinctBy { it.album.id }.toList()
        val chercheur = albums()
        val fils = Executors.newFixedThreadPool(3)
        try {
            entames.mapIndexed { i, memes ->
                fils.submit {
                    val (album, pistes) = chercheur.album(premierArtiste(memes.first()), memes.first().album!!) ?: return@submit
                    val conseille = AlbumConseille(Conseil.de(album), pistes.map { PisteDAlbum(it, presence.de(it)) })
                    // Aucune piste reconnue : ce n'est sans doute pas le bon album.
                    if (conseille.manquantes.isEmpty() || conseille.pistes.all { it.present == null }) return@submit
                    trouves[i] = conseille
                    if (premiere) etat.update { it.copy(albums = liste()) }
                }
            }.forEach { try { it.get() } catch (e: ExecutionException) { throw e.cause ?: e } }
        } catch (e: InterruptedException) { throw e } catch (e: Exception) {
            etat.update { it.copy(erreurAlbums = if (e is ServiceIndisponible) e.message else expliquer(e)) }
        } finally {
            fils.shutdownNow()
            fils.awaitTermination(10, TimeUnit.SECONDS)
            etat.update { it.copy(chercheAlbums = false, albums = if (it.erreurAlbums != null && !premiere) it.albums else liste()) }
        }
    }

    // ---- Téléchargement

    private val file = ConcurrentLinkedQueue<Conseil>()
    private val fil = AtomicReference<Thread>()

    /** Met en file, sans attendre. [telecharger] fait le travail. Un album entier vaut ses pistes manquantes. */
    fun demander(choisis: List<Conseil>) {
        val pistes = choisis.flatMap { c -> if (!c.entier) listOf(c) else etat.value.albums.orEmpty().find { it.conseil.cle == c.cle }?.manquantes.orEmpty() }
        synchronized(file) {
            val nouveaux = pistes.distinctBy { it.cle }.filter { it.cle !in etat.value.enCours && it.cle !in etat.value.acquis }
            file += nouveaux
            etat.update { s -> val cles = nouveaux.map { it.cle }.toSet(); s.copy(enCours = s.enCours + cles, echecs = s.echecs - cles, total = s.total + nouveaux.size) }
        }
    }

    /** Traite la file jusqu'au bout. Sans effet si un autre fil s'en charge déjà. */
    fun telecharger() {
        while (file.isNotEmpty() && fil.compareAndSet(null, Thread.currentThread())) {
            try {
                while (true) traiter(generateSequence { file.poll() }.toList().ifEmpty { break })
            } catch (_: InterruptedException) {
                file.clear()
            } catch (e: Exception) {
                file.clear()
                val raison = expliquer(e)
                etat.update { s -> s.copy(echecs = s.echecs + s.enCours.associateWith { raison }) }
            } finally {
                synchronized(file) {
                    val restent = file.map { it.cle }.toSet()
                    etat.update { it.copy(etape = null, enCours = restent, fait = 0, total = restent.size) }
                }
                fil.set(null)
                Thread.interrupted()
            }
        }
    }

    /** Ce qui est acquis le reste. */
    fun arreter() {
        val actuel = fil.get() ?: return
        etat.update { it.copy(etape = "Arrêt en cours") }
        actuel.interrupt()
    }

    private fun conclure(c: Conseil, r: Resultat) {
        val fichier = (r as? Resultat.Acquis)?.fichier ?: (r as? Resultat.DejaAcquis)?.fichier
        if (fichier != null && c.cle in decisions.toutes()) decider(c, null)
        if (r is Resultat.Acquis) outils.change(r.fichier)
        etat.update { s ->
            s.copy(
                enCours = s.enCours - c.cle, fait = s.fait + 1, etape = null,
                acquis = if (fichier != null) s.acquis + (c.cle to fichier) else s.acquis,
                echecs = if (r is Resultat.Echec) s.echecs + (c.cle to r.raison) else s.echecs,
            )
        }
    }

    private fun traiter(lot: List<Conseil>) {
        fun etape(e: String) = etat.update { it.copy(etape = e) }
        etape("Préparation")
        val avis = outils.preparer(::etape)
        etat.update { it.copy(avis = setOfNotNull(avis)) }
        val dossier = espace.bibliothequeOuverte()
        val videos = trouverVideos(lot)
        val parVideo = videos.entries.groupBy({ it.value.id }, { it.key })
        val chercheur = fiches()
        val connaisseur = albums()
        val recherche = ChercheurDeFiches { video, ecoute ->
            // L'album et la piste sont déjà connus : inutile de les deviner.
            parVideo[video.id]?.firstOrNull { it.album != null }?.let { Trouvaille(connaisseur.fiche(it), sure = true) } ?: chercheur.examiner(video, ecoute)
        }
        val choix = espace.reglages
        while (videos.isNotEmpty()) try {
            Recolte(null, outils.telechargeur, outils.audio, Bibliotheque(dossier), espace.donnees, Options(mp3 = choix.mp3, lrc = choix.lrc), recherche)
                .telecharger(videos.values.distinctBy { it.id }) { id, r -> parVideo[id].orEmpty().forEach { conclure(it, r) } }
            break
        } catch (_: RecolteEnCours) {
            etape("En attente : une récolte ou un scan est en cours")
            Thread.sleep(attenteVerrouMs)
        }
        (chercheur as? Metadonnees)?.avis?.let { nouveaux -> etat.update { it.copy(avis = it.avis + nouveaux) } }
        catalogue.relire()
        // Un album mis de côté puis complété n'a plus rien à y faire.
        etat.value.albums.orEmpty().filter { a -> a.conseil.cle in etat.value.decisions && a.manquantes.all { it.cle in etat.value.acquis } }.forEach { decider(it.conseil, null) }
    }

    /** Une vidéo aimée est déjà là ; une piste d'album se cherche. Ce qui reste introuvable est conclu aussitôt. */
    private fun trouverVideos(lot: List<Conseil>): Map<Conseil, Video> {
        val aChercher = lot.filter { it.video == null }
        val trouvees = ConcurrentHashMap<Conseil, Video>()
        lot.forEach { c -> c.video?.let { trouvees[c] = it } }
        if (aChercher.isEmpty()) return trouvees
        val presence = Presence(catalogue.suivi.value.morceaux, espace.bibliotheque)
        val faits = AtomicInteger()
        fun annoncer() = etat.update { it.copy(etape = "Recherche sur YouTube : ${faits.get()} sur ${aChercher.size}") }
        annoncer()
        val fils = Executors.newFixedThreadPool(3, ::FilArretable)
        try {
            aChercher.map { c ->
                fils.submit {
                    // Arrivé dans la bibliothèque depuis que le conseil est affiché.
                    val present = presence.de(c)?.takeIf { it.exists() }
                    val video = if (present == null) videoDe(c) else null
                    if (video != null) trouvees[c] = video else conclure(c, present?.let(Resultat::DejaAcquis) ?: Resultat.Echec(INTROUVABLE, definitif = false))
                    faits.incrementAndGet(); annoncer()
                }
            }.forEach { try { it.get() } catch (e: ExecutionException) { throw e.cause ?: e } }
        } finally {
            fils.shutdownNow()
            fils.awaitTermination(10, TimeUnit.SECONDS)
        }
        return trouvees
    }

    private fun videoDe(c: Conseil): Video? {
        val nom = "${c.artiste} ${sansRemaster(c.titre)}"
        return listOf(nom, "${c.artiste} ${titreAChercher(c.titre)}", "$nom topic").distinct().firstNotNullOfOrNull { meilleureVideo(c, outils.telechargeur.chercher(it)) }
    }

    // ---- Essai

    /**
     * Le son d'un conseil, gardé hors de la bibliothèque le temps de l'écouter. Null si c'est impossible : [SuiviConseils.echecs] dit pourquoi.
     * S'exécute sur le fil appelant ; l'interrompre y renonce.
     */
    fun essayer(c: Conseil): Morceau? {
        etat.update { it.copy(essai = c.cle, echecs = it.echecs - c.cle) }
        try {
            val raison = try {
                when (val r = arretable { outils.preparer {}; recevoir(c) }) {
                    is Telechargement.Recu -> return Morceau(r.fichier, c.titre, c.artiste, c.album?.titre, piste = c.piste, duree = c.duree, conseil = c)
                    is Telechargement.Rate -> r.raison
                }
            } catch (e: InterruptedException) { throw e } catch (e: Exception) { expliquer(e) }
            etat.update { it.copy(echecs = it.echecs + (c.cle to raison)) }
            return null
        } finally { etat.update { if (it.essai == c.cle) it.copy(essai = null) else it } }
    }

    private fun recevoir(c: Conseil): Telechargement {
        val video = c.video ?: videoDe(c) ?: return Telechargement.Rate(INTROUVABLE, definitif = false)
        val dossier = File(espace.donnees, "essais")
        val gardes = dossier.listFiles().orEmpty().filter { it.isFile }.sortedByDescending { it.lastModified() }
        gardes.find { it.nameWithoutExtension == video.id }?.let { it.setLastModified(System.currentTimeMillis()); return Telechargement.Recu(it) }
        gardes.drop(ESSAIS_GARDES - 1).forEach { it.delete() }
        val chantier = File(dossier, "en-cours").apply { mkdirs() }
        try {
            var sort: Telechargement = Telechargement.Rate("YouTube n'a rien envoyé", definitif = false)
            for (complet in listOf(false, true)) {
                outils.telechargeur.telecharger(listOf(video.id), chantier, mp3 = false, complet) { _, r -> sort = r }
                (sort as? Telechargement.Recu)?.let { recu ->
                    val garde = File(dossier, recu.fichier.name)
                    return if (recu.fichier.renameTo(garde)) Telechargement.Recu(garde) else Telechargement.Rate("Impossible d'écrire $garde", definitif = false)
                }
            }
            return sort
        } finally { chantier.listFiles().orEmpty().filter { it.name.startsWith(video.id) }.forEach { it.delete() } }
    }

    private companion object {
        const val INTROUVABLE = "Introuvable sur YouTube"
        /** Les derniers essais, pour les réécouter sans attendre. */
        const val ESSAIS_GARDES = 5
        const val HEURE_MS = 60 * 60_000L
        fun premierArtiste(m: Morceau) = m.artisteAlbum ?: Fiche(m.titre, m.artiste).dossierArtiste
    }
}
