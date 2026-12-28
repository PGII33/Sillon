package sillon

import kotlinx.serialization.json.*
import java.io.File
import kotlin.math.abs

enum class TypeDeSortie(val nom: String) { ALBUM("Album"), EP("EP"), SINGLE("Single") }

/** Un album tel que Deezer le décrit. [vignette] et [pochette] : adresses d'une petite et d'une grande image. */
data class AlbumConnu(
    val id: String, val titre: String, val artiste: String, val annee: Int? = null, val genre: String? = null,
    val vignette: String? = null, val pochette: String? = null, val type: TypeDeSortie = TypeDeSortie.ALBUM,
)

/**
 * Morceau absent de la bibliothèque, que Sillon suggère d'acquérir : une [video] aimée, ou une [piste] d'un [album] déjà entamé.
 * [entier] : l'album lui-même, pas une de ses pistes. [duree] en secondes.
 */
data class Conseil(
    val titre: String, val artiste: String, val duree: Int = 0, val video: Video? = null,
    val album: AlbumConnu? = null, val piste: Int? = null, val entier: Boolean = false,
) {
    /** La même pour deux vidéos du même morceau : une décision vaut pour les deux. */
    val cle: String by lazy {
        // Un single porte souvent le nom d'un album.
        val propre = if (entier) mots("$artiste $titre ${album?.type?.takeIf { it != TypeDeSortie.ALBUM }?.nom.orEmpty()}") else identiteDe(titre, artiste)
        (if (entier) "album " else "morceau ") + propre.ifEmpty { video?.id ?: "${album?.id} $piste $titre" }
    }
    val image: String? get() = album?.vignette ?: video?.let { "https://i.ytimg.com/vi/${it.id}/mqdefault.jpg" }

    companion object {
        fun de(v: Video) = deduire(v.titre, v.chaine).let { Conseil(it.titre, it.artiste, v.duree, v) }
        fun de(a: AlbumConnu) = Conseil(a.titre, a.artiste, album = a, entier = true)
    }
}

/** [present] : le morceau déjà dans la bibliothèque, ou null s'il manque. */
data class PisteDAlbum(val conseil: Conseil, val present: File?)

data class AlbumConseille(val conseil: Conseil, val pistes: List<PisteDAlbum>) {
    val album: AlbumConnu get() = conseil.album!!
    val manquantes: List<Conseil> get() = pistes.filter { it.present == null }.map { it.conseil }
    val presentes: Int get() = pistes.count { it.present != null }
    val part: Float get() = if (pistes.isEmpty()) 0f else presentes.toFloat() / pistes.size
}

/** Façon de trier les albums entamés. */
enum class TriDAlbums(val nom: String, internal val ordre: Comparator<AlbumConseille>) {
    COMPLETS("Les plus complets", compareByDescending<AlbumConseille> { it.part }.thenBy { it.manquantes.size }),
    MANQUES("Le moins de manques", compareBy<AlbumConseille> { it.manquantes.size }.thenByDescending { it.part }),
    ARTISTE("Artiste", compareBy({ mots(it.album.artiste) }, { it.album.annee ?: 9999 })),
    RECENTS("Les plus récents", compareByDescending { it.album.annee ?: 0 }),
}
fun List<AlbumConseille>.trier(tri: TriDAlbums) = sortedWith(tri.ordre)

/** Un artiste de la bibliothèque et ses sorties : albums, puis EP, puis singles. [sorties] se remplit tant que [enCours] est vrai. */
data class ArtisteConseille(val nom: String, val sorties: List<AlbumConseille> = emptyList(), val enCours: Boolean = true, val erreur: String? = null, internal val jeton: Any = Any()) {
    val manquantes: List<Conseil> by lazy { sorties.flatMap { it.manquantes }.distinctBy { it.cle } }
}

/** Ce que l'utilisateur a répondu à un [Conseil]. Sans réponse, il reste proposé. */
enum class Choix { PLUS_TARD, IGNORE }
data class Decision(val choix: Choix, val conseil: Conseil)

/** Mémoire des réponses. Elle garde de quoi montrer chaque conseil sans réseau. */
internal class Decisions(donnees: File) {
    private val lignes = LignesSures(File(donnees, "conseils.jsonl"))
    private val toutes = LinkedHashMap<String, Decision>()

    init { lignes.lire { o -> o.texte("choix")?.let(Choix::valueOf) to lire(o) }.forEach { (choix, c) -> retenir(c, choix) } }

    /** De la plus ancienne à la plus récente. */
    @Synchronized fun toutes(): Map<String, Decision> = LinkedHashMap(toutes)

    /** [choix] nul : le conseil est de nouveau proposé. */
    @Synchronized fun noter(c: Conseil, choix: Choix?) { lignes.ajouter(listOf(ecrire(c, choix))); retenir(c, choix) }

    private fun retenir(c: Conseil, choix: Choix?) { toutes.remove(c.cle); if (choix != null) toutes[c.cle] = Decision(choix, c) }

    private fun ecrire(c: Conseil, choix: Choix?) = buildJsonObject {
        choix?.let { put("choix", it.name) }
        put("titre", c.titre); put("artiste", c.artiste); put("duree", c.duree)
        c.piste?.let { put("piste", it) }
        if (c.entier) put("entier", true)
        c.video?.let { v -> putJsonObject("video") { put("id", v.id); put("titre", v.titre); put("chaine", v.chaine); put("duree", v.duree) } }
        c.album?.let { a ->
            putJsonObject("album") {
                put("id", a.id); put("titre", a.titre); put("artiste", a.artiste); a.annee?.let { put("annee", it) }; a.genre?.let { put("genre", it) }
                a.vignette?.let { put("vignette", it) }; a.pochette?.let { put("pochette", it) }; if (a.type != TypeDeSortie.ALBUM) put("type", a.type.name)
            }
        }
    }

    private fun lire(o: JsonObject) = Conseil(
        o.texte("titre")!!, o.texte("artiste")!!, o.texte("duree")!!.toInt(),
        o.objet("video")?.let { Video(it.texte("id")!!, it.texte("titre")!!, it.texte("chaine")!!, it.texte("duree")!!.toInt()) },
        o.objet("album")?.let { AlbumConnu(it.texte("id")!!, it.texte("titre")!!, it.texte("artiste")!!, it.texte("annee")?.toInt(), it.texte("genre"), it.texte("vignette"), it.texte("pochette"), it.texte("type")?.let(TypeDeSortie::valueOf) ?: TypeDeSortie.ALBUM) },
        o.texte("piste")?.toInt(), o.texte("entier") == "true",
    )
}

/**
 * Sait si un conseil est déjà dans la bibliothèque : même vidéo, ou même titre, même artiste et même version.
 * Des étiquettes fausses ne cachent pas un morceau que son nom de fichier ou son album désignent. [dossier] : la bibliothèque.
 */
internal class Presence(morceaux: List<Morceau>, dossier: File?) {
    private val videos = morceaux.filter { it.video != null }.associateBy { it.video!! }
    private val identites = HashMap<String, Morceau>()
    private val dansAlbum = HashMap<String, Morceau>()

    init {
        fun retenir(titre: String, artiste: String, m: Morceau) { identiteDe(titre, artiste).let { if (it.isNotEmpty()) identites.putIfAbsent(it, m) } }
        // Les étiquettes d'abord : ce qui se déduit ne les contredit jamais.
        morceaux.forEach { retenir(it.titre, it.artiste, it) }
        morceaux.forEach { m ->
            m.artisteAlbum?.let { retenir(m.titre, it, m) }
            deduire(m.titre, m.artiste).let { retenir(it.titre, it.artiste, m) }
            Morceau.depuisNom(m.fichier, dossier).let { if (memeVersion(it.titre, m.titre)) retenir(it.titre, it.artiste, m) }
            m.album?.let { cleAlbum(it, m.titre) }?.let { dansAlbum.putIfAbsent(it, m) }
        }
    }

    private fun cleAlbum(album: String, titre: String) = titreComparable(sansRemaster(titre)).let { t -> if (t.isEmpty()) null else "${titreComparable(album)}\n$t" }

    fun de(c: Conseil): File? = (c.video?.let { videos[it.id] } ?: identites[identiteDe(c.titre, c.artiste)]
        // « Titre - Artiste » : certaines chaînes écrivent à l'envers.
        ?: c.video?.let { identites[identiteDe(c.artiste, c.titre)] }
        ?: c.album?.takeIf { !c.entier }?.let { a -> cleAlbum(a.titre, c.titre)?.let(dansAlbum::get) })?.fichier
}

/** La vidéo qui porte ce morceau : même titre, même artiste, même version, et durée à quelques secondes près. La chaîne de l'artiste d'abord. */
internal fun meilleureVideo(c: Conseil, videos: List<Video>): Video? {
    val candidat = Candidat(sansRemaster(c.titre), listOf(c.artiste), c.duree.toDouble())
    return videos.filter { v -> v.duree > 0 && abs(v.duree - c.duree) <= 4 && Correspondance(v).let { it.concorde(candidat) || it.confirme(candidat) } }
        .minWithOrNull(compareBy({ artisteComparable(it.chaine.removeSuffix(" - Topic").removeSuffix("VEVO")) != artisteComparable(c.artiste) }, { abs(it.duree - c.duree) }))
}

/** Ce que le cœur attend d'un service qui connaît les albums. */
interface ChercheurDAlbums {
    /** L'album et ses pistes. Null s'il est inconnu, ou si ce n'est qu'un single ou une compilation. */
    fun album(artiste: String, titre: String): Pair<AlbumConnu, List<Conseil>>?
    /** Des albums, EP et singles par nom, les plus pertinents d'abord. */
    fun chercherAlbums(texte: String): List<AlbumConnu> = emptyList()
    /** L'album complété, et ses pistes. Null s'il n'existe plus. */
    fun pistes(album: AlbumConnu): Pair<AlbumConnu, List<Conseil>>? = null
    /** Tout ce que l'artiste a sorti, sauf les compilations. Null s'il est inconnu. */
    fun sorties(artiste: String): List<AlbumConnu>? = null
    /** Des morceaux par nom, les plus pertinents d'abord. Leur album n'a ni année, ni genre. */
    fun chercher(texte: String): List<Conseil> = emptyList()
    /** Paroles d'un morceau qui n'est pas dans la bibliothèque. Null s'il n'en a pas. */
    fun paroles(c: Conseil): String? = null
    /** Métadonnées complètes d'une piste rendue par [album], [pistes] ou [chercher]. */
    fun fiche(piste: Conseil): Fiche
}
