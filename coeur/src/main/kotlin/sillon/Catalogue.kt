package sillon

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.*
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Un morceau de la bibliothèque, tel qu'on le montre et qu'on l'écoute. [duree] en secondes, 0 si inconnue. [video] : d'où Sillon l'a récolté. */
data class Morceau(
    val fichier: File, val titre: String, val artiste: String, val album: String? = null, val artisteAlbum: String? = null,
    val piste: Int? = null, val duree: Int = 0, val video: String? = null, val genre: String? = null,
    /** Écouté pour l'essayer, sans être dans la bibliothèque. */
    val conseil: Conseil? = null,
    /** Où lire le son en continu. [fichier] n'existe alors pas : il ne sert qu'à distinguer les morceaux. */
    val adresse: String? = null,
) {
    internal val ordre: String by lazy { listOf(mots(artisteAlbum ?: artiste), mots(album.orEmpty()), "%03d".format(piste ?: 999), mots(titre)).joinToString("\u0001") }
    /** Ce que la recherche parcourt. */
    val texte: String by lazy { mots("$titre $artiste ${album.orEmpty()}") }

    companion object {
        /** Ce que disent son nom et sa place, tant que ses étiquettes ne sont pas lues. */
        fun depuisNom(f: File, dossier: File?): Morceau {
            val dossiers = (dossier?.takeIf(f::startsWith)?.let { f.relativeTo(it) } ?: File(f.name)).invariantSeparatorsPath.split('/').dropLast(1)
            val nom = if (dossiers.size > 1) f.nameWithoutExtension.replace(Regex("""^\d{1,3}[ ._-]+(?=\S)"""), "") else f.nameWithoutExtension
            val deduit = deduire(nom.replace('_', ' '), "")
            return Morceau(f, deduit.titre, deduit.artiste.takeIf { it != ARTISTE_INCONNU } ?: dossiers.firstOrNull() ?: ARTISTE_INCONNU)
        }
    }
}

/** Mots à chercher : tous doivent apparaître, sans accents ni casse. */
fun List<Morceau>.chercher(texte: String): List<Morceau> = trouver(texte) { it.texte }
fun <T> List<T>.trouver(texte: String, dans: (T) -> String): List<T> = mots(texte).split(' ').filter { it.isNotEmpty() }.let { voulus -> if (voulus.isEmpty()) this else filter { x -> dans(x).let { t -> voulus.all { it in t } } } }

/** Façon de parcourir la bibliothèque. */
enum class Classement { ARTISTE, ALBUM, GENRE }

/** Morceaux à écouter ensemble. [cle] : la même tant que le nom ne change qu'à la casse ou aux accents près. [artiste] : celui d'un album. */
data class Groupe(val cle: String, val nom: String, val artiste: String?, val morceaux: List<Morceau>) { val texte: String by lazy { mots("$nom ${artiste.orEmpty()}") } }

/** Par ordre alphabétique, chaque groupe gardant l'ordre de la liste. Un morceau sans album ou sans genre n'est dans aucun groupe. */
fun List<Morceau>.grouper(par: Classement): List<Groupe> {
    fun courant(noms: List<String>) = noms.groupingBy { it }.eachCount().maxBy { it.value }.key
    fun premier(m: Morceau) = Fiche(m.titre, m.artiste).dossierArtiste
    fun cle(nom: String) = mots(nom).ifEmpty { nom }
    val groupes = when (par) {
        Classement.ARTISTE -> groupBy { artisteComparable(premier(it)).ifEmpty { premier(it) } }.map { (cle, m) -> Groupe(cle, courant(m.map(::premier)), null, m) }
        Classement.ALBUM -> filter { it.album != null }.groupBy { m -> cle(m.album!!) + "\n" + artisteComparable(m.artisteAlbum ?: premier(m)) }
            .map { (cle, m) -> Groupe(cle, courant(m.map { it.album!! }), courant(m.map { it.artisteAlbum ?: premier(it) }), m) }
        Classement.GENRE -> flatMap { m -> m.genre.orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy(::cle).map { it to m } }
            .groupBy { cle(it.first) }.map { (cle, m) -> Groupe(cle, courant(m.map { it.first }), null, m.map { it.second }) }
    }
    return groupes.sortedBy { it.texte }
}

/** [morceaux] : par artiste, album et piste. [lu] : la liste est complète. [aLire] : morceaux connus par leur nom seulement, pour l'instant. */
data class SuiviCatalogue(val morceaux: List<Morceau> = emptyList(), val lu: Boolean = false, val aLire: Int = 0)

/** Tous les morceaux de la bibliothèque avec leurs étiquettes, gardées sur disque pour ne lire que ce qui a changé. Ne modifie aucun morceau. */
class Catalogue(private val espace: Espace, private val outils: Outils) {
    private class Connu(val taille: Long, val modifie: Long, val morceau: Morceau) {
        fun vaut(f: File) = f.length() == taille && f.lastModified() == modifie
    }

    private val etat = MutableStateFlow(SuiviCatalogue())
    val suivi: StateFlow<SuiviCatalogue> = etat

    private val garde = File(espace.donnees, "catalogue-2.jsonl")
    // L'ancien ne connaît pas les genres.
    private val lignes by lazy { File(espace.donnees, "catalogue.jsonl").delete(); LignesSures(garde) }
    private val connus by lazy {
        val lus = lignes.lire(::lire)
        lus.associateByTo(HashMap()) { it.morceau.fichier }.also { uniques ->
            // On ne fait qu'ajouter : de temps en temps, on repart sans les lignes dépassées.
            if (lus.size > 2 * uniques.size + 100) { garde.delete(); lignes.ajouter(uniques.values.map(::ecrire)) }
        }
    }

    /** Relit la bibliothèque sur le fil appelant. Les morceaux apparaissent tout de suite, leurs étiquettes au fur et à mesure. */
    @Synchronized fun relire() {
        val dossier = espace.bibliotheque
        val tous = dossier?.takeIf { it.isDirectory }?.let { Bibliotheque(it).morceaux() }.orEmpty()
        val aLire = tous.filter { f -> connus[f]?.vaut(f) != true }
        fun publier(reste: Int) {
            val morceaux = tous.map { f -> connus[f]?.takeIf { it.vaut(f) }?.morceau ?: Morceau.depuisNom(f, dossier) }.sortedBy { it.ordre }
            etat.value = SuiviCatalogue(morceaux, lu = true, aLire = reste)
        }
        publier(aLire.size)
        if (aLire.isEmpty()) return
        outils.preparerAudio()
        val fils = Executors.newFixedThreadPool(3, ::FilArretable)
        try {
            var reste = aLire.size
            aLire.chunked(48).forEach { lot ->
                val lus = lot.map { f -> fils.submit<Connu> { etiquettes(f, dossier!!) } }.map { try { it.get() } catch (e: ExecutionException) { throw e.cause ?: e } }
                lignes.ajouter(lus.map(::ecrire))
                lus.forEach { connus[it.morceau.fichier] = it }
                reste -= lot.size
                publier(reste)
            }
        } finally {
            fils.shutdownNow()
            fils.awaitTermination(10, TimeUnit.SECONDS)
        }
    }

    private fun etiquettes(f: File, dossier: File): Connu {
        val (taille, modifie) = f.length() to f.lastModified()
        val nom = Morceau.depuisNom(f, dossier)
        val l = outils.audio.lire(f) ?: return Connu(taille, modifie, nom)
        return Connu(taille, modifie, Morceau(
            f, l.tags[Champ.TITRE] ?: nom.titre, l.tags[Champ.ARTISTE] ?: l.tags[Champ.ARTISTE_ALBUM] ?: nom.artiste, l.tags[Champ.ALBUM], l.tags[Champ.ARTISTE_ALBUM],
            l.tags[Champ.PISTE]?.substringBefore('/')?.trim()?.toIntOrNull(), Math.round(l.duree).toInt(), l.video, l.tags[Champ.GENRE],
        ))
    }

    private fun ecrire(c: Connu) = buildJsonObject {
        val m = c.morceau
        put("fichier", m.fichier.path); put("taille", c.taille); put("modifie", c.modifie); put("titre", m.titre); put("artiste", m.artiste); put("duree", m.duree)
        m.album?.let { put("album", it) }; m.artisteAlbum?.let { put("artisteAlbum", it) }; m.piste?.let { put("piste", it) }; m.video?.let { put("video", it) }; m.genre?.let { put("genre", it) }
    }

    private fun lire(o: JsonObject) = Connu(
        o.texte("taille")!!.toLong(), o.texte("modifie")!!.toLong(),
        Morceau(
            File(o.texte("fichier")!!), o.texte("titre")!!, o.texte("artiste")!!, o.texte("album"), o.texte("artisteAlbum"),
            o.texte("piste")?.toInt(), o.texte("duree")!!.toInt(), o.texte("video"), o.texte("genre"),
        ),
    )
}
