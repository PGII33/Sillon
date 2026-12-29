package sillon

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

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
    /** La dernière recherche par nom. Nul s'il n'y en a pas. */
    val trouvailles: Trouvailles? = null,
    /** Albums ouverts sans faire partie des autres listes : trouvés par leur nom, ou mis de côté. */
    val ouverts: Map<String, AlbumConseille> = emptyMap(),
    /** Albums dont on cherche les pistes. */
    val charges: Set<String> = emptySet(),
    /** L'artiste ouvert, dans l'onglet Conseillés. */
    val artiste: ArtisteConseille? = null,
) {
    val aimeesProposees: List<Conseil> by lazy { aimees.orEmpty().filter { it.cle !in decisions } }
    val albumsProposes: List<AlbumConseille> by lazy { albums.orEmpty().filter { it.conseil.cle !in decisions } }
    /** Un album dont les pistes sont connues, d'où qu'il vienne. */
    fun album(cle: String?): AlbumConseille? = albums.orEmpty().find { it.conseil.cle == cle } ?: artiste?.sorties?.find { it.conseil.cle == cle } ?: ouverts[cle]
    /** Les plus récents d'abord. */
    fun ranges(choix: Choix): List<Conseil> = decisions.values.filter { it.choix == choix }.map { it.conseil }.reversed()
}

/** Ce qu'une recherche par nom a donné. [videos] : ce que seul YouTube connaît. [erreurs] : les services qui n'ont pas répondu. */
data class Trouvailles(
    val texte: String, val morceaux: List<PisteDAlbum> = emptyList(), val videos: List<PisteDAlbum> = emptyList(), val albums: List<Conseil> = emptyList(), val enCours: Boolean = true, val erreurs: List<String> = emptyList(),
    /** Distingue deux recherches du même texte. */
    internal val jeton: Any = Any(),
)

/** Autant d'essais sont préparés à l'avance : davantage ferait passer pour un robot. */
private const val ESSAIS_PREPARES = 3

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
        // Les essais passaient autrefois par des fichiers.
        File(espace.donnees, "essais").deleteRecursively()
        if (!catalogue.suivi.value.lu || force) catalogue.relire()
        val morceaux = catalogue.suivi.value.morceaux
        val change = morceaux != vu
        val presence = Presence(morceaux, espace.bibliotheque)
        val perimees = force || videosAimees == null || System.currentTimeMillis() - lues > HEURE_MS
        if (change || perimees) chercherAimees(presence, perimees)
        if (change || force || etat.value.erreurAlbums != null) chercherAlbums(morceaux, presence)
        vu = morceaux
        // Ce qui vient d'arriver a quitté les listes : inutile de le signaler encore.
        fun revoir(l: List<PisteDAlbum>) = l.map { it.copy(present = presence.de(it.conseil)) }
        fun revus(a: AlbumConseille) = a.copy(pistes = revoir(a.pistes))
        if (change) etat.update { s ->
            s.copy(
                acquis = s.acquis.filterValues { f -> morceaux.none { it.fichier == f } },
                trouvailles = s.trouvailles?.let { it.copy(morceaux = revoir(it.morceaux), videos = revoir(it.videos)) },
                ouverts = s.ouverts.mapValues { revus(it.value) }, artiste = s.artiste?.let { it.copy(sorties = it.sorties.map(::revus)) },
            )
        }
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

    // ---- Albums ouverts et artistes

    /** Cherche les pistes d'un album, s'il ne les a pas déjà. Rend faux s'il n'existe plus. */
    fun charger(c: Conseil): Boolean {
        if (etat.value.album(c.cle) != null) return true
        etat.update { it.copy(charges = it.charges + c.cle) }
        try {
            val (album, pistes) = albums().pistes(c.album!!) ?: return false
            val presence = Presence(catalogue.suivi.value.morceaux, espace.bibliotheque)
            // Garde la clé de la demande, même si Deezer nomme l'album autrement cette fois.
            etat.update { it.copy(ouverts = it.ouverts + (c.cle to AlbumConseille(c.copy(album = album), pistes.map { p -> PisteDAlbum(p, presence.de(p)) }))) }
            return pistes.isNotEmpty()
        } finally { etat.update { it.copy(charges = it.charges - c.cle) } }
    }

    /**
     * Cherche tout ce que [nom] a sorti, dans [SuiviConseils.artiste]. Un single dont chaque piste figure déjà dans une sortie montrée avant lui n'apprend rien : il est omis.
     * S'exécute sur le fil appelant ; l'interrompre y renonce.
     */
    fun ouvrirArtiste(nom: String) {
        if (etat.value.artiste.let { it?.nom == nom && !it.enCours && it.erreur == null }) return
        var a = ArtisteConseille(nom)
        etat.update { it.copy(artiste = a) }
        fun publier(nouvel: ArtisteConseille) { etat.update { if (it.artiste?.jeton === a.jeton) it.copy(artiste = nouvel) else it }; a = nouvel }
        val fils = Executors.newFixedThreadPool(3, ::FilArretable)
        try {
            val chercheur = albums()
            val sorties = arretable { chercheur.sorties(nom) } ?: return publier(a.copy(erreur = "Artiste inconnu de Deezer"))
            val presence = Presence(catalogue.suivi.value.morceaux, espace.bibliotheque)
            val vues = HashSet<String>()
            sorties.map { fils.submit(Callable { chercheur.pistes(it) }) }.forEach { futur ->
                val (album, pistes) = (try { futur.get() } catch (e: ExecutionException) { throw e.cause ?: e }) ?: return
                val nouvelles = pistes.map { it.cle }.filter(vues::add)
                val conseil = Conseil.de(album)
                if (nouvelles.isNotEmpty() && a.sorties.none { it.conseil.cle == conseil.cle }) publier(a.copy(sorties = a.sorties + AlbumConseille(conseil, pistes.map { PisteDAlbum(it, presence.de(it)) })))
            }
        } catch (e: InterruptedException) { throw e } catch (e: Exception) { publier(a.copy(erreur = if (e is ServiceIndisponible) e.message else expliquer(e))) }
        finally { fils.shutdownNow(); publier(a.copy(enCours = false)) }
    }

    /** Paroles d'un conseil que l'on essaie. Null s'il n'en a pas. */
    fun paroles(c: Conseil): Paroles? = albums().paroles(c)?.let(Paroles::lire)

    // ---- Téléchargement

    private val file = ConcurrentLinkedQueue<Conseil>()
    private val fil = AtomicReference<Thread>()

    /** Met en file, sans attendre. [telecharger] fait le travail. Un album entier vaut ses pistes manquantes. */
    fun demander(choisis: List<Conseil>) {
        val pistes = choisis.flatMap { c -> if (!c.entier) listOf(c) else etat.value.album(c.cle)?.manquantes.orEmpty() }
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
        etat.value.let { s -> s.decisions.keys.mapNotNull(s::album) }.filter { a -> a.manquantes.all { it.cle in etat.value.acquis } }.forEach { decider(it.conseil, null) }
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

    /** Vidéo trouvée pour un conseil déjà préparé : la chercher à nouveau prendrait plusieurs secondes. */
    private val essayees = ConcurrentHashMap<String, Video>()
    /** Un essai demandé pendant sa préparation à l'avance l'attend, au lieu de tout refaire. */
    private val verrous = ConcurrentHashMap<String, ReentrantLock>()
    private val miseEnRoute = ReentrantLock()

    /** La vidéo d'un conseil et l'adresse de son son. */
    private fun source(c: Conseil): Pair<String, String> {
        miseEnRoute.lockInterruptibly()
        try { outils.preparer {} } finally { miseEnRoute.unlock() }
        val verrou = verrous.getOrPut(c.cle) { ReentrantLock() }
        verrou.lockInterruptibly()
        try {
            val video = c.video ?: essayees[c.cle] ?: videoDe(c) ?: throw SonIndisponible(INTROUVABLE)
            essayees[c.cle] = video
            return video.id to outils.telechargeur.adresse(video.id)
        } finally { verrou.unlock() }
    }

    /**
     * Prépare à l'avance l'essai des premiers conseils affichés, pour qu'il démarre aussitôt. Sans rien dire : au premier refus, on s'arrête là,
     * pour ne pas insister auprès de YouTube. S'exécute sur le fil appelant ; l'interrompre y renonce.
     */
    fun preparerEssais(conseils: List<Conseil>) {
        for (c in conseils.take(ESSAIS_PREPARES)) {
            try { arretable { source(c) } } catch (e: InterruptedException) { throw e } catch (_: Exception) { return }
        }
    }

    /**
     * De quoi écouter un conseil sans l'enregistrer. Null si c'est impossible : [SuiviConseils.echecs] dit pourquoi.
     * S'exécute sur le fil appelant ; l'interrompre y renonce.
     */
    fun essayer(c: Conseil): Morceau? {
        etat.update { it.copy(essai = c.cle, echecs = it.echecs - c.cle) }
        try {
            val raison = try {
                return arretable {
                    val (video, adresse) = source(c)
                    Morceau(File(video), c.titre, c.artiste, c.album?.titre, piste = c.piste, duree = c.duree, conseil = c, adresse = adresse)
                }
            } catch (e: InterruptedException) { throw e } catch (e: Exception) { expliquer(e) }
            etat.update { it.copy(echecs = it.echecs + (c.cle to raison)) }
            return null
        } finally { etat.update { if (it.essai == c.cle) it.copy(essai = null) else it } }
    }

    // ---- Recherche par nom

    /**
     * Cherche des musiques à acquérir, dans [SuiviConseils.trouvailles] : sur Deezer d'abord, aux étiquettes sûres, puis sur YouTube, qui connaît le reste.
     * Une nouvelle recherche remplace la précédente. S'exécute sur le fil appelant ; l'interrompre y renonce.
     */
    fun chercherMusique(texte: String) {
        val voulu = texte.trim()
        var r = Trouvailles(voulu)
        etat.update { it.copy(trouvailles = r) }
        fun publier(nouvelles: Trouvailles) { etat.update { if (it.trouvailles?.jeton === r.jeton) it.copy(trouvailles = nouvelles) else it }; r = nouvelles }
        val presence = Presence(catalogue.suivi.value.morceaux, espace.bibliotheque)
        fun pistes(l: List<Conseil>, sauf: List<PisteDAlbum> = emptyList()) = l.distinctBy { it.cle }.filter { c -> sauf.none { it.conseil.cle == c.cle } }.map { PisteDAlbum(it, presence.de(it)) }
        val pannes = LinkedHashSet<String>()
        fun <T> tenter(action: () -> List<T>): List<T> = try { arretable(action) } catch (e: InterruptedException) { throw e } catch (e: Exception) { pannes += expliquer(e); emptyList() }
        try {
            publier(r.copy(morceaux = pistes(tenter { albums().chercher(voulu) })))
            publier(r.copy(albums = tenter { albums().chercherAlbums(voulu) }.map(Conseil::de).distinctBy { it.cle }))
            publier(r.copy(videos = pistes(tenter { outils.preparer {}; outils.telechargeur.chercher(voulu) }.map(Conseil::de), r.morceaux)))
        } finally { publier(r.copy(enCours = false, erreurs = pannes.toList())) }
    }

    fun oublierRecherche() = etat.update { it.copy(trouvailles = null) }

    private companion object {
        const val INTROUVABLE = "Introuvable sur YouTube"
        const val HEURE_MS = 60 * 60_000L
        fun premierArtiste(m: Morceau) = m.artisteAlbum ?: Fiche(m.titre, m.artiste).dossierArtiste
    }
}
