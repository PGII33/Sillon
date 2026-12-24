package sillon

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface Telechargement {
    data class Recu(val fichier: File) : Telechargement
    /** [definitif] : inutile de réessayer (vidéo privée, supprimée, bloquée). */
    data class Rate(val raison: String, val definitif: Boolean) : Telechargement
}

/** Ce que le cœur attend de yt-dlp. */
interface Telechargeur {
    /**
     * Télécharge l'audio de [videos] dans [dossier], un fichier « id.ext » chacun.
     * [suivi] est appelé une fois par vidéo, dès que son sort est connu.
     * [complet] : méthode lente mais sûre, pour confirmer un échec de la méthode rapide.
     */
    fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit)
}

class YtDlp(private val commande: List<String> = listOf("yt-dlp")) : Telechargeur {
    override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) {
        val restantes = videos.toMutableSet()
        var derniereErreur = "yt-dlp s'est arrêté sans explication"
        val processus = ProcessBuilder(commande + options(dossier, mp3, complet) + videos.map { "https://www.youtube.com/watch?v=$it" })
            .redirectErrorStream(true).start()
        suivreProcessus(processus) { ligne ->
            if (ligne.startsWith("SILLON\t")) {
                val (_, id, chemin) = ligne.split('\t', limit = 3)
                if (restantes.remove(id)) suivi(id, Telechargement.Recu(File(chemin)))
            } else if (ligne.startsWith("ERROR:")) {
                val erreur = lireErreur(ligne)
                derniereErreur = erreur.second.raison
                if (erreur.first != null && restantes.remove(erreur.first)) suivi(erreur.first!!, erreur.second)
            }
        }
        restantes.forEach { suivi(it, Telechargement.Rate(derniereErreur, definitif = false)) }
    }

    companion object {
        fun options(dossier: File, mp3: Boolean, complet: Boolean) = buildList {
            addAll(listOf("--ignore-config", "--no-playlist", "--ignore-errors", "--no-warnings", "--no-progress"))
            addAll(listOf("--socket-timeout", "20", "--retries", "3", "--force-overwrites"))
            // Accès sans calcul JavaScript : même fichier, bien plus vite (voir l'issue #3).
            if (!complet) addAll(listOf("--extractor-args", "youtube:player_client=visionos"))
            addAll(listOf("-f", "bestaudio", "-x"))
            if (mp3) addAll(listOf("--audio-format", "mp3", "--audio-quality", "0"))
            addAll(listOf("-o", "${dossier.path.replace("%", "%%")}/%(id)s.%(ext)s"))
            addAll(listOf("--print", "after_move:SILLON\t%(id)s\t%(filepath)s"))
        }

        private val LIGNE = Regex("""ERROR: \[[^]]+] ([\w-]{11}): (.*)""")
        private val DEFINITIF = Regex(
            "private video|video unavailable|video is unavailable|has been removed|no longer available|been terminated|" +
                "copyright|members-only|join this channel|in your country|confirm your age|drm protected|requires payment",
            RegexOption.IGNORE_CASE,
        )

        fun lireErreur(ligne: String): Pair<String?, Telechargement.Rate> {
            val trouve = LIGNE.find(ligne)
            val message = (trouve?.groupValues?.get(2) ?: ligne.removePrefix("ERROR:")).substringBefore(" (caused by").trim()
            return trouve?.groupValues?.get(1) to Telechargement.Rate(message, DEFINITIF.containsMatchIn(message))
        }
    }
}

/** Lit la sortie d'un processus ligne par ligne, et l'arrête si le fil est interrompu ou le programme quitté. */
internal fun suivreProcessus(processus: Process, ligne: (String) -> Unit): Int {
    val arret = Thread { processus.destroy() }
    runCatching { Runtime.getRuntime().addShutdownHook(arret) }
    try {
        processus.outputStream.close()
        processus.inputStream.bufferedReader().forEachLine(ligne)
        return processus.waitFor()
    } finally {
        if (processus.isAlive) { processus.destroy(); processus.waitFor(5, TimeUnit.SECONDS) }
        runCatching { Runtime.getRuntime().removeShutdownHook(arret) }
    }
}

/** Ce que le cœur attend de ffmpeg. */
interface OutilsAudio {
    /** Durée réelle en secondes, obtenue en décodant tout le fichier. Nulle si le fichier est abîmé. */
    fun dureeDecodee(fichier: File): Double?
    /** Copie [source] vers [destination] avec ces métadonnées, sans réencoder. */
    fun copierAvecTags(source: File, destination: File, tags: Map<String, String>)
}

class Ffmpeg(private val commande: List<String> = listOf("ffmpeg")) : OutilsAudio {
    override fun dureeDecodee(fichier: File): Double? {
        var duree: Double? = null
        var erreur = false
        val code = lancer(listOf("-v", "error", "-xerror", "-i", fichier.path, "-map", "0:a:0", "-f", "null", "-progress", "pipe:1", "-nostats", "-")) {
            when {
                it.startsWith("out_time_us=") -> duree = it.substringAfter('=').toLongOrNull()?.div(1e6) ?: duree
                !Regex("^[a-z_0-9]+=.*").matches(it) && it.isNotBlank() -> erreur = true
            }
        }
        return duree.takeIf { code == 0 && !erreur }
    }

    override fun copierAvecTags(source: File, destination: File, tags: Map<String, String>) {
        val journal = StringBuilder()
        // Opus range ses tags dans la piste, les autres formats dans le fichier. On repart de zéro à chaque fois.
        val cible = if (destination.extension == "opus") "-metadata:s:a:0" else "-metadata"
        val options = listOf("-map_metadata", "-1") + tags.flatMap { (cle, valeur) -> listOf(cible, "$cle=$valeur") }
        val code = lancer(listOf("-v", "error", "-y", "-i", source.path, "-map", "0:a:0", "-c", "copy") + options + destination.path) { journal.appendLine(it) }
        if (code != 0) throw IOException("ffmpeg n'a pas pu écrire les tags : ${journal.trim().take(300)}")
    }

    private fun lancer(arguments: List<String>, ligne: (String) -> Unit) =
        suivreProcessus(ProcessBuilder(commande + "-nostdin" + arguments).redirectErrorStream(true).start(), ligne)
}
