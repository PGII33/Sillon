package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException

/** Choix gardés d'une récolte à l'autre. [quotidienne] n'a d'effet que sur Android. [majSeule] : Sillon se met à jour sans qu'on le demande. */
data class Reglages(val mp3: Boolean = false, val lrc: Boolean = false, val quotidienne: Boolean = false, val majSeule: Boolean = true, val theme: ThemeVoulu = ThemeVoulu.SYSTEME)
enum class ThemeVoulu(val nom: String) { SYSTEME("Système"), CLAIR("Clair"), SOMBRE("Sombre") }

/**
 * Tout ce que Sillon garde sur un appareil. [config] : choix et secrets ; [donnees] : journal, historique, cache.
 * [parDefaut] : bibliothèque proposée tant que l'utilisateur n'a rien choisi.
 */
class Espace(private val config: File, val donnees: File, private val parDefaut: File? = null) {
    private val fichierClient = File(config, "client_secret.json")
    private val fichierJeton = File(config, "jeton")
    private val fichierCle = File(config, "acoustid_key")
    private val fichierBibliotheque = File(config, "bibliotheque")
    private val fichierExclusions = File(config, "exclusions")
    private val fichierReglages = File(config, "reglages.json")

    val sources = PlaylistsSources(File(config, "sources.tsv"))
    val clesAcoustId = ClesAcoustId(fichierCle, File(config, "acoustid_utilisateur"))
    fun historique() = historique(donnees)
    /** Les dernières récoltes, faites ici ou par la commande, la plus récente d'abord. */
    fun recoltes(combien: Int = 40): List<Passage> = Passages(donnees).derniers(combien)
    fun metadonnees() = Metadonnees(File(donnees, "cache"), clesAcoustId)

    // ---- Google

    val clientPresent: Boolean get() = fichierClient.exists()
    val connecte: Boolean get() = clientPresent && fichierJeton.exists()

    /** Garde le JSON téléchargé chez Google, après avoir vérifié que c'est le bon. */
    fun importerClient(json: String) {
        val essai = File.createTempFile("client", ".json", config.apply { mkdirs() })
        try {
            essai.writeText(json)
            try { ClientGoogle.lire(essai) } catch (_: Exception) {
                throw ConnexionRequise("Ce fichier n'est pas un client Google de type « Application de bureau »")
            }
        } finally { essai.delete() }
        ecrirePrive(fichierClient, json)
        // Le jeton appartient à l'ancien client.
        fichierJeton.delete()
        connexion = null
    }

    private var connexion: ConnexionGoogle? = null
    @Synchronized fun connexion() = connexion ?: ConnexionGoogle(ClientGoogle.lire(fichierClient), fichierJeton).also { connexion = it }
    fun youtube(): PlaylistsYoutube = connexion().let { ApiYoutube(jeton = it::jeton) }

    // ---- AcoustID

    fun choisirCleAcoustId(cle: String) = ecrirePrive(fichierCle, cle.trim())

    // ---- Bibliothèque

    val bibliotheque: File? get() = fichierBibliotheque.takeIf { it.exists() }?.let { File(it.readText().trim()) } ?: parDefaut

    /** La bibliothèque, prête à recevoir des morceaux. */
    internal fun bibliothequeOuverte(): File {
        val dossier = bibliotheque ?: throw IOException("aucun dossier de musique choisi")
        if (!dossier.isDirectory && !dossier.mkdirs() || !dossier.canWrite()) throw IOException("impossible d'écrire dans $dossier")
        return dossier
    }

    /** Rend faux si [dossier] n'est pas un dossier où écrire. */
    fun choisirBibliotheque(dossier: File): Boolean {
        val choisi = dossier.absoluteFile.normalize()
        if (!choisi.isDirectory || !choisi.canWrite()) return false
        config.mkdirs()
        fichierBibliotheque.writeText(choisi.path)
        return true
    }

    /** Dossiers de la bibliothèque ignorés par le scan, relatifs à elle. */
    var exclusions: List<String>
        get() = fichierExclusions.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }.orEmpty()
        set(liste) { config.mkdirs(); fichierExclusions.writeText(liste.distinct().sorted().joinToString("") { "$it\n" }) }

    /** Celles des morceaux de la bibliothèque, hors dossiers exclus. */
    fun propositions(): Propositions {
        val dossier = bibliotheque
        val exclus = dossier?.let { d -> exclusions.map { File(d, it).normalize() } }.orEmpty()
        return Propositions(donnees) { f -> dossier != null && f.startsWith(dossier) && exclus.none(f::startsWith) }
    }
    /** Image d'un changement de pochette, sans relire toutes les propositions. */
    fun pochetteProposee(c: Changement) = File(dossierPochettes(donnees), c.apres)
    val doublonsIgnores by lazy { DoublonsIgnores(donnees) }
    fun retouches(bibliotheque: Bibliotheque, audio: OutilsAudio, propositions: Propositions) = Retouches(donnees, bibliotheque, audio, propositions)

    // ---- Images des conseils

    private val dossierImages = File(donnees, "images")

    /** Image du web, gardée 30 jours. Null si elle est introuvable. */
    fun image(adresse: String): ByteArray? {
        if (!adresse.startsWith("https://")) return null
        val garde = File(dossierImages, empreinteTexte(adresse.toByteArray()))
        if (garde.exists()) return garde.readBytes()
        val image = try { http(adresse, delaiMs = 10_000) } catch (_: IOException) { return null }
        if (image.code != 200) return null
        dossierImages.mkdirs()
        // La première image d'une session fait le ménage.
        if (!imagesTriees) { imagesTriees = true; dossierImages.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 30L * 24 * 3600 * 1000 }.forEach { it.delete() } }
        val temporaire = File.createTempFile("image", null, dossierImages)
        temporaire.writeBytes(image.octets)
        temporaire.renameTo(garde)
        return image.octets
    }
    @Volatile private var imagesTriees = false

    // ---- Réglages

    var reglages: Reglages
        get() {
            val json = runCatching { Json.parseToJsonElement(fichierReglages.readText()).jsonObject }.getOrNull() ?: return Reglages()
            fun vrai(cle: String) = json.texte(cle) == "true"
            return Reglages(vrai("mp3"), vrai("lrc"), vrai("quotidienne"), json.texte("majSeule") != "false", ThemeVoulu.entries.find { it.name == json.texte("theme") } ?: ThemeVoulu.SYSTEME)
        }
        set(r) {
            config.mkdirs()
            fichierReglages.writeText(buildJsonObject { put("mp3", r.mp3); put("lrc", r.lrc); put("quotidienne", r.quotidienne); put("majSeule", r.majSeule); put("theme", r.theme.name) }.toString())
        }
}
