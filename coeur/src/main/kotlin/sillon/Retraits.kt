package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class EtatRetrait { PREVU, FAIT, REMIS }

/** Retrait d'une [entree], avec de quoi la remettre. [remise] : l'entrée créée en la remettant. */
data class Retrait(
    val entree: String,
    val playlist: PlaylistSource,
    val video: String,
    val titre: String,
    val fichier: String,
    val date: Instant,
    val etat: EtatRetrait = EtatRetrait.PREVU,
    val remise: String? = null,
)

/** Tous les retraits, du plus ancien au plus récent. */
class Historique(fichier: File) {
    private val lignes = LignesSures(fichier)
    private val retraits = LinkedHashMap<String, Retrait>()

    init {
        lignes.lire {
            Retrait(
                it.texte("entree")!!, PlaylistSource(it.texte("playlist")!!, it.texte("titrePlaylist")!!), it.texte("video")!!,
                it.texte("titre")!!, it.texte("fichier")!!, Instant.parse(it.texte("date")!!),
                EtatRetrait.valueOf(it.texte("etat")!!), it.texte("remise"),
            )
        }.forEach { retraits[it.entree] = it }
    }

    @Synchronized fun tous(): List<Retrait> = retraits.values.toList()

    @Synchronized fun noter(nouveaux: List<Retrait>) {
        lignes.ajouter(nouveaux.map { r ->
            buildJsonObject {
                put("entree", r.entree); put("playlist", r.playlist.id); put("titrePlaylist", r.playlist.titre)
                put("video", r.video); put("titre", r.titre); put("fichier", r.fichier)
                put("date", r.date.toString()); put("etat", r.etat.name)
                r.remise?.let { put("remise", it) }
            }
        })
        nouveaux.forEach { retraits[it.entree] = it }
    }

    /** Remet la vidéo dans chaque playlist d'où elle a été retirée. Rend les retraits annulés. */
    fun remettre(video: String, youtube: PlaylistsYoutube): List<Retrait> =
        tous().filter { it.video == video && it.etat == EtatRetrait.FAIT }
            // Une vidéo en double dans une playlist n'y est remise qu'une fois.
            .groupBy { it.playlist.id }.values.flatMap { memes ->
                val nouvelle = youtube.ajouter(memes.first().playlist.id, video)
                memes.map { it.copy(etat = EtatRetrait.REMIS, remise = nouvelle) }.also(::noter)
            }
}

/**
 * Retire les entrées une par une, à côté des téléchargements.
 * Un retrait manqué n'a pas besoin d'être mémorisé : à la récolte suivante, l'entrée est toujours
 * dans sa playlist et son morceau est déjà acquis, donc elle est retirée sans rien télécharger.
 */
internal class Retraits(private val youtube: PlaylistsYoutube, private val historique: Historique) : AutoCloseable {
    private val fil = Executors.newSingleThreadExecutor()
    private val faits = AtomicInteger()
    private val manques = AtomicInteger()
    @Volatile private var raison: String? = null
    @Volatile private var arrete = false

    /** À n'appeler que pour un morceau acquis. */
    fun retirer(retraits: List<Retrait>) {
        if (retraits.isEmpty()) return
        historique.noter(retraits)
        retraits.forEach { r -> fil.execute { executer(r) } }
    }

    private fun executer(r: Retrait) {
        if (arrete) { manques.incrementAndGet(); return }
        try {
            youtube.retirer(r.entree)
            historique.noter(listOf(r.copy(etat = EtatRetrait.FAIT)))
            faits.incrementAndGet()
        } catch (e: Exception) {
            manques.incrementAndGet()
            raison = e.message ?: e.javaClass.simpleName
            // Inutile d'insister : les retraits suivants échoueraient aussi.
            if (e is QuotaEpuise || e is ConnexionRequise || e !is ErreurYoutube && e !is IOException) arrete = true
        }
    }

    fun bilan() = BilanRetraits(faits.get(), manques.get(), raison)

    /** Attend la fin des retraits demandés. */
    override fun close() {
        fil.shutdown()
        if (!fil.awaitTermination(10, TimeUnit.MINUTES)) fil.shutdownNow()
    }
}

/** [manques] : retraits à refaire à la prochaine récolte, avec la dernière [raison] rencontrée. */
data class BilanRetraits(val faits: Int, val manques: Int, val raison: String?)
