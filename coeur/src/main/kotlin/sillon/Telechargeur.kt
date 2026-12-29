package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

sealed interface Telechargement {
    data class Recu(val fichier: File) : Telechargement
    /** [definitif] : inutile de réessayer (vidéo privée, supprimée, bloquée). */
    data class Rate(val raison: String, val definitif: Boolean) : Telechargement
}

/** Le son d'une vidéo ne peut pas être lu. Le message le dit tel quel à l'utilisateur. */
class SonIndisponible(message: String) : Exception(message)

/** Ce que le cœur attend de yt-dlp. */
interface Telechargeur {
    /**
     * Télécharge l'audio de [videos] dans [dossier], un fichier « id.ext » chacun.
     * [suivi] est appelé une fois par vidéo, dès que son sort est connu.
     * [complet] : méthode lente mais sûre, pour confirmer un échec de la méthode rapide.
     */
    fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit)
    /** Cherche des vidéos sur YouTube, sans connexion ni quota. Les plus pertinentes d'abord. */
    fun chercher(requete: String): List<Video> = emptyList()
    /** Adresse où lire le son d'une vidéo sans l'enregistrer, valable quelques heures. */
    fun adresse(video: String): String = throw SonIndisponible("L'écoute sans téléchargement n'est pas possible ici")
}

/** Programme externe : sa commande et son environnement propre (Android fournit ses programmes hors du chemin habituel). */
class Programme(private val commande: List<String>, private val environnement: Map<String, String> = emptyMap()) {
    constructor(nom: String) : this(listOf(nom))

    internal fun lancer(arguments: List<String>, erreursMelees: Boolean = true): Process =
        ProcessBuilder(commande + arguments).redirectErrorStream(erreursMelees).apply { environment() += environnement }.start()
}

class YtDlp(private val programme: Programme = Programme("yt-dlp")) : Telechargeur {
    override fun telecharger(videos: List<String>, dossier: File, mp3: Boolean, complet: Boolean, suivi: (String, Telechargement) -> Unit) {
        val restantes = videos.toMutableSet()
        var derniereErreur = "yt-dlp s'est arrêté sans explication"
        val processus = programme.lancer(options(dossier, mp3, complet) + videos.map { "https://www.youtube.com/watch?v=$it" })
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

    override fun chercher(requete: String): List<Video> {
        val trouvees = ArrayList<Video>()
        val processus = programme.lancer(
            listOf("--ignore-config", "--flat-playlist", "--no-warnings", "--socket-timeout", "20", "--print", "SILLON\t%(id)s\t%(duration)s\t%(channel)s\t%(title)s", "ytsearch10:$requete"),
        )
        var erreur: String? = null
        suivreProcessus(processus) { ligne ->
            if (ligne.startsWith("SILLON\t")) {
                val (_, id, duree, chaine, titre) = ligne.split('\t', limit = 5)
                // Un direct n'a pas de durée.
                duree.toDoubleOrNull()?.let { trouvees += Video(id, titre, chaine.trim(), it.toInt()) }
            } else if (ligne.startsWith("ERROR:")) erreur = lireErreur(ligne).second.raison
        }
        if (trouvees.isEmpty()) erreur?.let { throw IOException("la recherche sur YouTube a échoué ($it)") }
        return trouvees
    }

    private val adresses = ConcurrentHashMap<String, String>()

    override fun adresse(video: String): String {
        adresses[video]?.takeIf(::repond)?.let { return it }
        var echec = Telechargement.Rate("YouTube n'a rien envoyé", definitif = false)
        // Une nouvelle adresse est souvent bonne ; la méthode complète, lente, vient en dernier.
        for (complet in listOf(false, false, false, true)) {
            if (echec.definitif && !complet) continue
            var trouvee: String? = null
            suivreProcessus(programme.lancer(optionsAdresse(complet) + "https://www.youtube.com/watch?v=$video")) { ligne ->
                if (ligne.startsWith("SILLON\t")) trouvee = ligne.substringAfter('\t') else if (ligne.startsWith("ERROR:")) echec = lireErreur(ligne).second
            }
            trouvee?.takeIf(::repond)?.let { adresses[video] = it; return it }
        }
        throw SonIndisponible(echec.raison)
    }

    /** Environ une adresse sur cinq ne donne que le début du son et refuse tout le reste : c'est la fin qu'il faut demander. */
    private fun repond(adresse: String): Boolean {
        val fin = TAILLE.find(adresse)?.groupValues?.get(1)?.toLong()?.let { it - 1 } ?: 0
        return try { http(adresse, entetes = mapOf("Range" to "bytes=$fin-$fin"), delaiMs = 10_000).code in 200..299 } catch (_: IOException) { false }
    }

    companion object {
        // Accès sans calcul JavaScript : même fichier, bien plus vite (voir l'issue #3).
        private val RAPIDE = listOf("--extractor-args", "youtube:player_client=visionos")

        private val TAILLE = Regex("""[?&]clen=(\d+)""")

        private fun optionsAdresse(complet: Boolean) =
            listOf("--ignore-config", "--no-playlist", "--no-warnings", "--socket-timeout", "20", "-f", "bestaudio[protocol=https]/bestaudio", "--print", "SILLON\t%(url)s") + if (complet) emptyList() else RAPIDE_ADRESSE

        /** Seul un son servi d'un bloc est lu : les listes de morceaux ne sont pas demandées. */
        private val RAPIDE_ADRESSE = listOf(RAPIDE[0], "${RAPIDE[1]};skip=hls,dash")

        fun options(dossier: File, mp3: Boolean, complet: Boolean) = buildList {
            addAll(listOf("--ignore-config", "--no-playlist", "--ignore-errors", "--no-warnings", "--no-progress"))
            addAll(listOf("--socket-timeout", "20", "--retries", "3", "--force-overwrites"))
            if (!complet) addAll(RAPIDE)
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
                .let { if ("not a bot" in it) "YouTube refuse pour l'instant, il croit à un robot. Réessaie plus tard" else it }
            return trouve?.groupValues?.get(1) to Telechargement.Rate(message, DEFINITIF.containsMatchIn(message))
        }
    }
}

/** Lit la sortie d'un processus ligne par ligne, et l'arrête si le fil est interrompu ou le programme quitté. */
internal fun suivreProcessus(processus: Process, ligne: (String) -> Unit): Int =
    suivreOctets(processus) { flux -> flux.bufferedReader().forEachLine(ligne) }

/** Fil dont l'interruption arrête aussi le programme en cours : sans cela, la lecture de sa sortie continuerait. */
internal class FilArretable(action: Runnable) : Thread(action) {
    @Volatile var processus: Process? = null
    override fun interrupt() { super.interrupt(); processus?.destroy() }
}

/** Exécute [action] à part et l'attend : interrompre le fil appelant arrête aussi le programme en cours. */
internal fun <T> arretable(action: () -> T): T {
    val fil = Executors.newSingleThreadExecutor(::FilArretable)
    try { return fil.submit(Callable { action() }).get() } catch (e: ExecutionException) { throw e.cause ?: e } finally { fil.shutdownNow() }
}

internal fun suivreOctets(processus: Process, lire: (InputStream) -> Unit): Int {
    val fil = Thread.currentThread() as? FilArretable
    fil?.processus = processus
    val arret = Thread { processus.destroy() }
    runCatching { Runtime.getRuntime().addShutdownHook(arret) }
    try {
        if (Thread.interrupted()) throw InterruptedException()
        runCatching { processus.outputStream.close() }
        try { lire(processus.inputStream) } catch (e: IOException) { if (!Thread.currentThread().isInterrupted) throw e }
        val code = processus.waitFor()
        // Un programme arrêté par nous ne dit rien sur le fichier.
        if (Thread.interrupted()) throw InterruptedException()
        return code
    } finally {
        fil?.processus = null
        if (processus.isAlive) { processus.destroy(); processus.waitFor(5, TimeUnit.SECONDS) }
        runCatching { Runtime.getRuntime().removeShutdownHook(arret) }
    }
}

/** Ce qu'on apprend en écoutant un morceau en entier. [duree] en secondes ; [empreinte] nulle s'il est trop court. */
data class Ecoute(val duree: Double, val empreinte: String?)

/** Ce que le cœur attend de ffmpeg. */
interface OutilsAudio {
    /** Décode tout le fichier : durée réelle et empreinte sonore en un seul passage. Null si le fichier est abîmé. */
    fun ecouter(fichier: File): Ecoute?
    /** Métadonnées déjà présentes. Null si le fichier est illisible. */
    fun lire(fichier: File): Lecture?
    /** Copie [source] vers [destination] avec ces métadonnées, sans réencoder. */
    fun copierAvecTags(source: File, destination: File, fiche: Fiche)
    /** Copie [source] en ne changeant que ces métadonnées. [pochette] nulle : celle du morceau est gardée. */
    fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?)
    /** Empreinte exacte du son encodé, sans les étiquettes. Null si le fichier est illisible. */
    fun sceau(fichier: File): String?
    /** Image de la pochette, telle quelle. Null s'il n'y en a pas. */
    fun pochette(fichier: File): ByteArray? = null
}

class Ffmpeg(
    private val programme: Programme = Programme("ffmpeg"),
    private val lecteur: Programme = Programme("ffprobe"),
) : OutilsAudio {
    private class Contenu(val tags: Map<String, String>, val pochette: Boolean, val image: Boolean, val cible: String?, val conteneur: Boolean, val duree: Double, val aac: Boolean)

    private fun ouvrir(fichier: File): Contenu? {
        val sortie = StringBuilder()
        val processus = lecteur.lancer(listOf("-v", "quiet", "-of", "json", "-show_format", "-show_streams", fichier.path))
        if (suivreProcessus(processus) { sortie.append(it) } != 0) return null
        val json = runCatching { Json.parseToJsonElement(sortie.toString()).jsonObject }.getOrNull() ?: return null
        val pistes = json.liste("streams")
        val son = pistes.find { it.texte("codec_type") == "audio" } ?: return null
        val images = pistes.filter { it.texte("codec_type") == "video" }
        // Opus et Ogg rangent leurs tags dans la piste, les autres formats dans le fichier.
        val tags = listOf(son, json.objet("format")).flatMap { it?.objet("tags")?.entries.orEmpty() }
            .associate { (cle, valeur) -> cle.lowercase() to valeur.jsonPrimitive.content.trim() }.filterValues { it.isNotEmpty() }
        val (pochettes, films) = images.partition { it.objet("disposition")?.texte("attached_pic") == "1" }
        val conteneur = json.objet("format")?.texte("format_name").orEmpty().split(',')
        val cible = when (son.texte("codec_name")) {
            "mp3" -> "mp3"
            "aac", "alac" -> "m4a"
            "opus" -> "opus"
            "vorbis" -> "ogg"
            "flac" -> "flac"
            else -> null
        }
        return Contenu(tags, pochettes.isNotEmpty(), films.isNotEmpty(), cible, cible !in setOf("opus", "ogg") || "ogg" in conteneur, json.objet("format")?.texte("duration")?.toDoubleOrNull() ?: 0.0, son.texte("codec_name") == "aac")
    }

    override fun lire(fichier: File): Lecture? {
        val contenu = ouvrir(fichier) ?: return null
        val tags = contenu.tags
        fun trouver(champ: Champ) = when (champ) {
            Champ.POCHETTE -> null
            Champ.PAROLES -> tags.entries.find { it.key.startsWith("lyrics") || it.key == "unsyncedlyrics" }?.value
            Champ.ANNEE -> tags["date"] ?: tags["year"]
            Champ.ARTISTE_ALBUM -> tags["album_artist"] ?: tags["albumartist"]
            else -> tags[champ.cle]
        }
        return Lecture(
            Champ.entries.mapNotNull { c -> trouver(c)?.let { c to it } }.toMap(), contenu.pochette, contenu.image, contenu.cible, contenu.conteneur && contenu.cible == fichier.extension.lowercase(),
            contenu.duree, tags["comment"]?.let(ORIGINE::matchEntire)?.groupValues?.get(1),
        )
    }

    override fun ecouter(fichier: File): Ecoute? {
        val processus = programme.lancer(
            listOf(
                "-nostdin", "-v", "error", "-xerror", "-i", fichier.path, "-map", "0:a:0",
                "-ac", "1", "-ar", "${Chromaprint.FREQUENCE}", "-f", "s16le", "pipe:1",
            ),
            erreursMelees = false,
        )
        val erreurs = AtomicBoolean()
        val ecouteErreurs = thread { runCatching { processus.errorStream.bufferedReader().forEachLine { if (it.isNotBlank()) erreurs.set(true) } } }
        val chromaprint = Chromaprint()
        var sons = 0L
        val code = suivreOctets(processus) { flux ->
            val tampon = ByteArray(1 shl 16)
            var reste = 0
            while (true) {
                val lus = flux.read(tampon, reste, tampon.size - reste)
                if (lus < 0) break
                val total = reste + lus
                for (i in 0 until total - 1 step 2) chromaprint.ajouter((tampon[i].toInt() and 0xff or (tampon[i + 1].toInt() shl 8)).toShort())
                sons += total / 2
                reste = total % 2
                if (reste == 1) tampon[0] = tampon[total - 1]
            }
        }
        ecouteErreurs.join()
        return if (code != 0 || erreurs.get() || sons == 0L) null else Ecoute(sons.toDouble() / Chromaprint.FREQUENCE, chromaprint.empreinte())
    }

    override fun copierAvecTags(source: File, destination: File, fiche: Fiche) = ecrire(source, destination, fiche.tags(), fiche.pochette)

    override fun modifier(source: File, destination: File, tags: Map<Champ, String>, pochette: ByteArray?) {
        val contenu = ouvrir(source) ?: throw IOException("${source.name} est illisible")
        val gardes = contenu.tags - SANS_INTERET - tags.keys.flatMap { listOf(it.cle) + AUTRES_NOMS[it].orEmpty() }.toSet()
        ecrire(source, destination, gardes + tags.mapKeys { it.key.cle }, pochette ?: if (contenu.pochette) extrairePochette(source) else null)
    }

    override fun pochette(fichier: File): ByteArray? = try { extrairePochette(fichier) } catch (_: IOException) { null }

    private fun extrairePochette(source: File): ByteArray {
        var image = ByteArray(0)
        val processus = programme.lancer(listOf("-nostdin", "-v", "quiet", "-i", source.path, "-map", "0:v:0", "-frames:v", "1", "-c", "copy", "-f", "image2pipe", "pipe:1"), erreursMelees = false)
        if (suivreOctets(processus) { image = it.readBytes() } != 0) throw IOException("la pochette de ${source.name} est illisible")
        // Certains logiciels laissent des octets parasites avant l'image.
        val debut = (0..minOf(16, image.size - 4)).firstOrNull { i -> SIGNATURES.any { s -> s.indices.all { image[i + it] == s[it] } } }
            ?: throw IOException("la pochette de ${source.name} est illisible")
        return image.copyOfRange(debut, image.size)
    }

    override fun sceau(fichier: File): String? {
        val sortie = StringBuilder()
        // Dans un « .aac » brut, chaque bloc de son porte un en-tête que le M4A n'a pas : sans l'ôter, le même son semblerait différent.
        val sansEntetes = if (ouvrir(fichier)?.aac == true) listOf("-bsf:a", "aac_adtstoasc") else emptyList()
        val code = lancer(listOf("-v", "quiet", "-i", fichier.path, "-map", "0:a:0", "-c", "copy") + sansEntetes + listOf("-f", "md5", "-")) { sortie.append(it) }
        return sortie.toString().takeIf { code == 0 && it.startsWith("MD5=") }
    }

    private fun ecrire(source: File, destination: File, etiquettes: Map<String, String>, pochette: ByteArray?) {
        // Opus et Ogg ont le même format d'étiquettes.
        val opus = destination.extension in setOf("opus", "ogg")
        val tags = File(destination.path + ".txt")
        val image = File(destination.path + ".img")
        try {
            // Opus range ses tags et sa pochette dans la piste, les autres formats dans le fichier.
            // On passe par un fichier : paroles et pochette dépassent la taille permise pour un argument.
            val pochetteOpus = pochette?.takeIf { opus }?.let { mapOf("METADATA_BLOCK_PICTURE" to blocImage(it)) }.orEmpty()
            tags.writeText(";FFMETADATA1\n" + (etiquettes + pochetteOpus).map { (cle, valeur) -> "$cle=${echapper(valeur)}\n" }.joinToString(""))
            val arguments = mutableListOf("-v", "error", "-y", "-i", source.path, "-i", tags.path)
            if (pochette != null && !opus) {
                image.writeBytes(pochette)
                arguments += listOf("-i", image.path, "-map", "2:v:0", "-disposition:v:0", "attached_pic", "-metadata:s:v:0", "comment=Cover (front)")
            }
            arguments += listOf("-map", "0:a:0", "-c", "copy")
            arguments += if (opus) listOf("-map_metadata", "-1", "-map_metadata:s:a:0", "1:g") else listOf("-map_metadata", "1")
            val journal = StringBuilder()
            val code = lancer(arguments + destination.path) { journal.appendLine(it) }
            if (code != 0) throw IOException("ffmpeg n'a pas pu écrire les tags : ${journal.trim().take(300)}")
        } finally {
            tags.delete(); image.delete()
        }
    }

    private fun echapper(texte: String) = texte.replace(Regex("""[=;#\\\n]""")) { "\\" + it.value }

    private companion object {
        /** Commentaire que la récolte écrit dans chaque morceau. */
        val ORIGINE = Regex("""https://youtu\.be/([\w-]{11})""")
        /** Écrites par ffmpeg lui-même, ou propres au conteneur. */
        val SANS_INTERET = setOf("encoder", "major_brand", "minor_version", "compatible_brands", "creation_time", "handler_name", "vendor_id", "language", "metadata_block_picture")
        val SIGNATURES = listOf(byteArrayOf(-1, -40, -1), byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        val AUTRES_NOMS = mapOf(Champ.ANNEE to listOf("year"), Champ.ARTISTE_ALBUM to listOf("albumartist"), Champ.PAROLES to listOf("unsyncedlyrics"))
    }

    /** Bloc image du format FLAC, repris par Opus. Taille et couleurs laissées à zéro : les lecteurs lisent l'image. */
    private fun blocImage(image: ByteArray): String {
        val type = (if (image.first() == 0x89.toByte()) "image/png" else "image/jpeg").toByteArray()
        val bloc = ByteBuffer.allocate(32 + type.size + image.size)
            .putInt(3).putInt(type.size).put(type).putInt(0).putInt(0).putInt(0).putInt(0).putInt(0).putInt(image.size).put(image)
        return Base64.getEncoder().encodeToString(bloc.array())
    }

    private fun lancer(arguments: List<String>, ligne: (String) -> Unit) =
        suivreProcessus(programme.lancer(listOf("-nostdin") + arguments), ligne)
}
