package sillon

import java.io.File

/** Playlist YouTube désignée par l'utilisateur pour être vidée au fil des récoltes. */
data class PlaylistSource(val id: String, val titre: String)

/** Les playlists sources activées, gardées dans un fichier : une par ligne, « id<tab>titre ». */
class PlaylistsSources(private val fichier: File) {
    fun toutes(): List<PlaylistSource> =
        if (!fichier.exists()) emptyList()
        else fichier.readLines().filter { it.isNotBlank() }.map {
            PlaylistSource(it.substringBefore('\t'), it.substringAfter('\t', ""))
        }

    fun activer(source: PlaylistSource) =
        ecrire(toutes().filterNot { it.id == source.id } + source)

    fun desactiver(id: String) = ecrire(toutes().filterNot { it.id == id })

    private fun ecrire(sources: List<PlaylistSource>) {
        fichier.absoluteFile.parentFile.mkdirs()
        val temporaire = File(fichier.path + ".tmp")
        temporaire.writeText(sources.joinToString("") { "${it.id}\t${it.titre.trim().replace(Regex("\\s+"), " ")}\n" })
        check(temporaire.renameTo(fichier)) { "Impossible d'écrire $fichier" }
    }
}

/** Phrase d'état affichée par la commande et les interfaces. */
fun resumer(sources: List<PlaylistSource>): String = when (sources.size) {
    0 -> "Aucune playlist source activée"
    1 -> "1 playlist source : ${sources.single().titre}"
    else -> "${sources.size} playlists sources : ${sources.joinToString { it.titre }}"
}
