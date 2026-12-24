package sillon

/** Métadonnées à écrire dans un morceau. */
data class Fiche(
    val titre: String,
    /** Tous les artistes, invités compris, tels qu'on les affiche. */
    val artiste: String,
    val artisteAlbum: String? = null,
    val album: String? = null,
    /** Année de la première sortie. */
    val annee: Int? = null,
    val piste: Int? = null,
    val genre: String? = null,
    val paroles: String? = null,
    /** Image JPEG ou PNG. */
    val pochette: ByteArray? = null,
    val commentaire: String? = null,
    /** Album introuvable à cause d'un service en panne : à rechercher de nouveau. */
    val provisoire: Boolean = false,
) {
    /** Nom du dossier de l'artiste : les invités n'y figurent pas. */
    val dossierArtiste: String get() = (artisteAlbum ?: artiste).let { it.split(INVITES, limit = 2).first().trim().ifEmpty { it } }

    fun tags(): Map<String, String> = buildMap {
        put("title", titre)
        put("artist", artiste)
        artisteAlbum?.let { put("album_artist", it) }
        album?.let { put("album", it) }
        annee?.let { put("date", it.toString()) }
        piste?.let { put("track", it.toString()) }
        genre?.let { put("genre", it) }
        paroles?.let { put("lyrics", it) }
        commentaire?.let { put("comment", it) }
    }

    private companion object { val INVITES = Regex("""\s+(feat\.?|ft\.?|featuring)\s+""", RegexOption.IGNORE_CASE) }
}

/** [sure] : le son est reconnu, ou titre, artiste et durée concordent. [fiche] nulle : rien ne correspond. [panne] : un service manquait, chercher de nouveau. */
data class Trouvaille(val fiche: Fiche?, val sure: Boolean, val panne: Boolean = false)

/** Cherche les métadonnées d'un morceau. */
fun interface ChercheurDeFiches {
    /** Peut rendre une correspondance douteuse. */
    fun examiner(video: Video, ecoute: Ecoute): Trouvaille?
    /** Null si aucune correspondance n'est sûre. */
    fun chercher(video: Video, ecoute: Ecoute): Fiche? = examiner(video, ecoute)?.takeIf { it.sure }?.fiche
}
