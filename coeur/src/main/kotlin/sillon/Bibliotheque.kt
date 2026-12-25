package sillon

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*

private val AUDIO = setOf("opus", "m4a", "mp3", "ogg", "flac", "webm", "aac", "wav", "wma")

/** Dossier de musique choisi par l'utilisateur. */
class Bibliotheque(val dossier: File) {
    /** Tous les morceaux, sauf ceux des dossiers exclus, donnés par leur chemin dans la bibliothèque. */
    fun morceaux(exclusions: List<String> = emptyList()): List<File> {
        val exclus = exclusions.map { File(dossier, it).normalize() }.toSet()
        return dossier.walkTopDown().onEnter { it == dossier || !it.name.startsWith(".") && it !in exclus }
            .filter { it.isFile && it.extension.lowercase() in AUDIO && !it.name.startsWith(".") }.sorted().toList()
    }

    /** Un morceau existant qui ressemble à celui-ci, d'après les noms de fichiers. */
    fun ressemblance(m: TitreArtiste): File? = noms[comparable("${m.artiste} ${m.titre}")]

    private val noms: Map<String, File> by lazy {
        val index = HashMap<String, File>()
        morceaux().forEach { f ->
            index.putIfAbsent(comparable(f.nameWithoutExtension), f)
            index.putIfAbsent(comparable("${f.parentFile.name} ${f.nameWithoutExtension}"), f)
            // « Artiste/Album/01 Titre »
            val titre = f.nameWithoutExtension.replace(Regex("""^\d{1,3}[ ._-]+"""), "")
            f.parentFile.parentFile?.let { artiste -> index.putIfAbsent(comparable("${artiste.name} $titre"), f) }
        }
        index
    }

    /** Un nom libre à côté de [f], avec cette extension. */
    fun voisin(f: File, extension: String): File = generateSequence(1) { it + 1 }
        .map { File(f.parentFile, f.nameWithoutExtension + (if (it == 1) "" else " ($it)") + ".$extension") }.first { !it.exists() }

    /** [sauf] : fichier à ranger, qui peut déjà occuper sa place. Place libre : « Artiste/Album/01 Titre.ext », ou « Artiste/Titre.ext » sans album. Numérotée si le nom est pris. */
    fun place(f: Fiche, extension: String, reservees: Set<String>, sauf: File? = null): File {
        val artiste = sousDossier(dossier, f.dossierArtiste)
        val base = f.album?.let { sousDossier(artiste, it) } ?: artiste
        val numero = f.piste?.takeIf { f.album != null }?.let { "%02d ".format(it) }.orEmpty()
        return generateSequence(1) { it + 1 }
            .map { File(base, nomDeFichier(numero + f.titre) + (if (it == 1) "" else " ($it)") + ".$extension") }
            .first { (!it.exists() || it == sauf) && it.path !in reservees }
    }

    private val connus = HashMap<File, HashMap<String, File>>()

    /** Reprend un dossier existant au même nom, à la casse et aux accents près : « Spider Zed » va dans « Spider ZED ». */
    private fun sousDossier(parent: File, nom: String): File {
        fun cle(n: String) = mots(n).ifEmpty { n }
        val existants = connus.getOrPut(parent) { parent.listFiles().orEmpty().filter { it.isDirectory }.associateByTo(HashMap()) { cle(it.name) } }
        val propre = nomDeFichier(nom)
        return existants.getOrPut(cle(propre)) { File(parent, propre) }
    }

    /** Met [source] à sa [place] d'un coup : on ne voit jamais de morceau à moitié copié. [modele] : fichier dont garder les droits. */
    fun ranger(source: File, place: File, modele: File = place) {
        Files.createDirectories(place.parentFile.toPath())
        val temporaire = File(place.parentFile, ".sillon-${source.name}")
        try {
            Files.copy(source.toPath(), temporaire.toPath(), REPLACE_EXISTING)
            // Le stockage partagé d'Android n'a pas de droits.
            if (modele.exists()) runCatching { Files.setPosixFilePermissions(temporaire.toPath(), Files.getPosixFilePermissions(modele.toPath())) }
            Files.move(temporaire.toPath(), place.toPath(), ATOMIC_MOVE)
        } finally {
            temporaire.delete()
        }
    }
}
