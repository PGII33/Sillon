package sillon

import java.text.Normalizer
import kotlin.math.abs

/** Un enregistrement proposé par une source de métadonnées. [duree] en secondes. */
internal data class Candidat(
    val titre: String,
    val artistes: List<String>,
    val duree: Double?,
    /** Précision de la source, comme « live in Paris ». */
    val precision: String = "",
)

private val VERSIONS = mapOf(
    "remix" to "remix|rmx|bootleg|mashup", "live" to "live|en concert", "acoustique" to "acoustic|acoustique|unplugged",
    "accéléré" to "sped up|speed up|nightcore", "ralenti" to "slowed", "reprise" to "cover|reprise|tribute", "instrumental" to "instrumental|karaoke|off vocal",
    "8d" to "8d", "démo" to "demo", "long" to "extended|1 hour|10 hours|loop", "montage" to "radio edit|edit", "a cappella" to "a cappella|acapella",
    "orchestre" to "orchestral|piano version|lofi|lo fi",
).mapValues { Regex("""\b(${it.value})\b""") }

internal fun mots(texte: String) = Normalizer.normalize(texte, Normalizer.Form.NFD).replace(Regex("""\p{M}"""), "")
    .lowercase().replace(Regex("""['’]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

private fun versions(texte: String): Set<String> = mots(texte).let { t -> VERSIONS.filterValues { it.containsMatchIn(t) }.keys }

private val ET = Regex("""\b(et|and)\b""")
/** Nom d'artiste à comparer : « Bigflo & Oli » et « Bigflo et Oli » sont les mêmes. */
internal fun artisteComparable(nom: String): String = mots(nom).let { m -> m.replace(ET, "").replace(" ", "").ifEmpty { m } }

private val INVITE = Regex("""\s*[(\[]\s*(feat|ft|featuring|avec|with)\b[^)\]]*[)\]]|\s+(feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE)
private val CROCHETS = Regex("""\s*[(\[][^()\[\]]*[)\]]""")

/** Titre à comparer : entier s'il désigne une version (« X Remix » n'est pas « Y Remix »), sinon sans ses crochets. */
private fun noyau(titre: String): String {
    val sansInvite = titre.replace(INVITE, "")
    return if (versions(sansInvite).isNotEmpty()) mots(sansInvite) else mots(sansInvite.replace(CROCHETS, "").ifBlank { sansInvite })
}

/** Le titre sans ses crochets, qui gênent la recherche, sauf s'ils désignent une version. */
internal fun titreAChercher(titre: String) = sansRemaster(titre).let { t -> if (versions(t).isNotEmpty()) t else t.replace(CROCHETS, "").ifBlank { t } }
internal fun memeVersion(a: String, b: String) = versions(a) == versions(b)

/** Le candidat est-il le morceau de cette vidéo, et dans la même version ? */
internal class Correspondance(private val video: Video) {
    private val deduit = deduire(video.titre, video.chaine)
    private val texte = " ${mots("${video.titre} ${video.chaine}")} "
    private val colle = artisteComparable(texte)
    private val versionsVideo = versions(video.titre)

    private fun memeVersion(c: Candidat) = versions("${c.titre} ${c.precision}") == versionsVideo

    /** Le son est déjà reconnu : il suffit que le titre et un artiste apparaissent dans la vidéo. */
    fun confirme(c: Candidat): Boolean {
        val titre = noyau(c.titre)
        return titre.isNotEmpty() && " $titre " in texte && memeVersion(c) &&
            c.artistes.map(::mots).any { it.isNotEmpty() && (" $it " in texte || it.length >= 4 && artisteComparable(it) in colle) }
    }

    /** Sans le son : titre, artiste et durée doivent tous concorder. */
    fun concorde(c: Candidat): Boolean {
        val artiste = artisteComparable(deduit.artiste.replace(INVITE, ""))
        return noyau(c.titre) == noyau(deduit.titre) && memeVersion(c) &&
            c.artistes.any { artisteComparable(it) == artiste } &&
            c.duree != null && abs(c.duree - video.duree) <= 3
    }
}

/** Même valeur pour deux titres de la même œuvre, dans la même version. */
internal fun titreComparable(titre: String) = noyau(titre)

/** Même œuvre, à la casse et aux crochets près. */
internal fun memeNom(a: String, b: String) = noyau(a) == noyau(b)

/** Même valeur pour deux copies du même morceau, différente pour un remix ou un live. Les invités ne comptent pas. */
internal fun identiteComparable(m: TitreArtiste): String {
    val titre = noyau(m.titre)
    val artiste = mots(m.artiste.replace(INVITE, "").split(Regex("""\s*[&,]\s*|\s+(x|vs|et|and)\s+""", RegexOption.IGNORE_CASE)).first()).replace(" ", "")
    return if (titre.isEmpty() || artiste.isEmpty() || m.artiste == ARTISTE_INCONNU) "" else "$artiste $titre"
}

private val REMASTER = Regex("""\s+-\s+(\d{4}\s+)?(digital(ly)?\s+)?remaster.*$""", RegexOption.IGNORE_CASE)
/** « Titre - 2011 Remaster » : le même morceau. */
internal fun sansRemaster(titre: String) = titre.replace(REMASTER, "")
internal fun identiteDe(titre: String, artiste: String) = identiteComparable(TitreArtiste(sansRemaster(titre), artiste))
