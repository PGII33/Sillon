package sillon

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*

private val AUDIO = setOf("opus", "m4a", "mp3", "ogg", "flac", "webm", "aac", "wav", "wma")

/** Dossier de musique choisi par l'utilisateur. */
class Bibliotheque(val dossier: File) {
    /** Un morceau existant qui ressemble à celui-ci, d'après les noms de fichiers. */
    fun ressemblance(m: TitreArtiste): File? = noms[comparable("${m.artiste} ${m.titre}")]

    private val noms: Map<String, File> by lazy {
        val index = HashMap<String, File>()
        dossier.walkTopDown().onEnter { !it.name.startsWith(".") || it == dossier }
            .filter { it.isFile && it.extension.lowercase() in AUDIO && !it.name.startsWith(".") }
            .forEach { f ->
                index.putIfAbsent(comparable(f.nameWithoutExtension), f)
                index.putIfAbsent(comparable("${f.parentFile.name} ${f.nameWithoutExtension}"), f)
            }
        index
    }

    /** Place libre pour ce morceau : « Artiste/Titre.ext », numérotée si le nom est pris. */
    fun place(m: TitreArtiste, extension: String, reservees: Set<String>): File {
        val base = File(dossier, nomDeFichier(m.artiste))
        return generateSequence(1) { it + 1 }
            .map { File(base, nomDeFichier(m.titre) + (if (it == 1) "" else " ($it)") + ".$extension") }
            .first { !it.exists() && it.path !in reservees }
    }

    /** Met [source] à sa [place] d'un coup : on ne voit jamais de morceau à moitié copié. */
    fun ranger(source: File, place: File) {
        Files.createDirectories(place.parentFile.toPath())
        val temporaire = File(place.parentFile, ".sillon-${source.name}")
        try {
            Files.copy(source.toPath(), temporaire.toPath(), REPLACE_EXISTING)
            Files.move(temporaire.toPath(), place.toPath(), ATOMIC_MOVE)
        } finally {
            temporaire.delete()
        }
    }
}
