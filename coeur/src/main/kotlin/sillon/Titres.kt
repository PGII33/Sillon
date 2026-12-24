package sillon

import java.text.Normalizer

internal const val ARTISTE_INCONNU = "Artiste inconnu"

data class TitreArtiste(val titre: String, val artiste: String)

private val BRUIT = Regex(
    """\b(official|officiel(le)?|lyrics?|paroles|audio|video|vidéo|clip|visuali[sz]er|mv|m/v|hd|hq|4k|music video|with lyrics)\b""",
    RegexOption.IGNORE_CASE,
)
private val CROCHETS = Regex("""\s*[(\[【][^()\[\]【】]*[)\]】]""")
private val SEPARATEUR = Regex("""\s+[-–—]\s+""")

/** Déduit titre et artiste du titre d'une vidéo et du nom de sa chaîne. */
fun deduire(titreVideo: String, chaine: String): TitreArtiste {
    // « Artiste - Topic » : chaînes générées par YouTube, dont le titre est déjà propre.
    if (chaine.endsWith(" - Topic")) return TitreArtiste(titreVideo.trim(), chaine.removeSuffix(" - Topic").trim())
    val propre = CROCHETS.replace(titreVideo) { if (BRUIT.containsMatchIn(it.value)) "" else it.value }
        .replace(Regex("""\s+"""), " ").trim().ifEmpty { titreVideo.trim() }
    val morceaux = propre.split(SEPARATEUR, limit = 2)
    // « Titre - Chaîne »
    if (morceaux.size == 2 && comparable(morceaux[1]) == comparable(chaine)) return TitreArtiste(morceaux[0].trim(), chaine.trim())
    if (morceaux.size == 2 && morceaux.all { it.isNotBlank() }) return TitreArtiste(morceaux[1].trim(), morceaux[0].trim())
    return TitreArtiste(propre, chaine.removeSuffix("VEVO").trim().ifEmpty { ARTISTE_INCONNU })
}

/** Forme comparable d'un texte : sans accents, casse, ponctuation ni mentions entre crochets. */
fun comparable(texte: String): String =
    Normalizer.normalize(CROCHETS.replace(texte, " ").ifBlank { texte }, Normalizer.Form.NFD)
        .replace(Regex("""\p{M}"""), "").lowercase()
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

/** Nom de fichier ou de dossier accepté par Linux, Android et Windows (MEGA synchronise partout). */
fun nomDeFichier(texte: String): String {
    val propre = texte.replace(Regex("""[<>:"/\\|?*\p{Cntrl}]"""), "_").trim().trimStart('.').trimEnd('.', ' ')
    var court = propre
    // Les systèmes de fichiers comptent en octets ; on garde de la place pour l'extension.
    while (court.toByteArray().size > 180) court = court.dropLast(if (court.last().isLowSurrogate()) 2 else 1)
    return court.trimEnd('.', ' ').ifEmpty { "_" }
}
