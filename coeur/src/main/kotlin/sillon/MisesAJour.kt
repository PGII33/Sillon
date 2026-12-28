package sillon

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/** Version de Sillon, « 1.2.3 ». */
data class Version(val majeure: Int, val mineure: Int, val correctif: Int) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, { it.majeure }, { it.mineure }, { it.correctif })
    override fun toString() = "$majeure.$mineure.$correctif"

    companion object {
        private val FORME = Regex("""v?(\d+)\.(\d+)\.(\d+)""")
        /** « 1.2.3 » ou « v1.2.3 ». Null pour tout le reste, comme une version d'essai. */
        fun lire(texte: String): Version? = FORME.matchEntire(texte.trim())?.destructured?.let { (a, b, c) -> runCatching { Version(a.toInt(), b.toInt(), c.toInt()) }.getOrNull() }
        val ACTUELLE: Version by lazy { lire(Version::class.java.getResource("/sillon-version.txt")!!.readText())!! }
    }
}

/** D'où viennent les nouvelles versions, et comment les mettre en place sur ce système. */
interface SourceDeVersions {
    /** La dernière publiée. Null s'il n'y en a pas pour cet appareil. */
    fun derniere(): Version?
    /** Télécharge ou construit [version], sans rien changer à celle qui tourne. [avance] : de 0 à 1, si elle est connue. */
    fun preparer(version: Version, avance: (Float) -> Unit)
    /** Passe à [version], déjà préparée. L'appli peut s'arrêter aussitôt. */
    fun installer(version: Version)
    /** Faux quand préparer coûterait à l'utilisateur, comme en 4G : on attend alors sa demande. */
    val libre: Boolean get() = true
}

/** [nouvelle] : plus récente que celle qui tourne. [prete] : il ne reste qu'à l'installer. */
data class SuiviVersions(val nouvelle: Version? = null, val prete: Boolean = false, val cherche: Boolean = false, val prepare: Boolean = false, val avance: Float? = null, val erreur: String? = null, val verifiee: Boolean = false)

/** Garde Sillon à jour. Chaque méthode longue s'exécute sur le fil appelant. */
class MisesAJour(private val source: SourceDeVersions, val actuelle: Version = Version.ACTUELLE) {
    private val etat = MutableStateFlow(SuiviVersions())
    val suivi: StateFlow<SuiviVersions> = etat

    /** Cherche une nouvelle version et la prépare. [seule] : sans que l'utilisateur l'ait demandé. */
    @Synchronized fun chercher(seule: Boolean) {
        etat.update { it.copy(cherche = true, erreur = null) }
        try {
            val nouvelle = arretable { source.derniere() }?.takeIf { it > actuelle }
            etat.update { it.copy(nouvelle = nouvelle, prete = it.prete && it.nouvelle == nouvelle, cherche = false, verifiee = true) }
            if (nouvelle == null || etat.value.prete || seule && !source.libre) return
            etat.update { it.copy(prepare = true, avance = null) }
            arretable { source.preparer(nouvelle) { a -> etat.update { it.copy(avance = a) } } }
            etat.update { it.copy(prete = true) }
        } catch (e: InterruptedException) { throw e } catch (e: Exception) { etat.update { it.copy(erreur = if (e is MiseAJourImpossible) e.message else expliquer(e)) } }
        finally { etat.update { it.copy(cherche = false, prepare = false, avance = null) } }
    }

    fun installer() {
        val s = etat.value
        if (!s.prete) return
        try { source.installer(s.nouvelle!!) } catch (e: Exception) { refuser(if (e is MiseAJourImpossible) e.message!! else expliquer(e)) }
    }
    fun refuser(raison: String) = etat.update { it.copy(erreur = raison) }
}

class MiseAJourImpossible(message: String) : IOException(message)

/**
 * Versions publiées sur GitHub, une par étiquette « v1.2.3 ». [suffixe] : fin du nom du fichier voulu.
 * [dossier] ne contient que des fichiers entiers et vérifiés.
 */
class VersionsGitHub(private val dossier: File, private val suffixe: String, private val api: String = "https://api.github.com/repos/$DEPOT") {
    private class Publication(val version: Version, val adresse: String, val taille: Long, val empreinte: String)
    private var connue: Publication? = null

    fun derniere(): Version? {
        val reponse = http("$api/releases/latest", entetes = mapOf("Accept" to "application/vnd.github+json"), delaiMs = 15_000)
        when (reponse.code) {
            200 -> {}
            // Rien de publié.
            404 -> return null
            403, 429 -> throw MiseAJourImpossible("GitHub refuse la demande, réessaie plus tard")
            else -> throw MiseAJourImpossible("GitHub a répondu ${reponse.code}")
        }
        val version = Version.lire(reponse.json.texte("tag_name").orEmpty()) ?: return null
        val fichier = reponse.json.liste("assets").find { it.texte("name").orEmpty().endsWith(suffixe) } ?: return null
        val empreinte = fichier.texte("digest")?.removePrefix("sha256:") ?: throw MiseAJourImpossible("Version $version publiée sans empreinte")
        connue = Publication(version, fichier.texte("url")!!, fichier.texte("size")!!.toLong(), empreinte)
        return version
    }

    fun fichier(version: Version) = File(dossier, "$version$suffixe")

    fun telecharger(version: Version, avance: (Float) -> Unit) {
        val p = connue?.takeIf { it.version == version } ?: throw MiseAJourImpossible("Version $version inconnue")
        val voulu = fichier(version)
        if (voulu.exists()) return
        dossier.mkdirs()
        dossier.listFiles().orEmpty().forEach { it.delete() }
        val partiel = File(dossier, "partiel")
        val calcul = MessageDigest.getInstance("SHA-256")
        val connexion = ouvrir(p.adresse)
        try {
            connexion.inputStream.use { entree ->
                partiel.outputStream().use { sortie ->
                    val tampon = ByteArray(64 * 1024)
                    var recus = 0L
                    while (true) {
                        if (Thread.interrupted()) throw InterruptedException()
                        val n = entree.read(tampon)
                        if (n < 0) break
                        sortie.write(tampon, 0, n); calcul.update(tampon, 0, n); recus += n
                        if (p.taille > 0) avance((recus.toFloat() / p.taille).coerceAtMost(1f))
                    }
                }
            }
        } finally { connexion.disconnect() }
        if (calcul.digest().joinToString("") { "%02x".format(it) } != p.empreinte) { partiel.delete(); throw MiseAJourImpossible("Téléchargement abîmé, réessaie") }
        if (!partiel.renameTo(voulu)) throw IOException("impossible d'écrire dans $dossier")
    }

    private fun ouvrir(adresse: String): HttpURLConnection {
        val c = URI(adresse).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("Accept", "application/octet-stream")
        if (c.responseCode != 200) { c.disconnect(); throw MiseAJourImpossible("GitHub a répondu ${c.responseCode}") }
        return c
    }

    /** Efface ce qui a déjà servi. */
    fun oublier(jusqua: Version) = dossier.listFiles().orEmpty().filter { f -> Version.lire(f.name.removeSuffix(suffixe)).let { it == null || it <= jusqua } }.forEach { it.delete() }

    companion object { const val DEPOT = "PGII33/Sillon" }
}
