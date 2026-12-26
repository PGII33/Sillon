package sillon

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption.*
import java.time.Instant
import java.util.concurrent.*
import kotlin.math.abs

/** Ce que l'utilisateur doit trancher avant un téléchargement. */
sealed interface Question {
    val video: Video
    data class TropLongue(override val video: Video) : Question
    data class Ressemble(override val video: Video, val existant: File) : Question
}

enum class Reponse {
    TELECHARGER, LAISSER,
    /** À une [Question.Ressemble] : c'est bien le même morceau, l'entrée peut quitter sa playlist. */
    RETIRER,
}

sealed interface Resultat {
    /** [aCompleter] : aucune métadonnée sûre, seuls titre et artiste viennent de YouTube. */
    data class Acquis(val fichier: File, val aCompleter: Boolean = false) : Resultat
    data class DejaAcquis(val fichier: File) : Resultat
    /** L'utilisateur a refusé, pour cette fois. */
    data object Ecarte : Resultat
    data class Echec(val raison: String, val definitif: Boolean) : Resultat
}

data class Options(
    val mp3: Boolean = false,
    val paralleles: Int = 3,
    /** Retenter aussi les échecs définitifs des récoltes passées. */
    val toutReessayer: Boolean = false,
    /** Retirer des playlists sources les entrées dont le morceau est acquis. */
    val retirer: Boolean = true,
    /** Écrire aussi les paroles dans un fichier .lrc à côté du morceau. */
    val lrc: Boolean = false,
    val dureeMaxSansDemander: Int = 15 * 60,
    val attentesMs: List<Long> = listOf(2_000, 10_000),
)

class RecolteEnCours : Exception("Une récolte est déjà en cours")

/** [resultats] : le sort de chaque vidéo. */
data class Bilan(val resultats: Map<String, Resultat>, val retraits: BilanRetraits)

/** Exécute [action] seul : deux récoltes à la fois se gêneraient. */
fun <T> avecVerrou(donnees: File, action: () -> T): T {
    donnees.mkdirs()
    FileChannel.open(File(donnees, "verrou").toPath(), CREATE, WRITE).use { canal ->
        val verrou = try { canal.tryLock() } catch (_: OverlappingFileLockException) { null }
        (verrou ?: throw RecolteEnCours()).use { return action() }
    }
}

fun historique(donnees: File) = Historique(File(donnees, "retraits.jsonl"))

/**
 * Transforme les entrées des playlists sources, ou des vidéos choisies, en morceaux de la bibliothèque. [youtube] nul : seulement [telecharger].
 * [donnees] garde le journal et les fichiers en cours ; il survit à une interruption.
 */
class Recolte(
    private val youtube: PlaylistsYoutube?,
    private val telechargeur: Telechargeur,
    private val audio: OutilsAudio,
    private val bibliotheque: Bibliotheque,
    private val donnees: File,
    private val options: Options = Options(),
    private val fiches: ChercheurDeFiches = ChercheurDeFiches { _, _ -> null },
) {
    private val attente = File(donnees, "attente")
    private val reservees = HashSet<String>()

    /**
     * [suivi] peut venir de plusieurs fils à la fois.
     * [annoncer] reçoit le nombre de vidéos dès qu'il est connu.
     * Interrompre le fil appelant arrête la récolte et ses programmes ; la suivante reprendra la suite.
     */
    fun lancer(
        sources: List<PlaylistSource>,
        demander: (Question) -> Reponse,
        annoncer: (Int) -> Unit = {},
        suivi: (titre: String, Resultat) -> Unit,
    ): Bilan = avecVerrou(donnees) {
        attente.mkdirs()
        val passage = Passages(donnees).commencer()
        try {
            val historique = historique(donnees)
            val retraits = Retraits(youtube!!, historique)
            val resultats = retraits.use { recolter(youtube, sources, demander, annoncer, suivi, historique, retraits, passage) }
            Bilan(resultats, retraits.bilan()).also { passage.finir(it.retraits) }
        } catch (e: InterruptedException) { throw e } catch (e: Exception) { passage.echouer(expliquer(e)); throw e }
    }

    /** Télécharge des vidéos choisies par l'utilisateur, sans question ni retrait. [suivi] : une fois par vidéo, de plusieurs fils. */
    fun telecharger(videos: List<Video>, suivi: (video: String, Resultat) -> Unit): Map<String, Resultat> = avecVerrou(donnees) {
        attente.mkdirs()
        val passage = Passages(donnees).commencer(choisie = true)
        val connues = videos.associateBy { it.id }
        try {
            acquerirTout(connues.mapValues { it.value.titre }, { connues }, true, { Reponse.TELECHARGER }, Journal(File(donnees, "journal.jsonl"))) { id, r ->
                passage.noter(id, connues.getValue(id).titre, r)
                suivi(id, r)
            }.also { passage.finir(BilanRetraits(0, 0, null)) }
        } catch (e: InterruptedException) { throw e } catch (e: Exception) { passage.echouer(expliquer(e)); throw e }
    }

    private fun recolter(
        youtube: PlaylistsYoutube, sources: List<PlaylistSource>, demander: (Question) -> Reponse, annoncer: (Int) -> Unit, suivi: (String, Resultat) -> Unit,
        historique: Historique, retraits: Retraits, passage: Passages.EnCours,
    ): Map<String, Resultat> {
        val titres = LinkedHashMap<String, String>()
        val entrees = sources.associateWith { youtube.entrees(it.id) }
        entrees.values.flatten().forEach { titres.putIfAbsent(it.video, it.titre) }
        annoncer(titres.size)

        // Coupure entre un retrait et sa note : l'entrée n'est plus dans la playlist, donc il a eu lieu.
        val presentes = entrees.values.flatten().map { it.id }.toSet()
        val lues = sources.map { it.id }.toSet()
        historique.noter(
            historique.tous().filter { it.etat == EtatRetrait.PREVU && it.playlist.id in lues && it.entree !in presentes }
                .map { it.copy(etat = EtatRetrait.FAIT) },
        )
        // Une entrée remise par l'utilisateur reste où elle est.
        val gardees = historique.tous().mapNotNull { it.remise }.toSet()

        fun retirer(video: String, fichier: File) {
            if (!options.retirer) return
            retraits.retirer(entrees.flatMap { (playlist, liste) ->
                liste.filter { it.video == video && it.id !in gardees }
                    .map { Retrait(it.id, playlist, video, it.titre, fichier.path, Instant.now()) }
            })
        }

        return acquerirTout(titres, youtube::details, options.toutReessayer, demander, Journal(File(donnees, "journal.jsonl"))) { video, r ->
            passage.noter(video, titres.getValue(video), r)
            suivi(titres.getValue(video), r)
            when (r) {
                is Resultat.Acquis -> retirer(video, r.fichier)
                is Resultat.DejaAcquis -> retirer(video, r.fichier)
                else -> {}
            }
        }
    }

    /** [titres] : par vidéo. [reessayer] : même les échecs définitifs. [conclu] reçoit le sort de chaque vidéo, une fois. */
    private fun acquerirTout(
        titres: Map<String, String>, details: (List<String>) -> Map<String, Video>, reessayer: Boolean, demander: (Question) -> Reponse, journal: Journal,
        conclu: (String, Resultat) -> Unit,
    ): Map<String, Resultat> {
        val resultats = ConcurrentHashMap<String, Resultat>()
        fun conclure(video: String, r: Resultat) {
            when (r) {
                is Resultat.Acquis -> journal.noter(Avancement(video, Etat.ACQUIS, fichier = r.fichier.path, aCompleter = r.aCompleter))
                is Resultat.Echec -> journal.noter(Avancement(video, if (r.definitif) Etat.ECHEC_DEFINITIF else Etat.ECHEC, raison = r.raison))
                else -> {}
            }
            resultats[video] = r
            conclu(video, r)
        }

        // 1. Ce que les récoltes passées ont déjà réglé.
        val nouvelles = titres.keys.filter { video ->
            val passe = journal[video] ?: return@filter true
            val fichier = passe.fichier?.let(::File)
            when {
                // Coupure entre la mise en place du fichier et sa note : le fichier est bon.
                passe.etat == Etat.RANGEMENT && fichier!!.exists() -> conclure(video, Resultat.Acquis(fichier, passe.aCompleter))
                passe.etat == Etat.ACQUIS && fichier!!.exists() -> conclure(video, Resultat.DejaAcquis(fichier))
                passe.etat == Etat.ECHEC_DEFINITIF && !reessayer ->
                    conclure(video, Resultat.Echec(passe.raison.orEmpty(), definitif = true))
                else -> return@filter true
            }
            false
        }

        // 2. Les vidéos que YouTube ne montre plus, puis les questions, toutes posées avant de commencer.
        val visibles = details(nouvelles)
        val aFaire = nouvelles.mapNotNull { id ->
            val video = visibles[id]
            if (video == null) conclure(id, Resultat.Echec("Vidéo privée ou supprimée", definitif = true))
            video
        }.filter { video ->
            val questions = listOfNotNull(
                Question.TropLongue(video).takeIf { video.duree > options.dureeMaxSansDemander },
                bibliotheque.ressemblance(deduire(video.titre, video.chaine))?.let { Question.Ressemble(video, it) },
            )
            val refus = questions.firstNotNullOfOrNull { q -> demander(q).takeIf { it != Reponse.TELECHARGER }?.let { q to it } }
            if (refus != null) {
                val (question, reponse) = refus
                if (reponse == Reponse.RETIRER && question is Question.Ressemble) {
                    // L'utilisateur reconnaît son morceau : il est acquis, sans rien télécharger.
                    journal.noter(Avancement(video.id, Etat.ACQUIS, fichier = question.existant.path))
                    conclure(video.id, Resultat.DejaAcquis(question.existant))
                } else conclure(video.id, Resultat.Ecarte)
            }
            refus == null
        }

        // 3. Téléchargements, puis nouvelles tentatives espacées pour ce qui peut encore réussir.
        val parId = aFaire.associateBy { it.id }
        var restantes = aFaire.map { it.id }.filterNot { id ->
            // Fichier complet laissé par une récolte interrompue.
            val laisse = attente.listFiles()?.find { it.nameWithoutExtension == id && it.extension in setOf("opus", "m4a", "mp3") }
            laisse != null && (laisse.extension == "mp3") == options.mp3 &&
                (acquerir(parId.getValue(id), laisse, journal) as? Resultat.Acquis)?.let { conclure(id, it) } != null
        }
        val aConfirmer = ConcurrentHashMap.newKeySet<String>()
        for (essai in 0..options.attentesMs.size) {
            if (restantes.isEmpty()) break
            if (essai > 0) Thread.sleep(options.attentesMs[essai - 1])
            val dernier = essai == options.attentesMs.size
            // Les refus passagers cèdent à un second essai rapide ; la méthode complète, lente, sert à confirmer un échec.
            val complets = if (dernier) restantes.toSet() else aConfirmer.toSet()
            restantes = telechargerTout(restantes, complets) { id, r ->
                val resultat = when (r) {
                    is Telechargement.Recu -> acquerir(parId.getValue(id), r.fichier, journal)
                    is Telechargement.Rate -> Resultat.Echec(r.raison, r.definitif)
                }
                val definitif = resultat is Resultat.Echec && resultat.definitif
                if (definitif) aConfirmer += id
                val fini = resultat is Resultat.Acquis || dernier || definitif && id in complets
                if (fini) conclure(id, resultat)
                fini
            }
        }
        attente.listFiles()?.filter { f -> resultats[f.name.substringBefore('.')] is Resultat.Acquis }?.forEach { it.delete() }
        return titres.keys.associateWith { resultats.getValue(it) }
    }

    /** Rend les vidéos à réessayer. Petits lots : peu de démarrages de yt-dlp, et des fils toujours occupés. */
    private fun telechargerTout(videos: List<String>, complets: Set<String>, traiter: (String, Telechargement) -> Boolean): List<String> {
        val fils = Executors.newFixedThreadPool(options.paralleles, ::FilArretable)
        val aRefaire = ConcurrentLinkedQueue<String>()
        try {
            val taille = (videos.size / options.paralleles).coerceIn(1, 5)
            val lots = videos.groupBy { it in complets }.flatMap { (complet, ids) -> ids.chunked(taille).map { complet to it } }.map { (complet, lot) ->
                fils.submit {
                    telechargeur.telecharger(lot, attente, options.mp3, complet) { id, r -> if (!traiter(id, r)) aRefaire += id }
                }
            }
            lots.forEach { try { it.get() } catch (e: ExecutionException) { throw e.cause ?: e } }
        } finally {
            fils.shutdownNow()
            fils.awaitTermination(10, TimeUnit.SECONDS)
        }
        return videos.filter { it in aRefaire }
    }

    /** Vérifie, tague et range. Rien n'entre dans la bibliothèque avant d'être vérifié. */
    private fun acquerir(video: Video, fichier: File, journal: Journal): Resultat {
        val ecoute = audio.ecouter(fichier)
        val duree = ecoute?.duree
        if (duree == null || abs(duree - video.duree) > maxOf(3.0, video.duree * 0.02)) {
            fichier.delete()
            return Resultat.Echec(
                if (duree == null) "Fichier audio illisible" else "Fichier incomplet : ${duree.toInt()} s au lieu de ${video.duree} s", definitif = false,
            )
        }
        val trouvee = fiches.chercher(video, ecoute)
        val aCompleter = trouvee?.provisoire ?: true
        val fiche = (trouvee ?: deduire(video.titre, video.chaine).let { Fiche(it.titre, it.artiste) })
            .copy(commentaire = "https://youtu.be/${video.id}")
        val tague = File(attente, "${video.id}.tags.${fichier.extension}")
        var place: File? = null
        return try {
            audio.copierAvecTags(fichier, tague, fiche)
            place = synchronized(reservees) { bibliotheque.place(fiche, fichier.extension, reservees).also { reservees += it.path } }
            journal.noter(Avancement(video.id, Etat.RANGEMENT, fichier = place.path, aCompleter = aCompleter))
            bibliotheque.ranger(tague, place)
            if (options.lrc && fiche.paroles?.startsWith("[") == true) File(place.path.removeSuffix(place.extension) + "lrc").writeText(fiche.paroles)
            Resultat.Acquis(place, aCompleter = aCompleter)
        } catch (e: IOException) {
            Resultat.Echec("Rangement impossible : ${e.message}", definitif = false)
        } finally {
            tague.delete()
            place?.let { synchronized(reservees) { reservees -= it.path } }
        }
    }
}
