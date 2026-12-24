package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

enum class EtatRetouche { PREVUE, FAITE, ANNULEE }

/** Métadonnées écrites dans [fichier]. [avant] et [apres] : empreintes du fichier entier, pour ne jamais écraser autre chose. */
data class Retouche(
    val id: String, val fichier: File, val date: Instant, val champs: List<Champ>,
    val avant: String, val apres: String, val modifieAvant: Long, val etat: EtatRetouche,
)

/** Raison, affichable telle quelle, de ne pas toucher un fichier. */
class RetoucheRefusee(message: String) : Exception(message)

/**
 * Applique les propositions validées, et garde de quoi rendre chaque fichier à l'octet près pendant [CONSERVATION].
 */
class Retouches(
    donnees: File, private val bibliotheque: Bibliotheque, private val audio: OutilsAudio, private val propositions: Propositions,
    private val maintenant: () -> Instant = Instant::now,
) {
    private val attente = File(donnees, "attente")
    private val sauvegardes = File(donnees, "sauvegardes")
    private val lignes = LignesSures(File(donnees, "retouches.jsonl"))
    private val toutes = lignes.lire {
        Retouche(
            it.texte("id")!!, File(it.texte("fichier")!!), Instant.parse(it.texte("date")!!),
            it["champs"]!!.jsonArray.map { c -> Champ.valueOf(c.jsonPrimitive.content) },
            it.texte("avant")!!, it.texte("apres")!!, it.texte("modifieAvant")!!.toLong(), EtatRetouche.valueOf(it.texte("etat")!!),
        )
    }.associateByTo(LinkedHashMap()) { it.id }

    init {
        // Coupure entre la sauvegarde et sa note : le fichier dit si la retouche a eu lieu.
        toutes.values.filter { it.etat == EtatRetouche.PREVUE }.forEach {
            if (it.fichier.exists() && empreinteSure(it.fichier.readBytes()) == it.apres) noter(it.copy(etat = EtatRetouche.FAITE)) else oublier(it)
        }
        toutes.values.filter { Duration.between(it.date, maintenant()) > CONSERVATION }.forEach(::oublier)
        // Sauvegarde écrite juste avant une coupure, jamais notée.
        sauvegardes.listFiles().orEmpty().filter { it.name !in toutes }.forEach { it.delete() }
    }

    /** Celles qu'on peut encore annuler, de la plus récente à la plus ancienne. */
    @Synchronized fun annulables(): List<Retouche> = toutes.values.filter { it.etat == EtatRetouche.FAITE && File(sauvegardes, it.id).exists() }.reversed()

    /** Écrit [changements] dans le fichier de [p]. Le son n'est ni réencodé ni touché. */
    @Synchronized fun appliquer(p: Proposition, changements: List<Changement> = p.changements.filter(p::coche)): Retouche {
        val fichier = p.fichier
        if (changements.isEmpty()) throw RetoucheRefusee("Rien à appliquer")
        if (!p.aJour) throw RetoucheRefusee("${fichier.name} a changé depuis le scan")
        val vraie = audio.lire(fichier)?.extension
        if (vraie != null && vraie != fichier.extension.lowercase()) throw RetoucheRefusee("${fichier.name} n'est pas un vrai .${fichier.extension} mais un .$vraie")
        if (fichier.extension.lowercase() !in FORMATS) throw RetoucheRefusee("Les fichiers .${fichier.extension} ne peuvent pas recevoir ces métadonnées")
        attente.mkdirs()
        val nouveau = File(attente, "retouche.${fichier.extension.lowercase()}")
        try {
            val textes = changements.filter { it.champ != Champ.POCHETTE }.associate { it.champ to it.apres }
            val pochette = changements.find { it.champ == Champ.POCHETTE }?.let { propositions.pochette(it).readBytes() }
            audio.modifier(fichier, nouveau, textes, pochette)
            verifier(fichier, nouveau, changements)
            val original = fichier.readBytes()
            val octets = nouveau.readBytes()
            val r = Retouche(
                maintenant().toEpochMilli().toString(36) + "-" + empreinteTexte(fichier.path.toByteArray()).take(6), fichier, maintenant(),
                changements.map { it.champ }, empreinteSure(original), empreinteSure(octets), fichier.lastModified(), EtatRetouche.PREVUE,
            )
            sauvegardes.mkdirs()
            Difference.ecrire(File(sauvegardes, r.id), original, octets)
            noter(r)
            bibliotheque.ranger(nouveau, fichier)
            return r.copy(etat = EtatRetouche.FAITE).also { noter(it); classer(fichier) }
        } finally { nouveau.delete() }
    }

    /** Rend le fichier exactement comme avant la retouche. */
    @Synchronized fun annuler(r: Retouche) {
        val actuel = if (r.fichier.exists()) r.fichier.readBytes() else throw RetoucheRefusee("${r.fichier.name} n'est plus là")
        if (empreinteSure(actuel) != r.apres) throw RetoucheRefusee("${r.fichier.name} a changé depuis cette modification")
        val original = Difference.lire(File(sauvegardes, r.id), actuel)
        if (empreinteSure(original) != r.avant) throw RetoucheRefusee("La sauvegarde de ${r.fichier.name} est abîmée")
        attente.mkdirs()
        val temporaire = File(attente, "annulation")
        try {
            temporaire.writeBytes(original)
            bibliotheque.ranger(temporaire, r.fichier)
        } finally { temporaire.delete() }
        r.fichier.setLastModified(r.modifieAvant)
        oublier(r)
        classer(r.fichier)
    }

    /** L'utilisateur a tranché : on ne lui repropose rien tant que le fichier ne change pas. */
    fun classer(fichier: File) = propositions.noter(Proposition(fichier, fichier.length(), fichier.lastModified()))

    private fun verifier(ancien: File, nouveau: File, changements: List<Changement>) {
        if (audio.sceau(ancien).let { it == null || it != audio.sceau(nouveau) }) throw IOException("le son de ${ancien.name} aurait changé, rien n'a été modifié")
        val relu = audio.lire(nouveau) ?: throw IOException("${ancien.name} serait devenu illisible, rien n'a été modifié")
        val manquants = changements.filter { c -> if (c.champ == Champ.POCHETTE) !relu.pochette else relu.tags[c.champ].isNullOrEmpty() }
        if (manquants.isNotEmpty()) throw IOException("${manquants.joinToString { it.champ.nom }} : impossible à écrire dans ${ancien.name}, rien n'a été modifié")
    }

    private fun oublier(r: Retouche) { File(sauvegardes, r.id).delete(); if (r.etat != EtatRetouche.ANNULEE) noter(r.copy(etat = EtatRetouche.ANNULEE)) }

    private fun noter(r: Retouche) {
        lignes.ajouter(listOf(buildJsonObject {
            put("id", r.id); put("fichier", r.fichier.path); put("date", r.date.toString())
            putJsonArray("champs") { r.champs.forEach { add(it.name) } }
            put("avant", r.avant); put("apres", r.apres); put("modifieAvant", r.modifieAvant); put("etat", r.etat.name)
        }))
        toutes[r.id] = r
    }

    companion object {
        val CONSERVATION: Duration = Duration.ofDays(90)
        private val FORMATS = setOf("mp3", "m4a", "opus", "ogg", "flac")
    }
}

/**
 * Empreinte confirmée par un second calcul. Sur une machine d'essai, Java a parfois rendu une empreinte fausse
 * pour des octets intacts (cause non trouvée) : une seule erreur suffirait à refuser une annulation.
 */
private fun empreinteSure(octets: ByteArray): String {
    var precedente = empreinteTexte(octets)
    repeat(10) { empreinteTexte(octets).let { if (it == precedente) return it; precedente = it } }
    throw IOException("les calculs de cet ordinateur ne concordent pas, rien n'a été modifié")
}

/**
 * Sauvegarde compacte : le son, identique dans les deux versions, n'est pas gardé deux fois.
 * Fichier : début du bloc commun dans l'original et dans le nouveau, sa longueur, puis le reste de l'original.
 */
internal object Difference {
    private const val REPERE = 4096

    fun ecrire(sauvegarde: File, original: ByteArray, nouveau: ByteArray) {
        val (o, n, longueur) = commun(original, nouveau)
        java.io.FileOutputStream(sauvegarde).use { flux ->
            java.io.DataOutputStream(flux.buffered()).apply {
                writeInt(o); writeInt(n); writeInt(longueur)
                write(original, 0, o); write(original, o + longueur, original.size - o - longueur)
                flush()
            }
            flux.fd.sync()
        }
    }

    fun lire(sauvegarde: File, nouveau: ByteArray): ByteArray = java.io.DataInputStream(sauvegarde.inputStream().buffered()).use {
        val (o, n, longueur) = Triple(it.readInt(), it.readInt(), it.readInt())
        val reste = it.readBytes()
        ByteArray(reste.size + longueur).also { original ->
            reste.copyInto(original, 0, 0, o)
            nouveau.copyInto(original, o, n, n + longueur)
            reste.copyInto(original, o + longueur, o)
        }
    }

    /** Cherche dans [b] un repère pris au milieu de [a], puis étend l'égalité des deux côtés. */
    private fun commun(a: ByteArray, b: ByteArray): Triple<Int, Int, Int> {
        if (a.size < REPERE * 2) return Triple(0, 0, 0)
        val milieu = a.size / 2
        // Les étiquettes déplacent le son d'un bloc : le même décalage vaut pour tout le fichier.
        val n = (0..b.size - REPERE).firstOrNull { d -> b[d] == a[milieu] && b[d + 1] == a[milieu + 1] && (0 until REPERE).all { b[d + it] == a[milieu + it] } }
            ?: return Triple(0, 0, 0)
        var avant = 0
        while (milieu - avant > 0 && n - avant > 0 && a[milieu - avant - 1] == b[n - avant - 1]) avant++
        var apres = REPERE
        while (milieu + apres < a.size && n + apres < b.size && a[milieu + apres] == b[n + apres]) apres++
        return Triple(milieu - avant, n - avant, avant + apres)
    }
}
