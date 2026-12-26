package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

enum class EtatRetouche { PREVUE, FAITE, ANNULEE }

/** Ce qui a été fait à [fichier], devenu [vers]. Sans [champs], il a seulement changé de nom ou de conteneur. [avant] et [apres] : empreintes du fichier entier, pour ne jamais écraser autre chose. */
data class Retouche(
    val id: String, val fichier: File, val date: Instant, val champs: List<Champ>,
    val avant: String, val apres: String, val modifieAvant: Long, val etat: EtatRetouche, val vers: File = fichier,
) {
    /** Le fichier a été effacé : [apres] est vide, et sa sauvegarde est entière. */
    val suppression: Boolean get() = apres.isEmpty()
}

/** Raison, affichable telle quelle, de ne pas toucher un fichier. */
open class RetoucheRefusee(message: String) : Exception(message)

/** Réparer ce fichier ferait perdre la vidéo qu'il contient. */
class VideoPerdue(fichier: File) : RetoucheRefusee("${fichier.name} contient une vidéo, qui serait perdue")

/**
 * Applique les propositions validées, et garde de quoi rendre chaque fichier à l'octet près pendant [CONSERVATION].
 */
class Retouches(
    donnees: File, private val bibliotheque: Bibliotheque, private val audio: OutilsAudio, private val propositions: Propositions,
    private val maintenant: () -> Instant = Instant::now,
) {
    private val attente = File(donnees, "attente")
    private val sauvegardes = File(donnees, "sauvegardes")
    private val journal = Journal(File(donnees, "journal.jsonl"))
    private val lignes = LignesSures(File(donnees, "retouches.jsonl"))
    private val toutes = lignes.lire {
        Retouche(
            it.texte("id")!!, File(it.texte("fichier")!!), Instant.parse(it.texte("date")!!),
            it["champs"]!!.jsonArray.map { c -> Champ.valueOf(c.jsonPrimitive.content) },
            it.texte("avant")!!, it.texte("apres")!!, it.texte("modifieAvant")!!.toLong(), EtatRetouche.valueOf(it.texte("etat")!!),
            File(it.texte("vers") ?: it.texte("fichier")!!),
        )
    }.associateByTo(LinkedHashMap()) { it.id }

    init {
        // Coupure entre la sauvegarde et sa note : le fichier dit si la retouche a eu lieu.
        toutes.values.filter { it.etat == EtatRetouche.PREVUE }.forEach {
            if (it.suppression) { if (it.fichier.exists()) oublier(it) else noter(it.copy(etat = EtatRetouche.FAITE)) }
            else if (it.vers.exists() && empreinteSure(it.vers.readBytes()) == it.apres) {
                if (it.vers != it.fichier && it.fichier.exists() && empreinteSure(it.fichier.readBytes()) == it.avant) it.fichier.delete()
                noter(it.copy(etat = EtatRetouche.FAITE))
                suivre(it.fichier, it.vers, restants(it.fichier, it.champs))
            } else oublier(it)
        }
        toutes.values.filter { Duration.between(it.date, maintenant()) > CONSERVATION }.forEach(::oublier)
        // Sauvegarde écrite juste avant une coupure, jamais notée.
        sauvegardes.listFiles().orEmpty().filter { it.name !in toutes }.forEach { it.delete() }
    }

    /** Celles qu'on peut encore annuler, de la plus récente à la plus ancienne. */
    @Synchronized fun annulables(): List<Retouche> = toutes.values.filter { it.etat == EtatRetouche.FAITE && File(sauvegardes, it.id).exists() }.reversed()

    /** Écrit [changements] dans le fichier de [p]. Le son n'est ni réencodé ni touché. [garderReste] : ce qui n'est pas appliqué reste proposé, au lieu d'être écarté. */
    @Synchronized fun appliquer(p: Proposition, changements: List<Changement> = p.changements.filter(p::coche), garderReste: Boolean = false): Retouche {
        val fichier = p.fichier
        if (changements.isEmpty()) throw RetoucheRefusee("Rien à appliquer")
        if (!p.aJour) throw RetoucheRefusee("${fichier.name} a changé depuis le scan")
        val lecture = audio.lire(fichier) ?: throw RetoucheRefusee("${fichier.name} est illisible")
        if (lecture.cible != null && !lecture.conforme) throw RetoucheRefusee("${fichier.name} n'est pas un vrai .${fichier.extension} : répare-le d'abord")
        if (fichier.extension.lowercase() !in FORMATS) throw RetoucheRefusee("Les fichiers .${fichier.extension} ne peuvent pas recevoir ces métadonnées")
        attente.mkdirs()
        val nouveau = File(attente, "retouche.${fichier.extension.lowercase()}")
        try {
            val textes = changements.filter { it.champ != Champ.POCHETTE }.associate { it.champ to it.apres }
            val pochette = changements.find { it.champ == Champ.POCHETTE }?.let { propositions.pochette(it).readBytes() }
            audio.modifier(fichier, nouveau, textes, pochette)
            verifier(fichier, nouveau, changements)
            return remplacer(fichier, nouveau, fichier, changements.map { it.champ }, if (garderReste) p.changements - changements.toSet() else emptyList())
        } finally { nouveau.delete() }
    }

    /**
     * Donne à un faux « .mp3 » (ou à un « .webm ») l'extension et le conteneur de son vrai format, sans réencoder.
     * [abandonnerImage] : accepter de perdre la vidéo qu'il contient.
     */
    @Synchronized fun reparer(fichier: File, abandonnerImage: Boolean = false): Retouche {
        val lecture = audio.lire(fichier) ?: throw RetoucheRefusee("${fichier.name} est illisible")
        val cible = lecture.cible ?: throw RetoucheRefusee("Sillon ne connaît pas le format de ${fichier.name}")
        if (lecture.conforme) throw RetoucheRefusee("${fichier.name} n'a pas besoin de réparation")
        if (lecture.image && !abandonnerImage) throw VideoPerdue(fichier)
        attente.mkdirs()
        val nouveau = File(attente, "retouche.$cible")
        try {
            audio.modifier(fichier, nouveau, emptyMap(), null)
            verifier(fichier, nouveau, emptyList())
            return remplacer(fichier, nouveau, bibliotheque.voisin(fichier, cible))
        } finally { nouveau.delete() }
    }

    /**
     * Où ce morceau irait selon le rangement de Sillon. Null s'il y est déjà, ou si ses étiquettes ne sont pas fiables :
     * proposition encore à trancher, ou artiste jamais confirmé (souvent le nom d'une chaîne) et pas d'album.
     */
    fun placeIdeale(fichier: File, reservees: Set<String> = emptySet()): File? {
        val connu = propositions[fichier]?.takeIf { it.aJour }
        if (connu != null && connu.changements.any { it.champ in Champ.RANGEMENT }) return null
        val tags = audio.lire(fichier)?.tags ?: return null
        if (tags[Champ.ALBUM] == null && (connu == null || connu.note != null)) return null
        val fiche = Fiche(
            tags[Champ.TITRE] ?: return null, tags[Champ.ARTISTE] ?: return null, tags[Champ.ARTISTE_ALBUM], tags[Champ.ALBUM],
            piste = tags[Champ.PISTE]?.substringBefore('/')?.trim()?.toIntOrNull(),
        )
        return bibliotheque.place(fiche, fichier.extension.lowercase(), reservees, sauf = fichier).takeIf { mots(it.path) != mots(fichier.path) }
    }

    /** Change un morceau de place, sans toucher à son contenu. */
    @Synchronized fun deplacer(fichier: File, vers: File): Retouche {
        if (vers.exists()) throw RetoucheRefusee("${vers.name} existe déjà")
        return remplacer(fichier, fichier, vers)
    }

    /** Efface un morceau en trop, après l'avoir mis de côté en entier. [garde] : l'exemplaire qui reste, que la récolte tiendra pour acquis à sa place. */
    @Synchronized fun supprimer(fichier: File, garde: File): Retouche {
        if (!fichier.exists()) throw RetoucheRefusee("${fichier.name} n'est plus là")
        if (!garde.exists() || garde.canonicalFile == fichier.canonicalFile) throw RetoucheRefusee("${fichier.name} est le dernier exemplaire")
        val original = fichier.readBytes()
        val r = Retouche(nouvelId(fichier), fichier, maintenant(), emptyList(), empreinteSure(original), "", fichier.lastModified(), EtatRetouche.PREVUE)
        sauvegardes.mkdirs()
        val sauvegarde = File(sauvegardes, r.id)
        java.io.FileOutputStream(sauvegarde).use { it.write(original); it.fd.sync() }
        if (empreinteSure(sauvegarde.readBytes()) != r.avant) { sauvegarde.delete(); throw IOException("la sauvegarde de ${fichier.name} est abîmée, rien n'a été effacé") }
        noter(r)
        if (!fichier.delete()) { oublier(r); throw IOException("impossible d'effacer ${fichier.name}") }
        journal.deplacer(fichier.path, garde.path)
        effacerDossiersVides(fichier)
        return r.copy(etat = EtatRetouche.FAITE).also(::noter)
    }

    private fun nouvelId(fichier: File) = maintenant().toEpochMilli().toString(36) + "-" + empreinteTexte("${fichier.path} ${toutes.size}".toByteArray()).take(6)

    /** Sauvegarde, note, écrit [contenu] dans [vers], puis seulement efface l'ancien fichier s'il a changé de nom. */
    private fun remplacer(fichier: File, contenu: File, vers: File, champs: List<Champ> = emptyList(), restants: List<Changement>? = null): Retouche {
        val original = fichier.readBytes()
        val octets = contenu.readBytes()
        val r = Retouche(
            nouvelId(fichier), fichier, maintenant(),
            champs, empreinteSure(original), empreinteSure(octets), fichier.lastModified(), EtatRetouche.PREVUE, vers,
        )
        sauvegardes.mkdirs()
        Difference.ecrire(File(sauvegardes, r.id), original, octets)
        noter(r)
        bibliotheque.ranger(contenu, vers, modele = fichier)
        if (vers != fichier) {
            if (empreinteSure(vers.readBytes()) != r.apres) throw IOException("la copie de ${fichier.name} est abîmée, l'original est resté en place")
            // Un déplacement ne change pas la date du morceau.
            if (r.avant == r.apres) vers.setLastModified(r.modifieAvant)
            fichier.delete()
        }
        return r.copy(etat = EtatRetouche.FAITE).also { noter(it); suivre(fichier, vers, restants) }
    }

    /** Après une coupure, on ne sait plus ce que l'utilisateur a écarté : tout ce qui n'est pas écrit reste proposé. */
    private fun restants(fichier: File, champs: List<Champ>) = propositions[fichier]?.changements?.filter { it.champ !in champs }

    private fun suivre(ancien: File, nouveau: File, restants: List<Changement>? = null, cible: String? = null, revoir: Boolean = false) {
        propositions.suivre(ancien, nouveau, restants, cible, revoir)
        if (ancien == nouveau) return
        journal.deplacer(ancien.path, nouveau.path)
        val paroles = File(ancien.path.removeSuffix(ancien.extension) + "lrc")
        if (paroles.exists()) paroles.renameTo(File(nouveau.path.removeSuffix(nouveau.extension) + "lrc"))
        effacerDossiersVides(ancien)
    }

    /** Sans effet sur un dossier qui contient encore quelque chose. */
    private fun effacerDossiersVides(ancien: File) { generateSequence(ancien.parentFile) { it.parentFile }.takeWhile { it != bibliotheque.dossier && it.startsWith(bibliotheque.dossier) }.all { it.delete() } }

    /** Rend le fichier exactement comme avant la retouche. */
    @Synchronized fun annuler(r: Retouche) {
        if (r.suppression) return restaurer(r)
        val actuel = if (r.vers.exists()) r.vers.readBytes() else throw RetoucheRefusee("${r.vers.name} n'est plus là")
        if (r.vers != r.fichier && r.fichier.exists()) throw RetoucheRefusee("${r.fichier.name} existe de nouveau")
        if (empreinteSure(actuel) != r.apres) throw RetoucheRefusee("${r.vers.name} a changé depuis cette modification")
        val original = Difference.lire(File(sauvegardes, r.id), actuel)
        if (empreinteSure(original) != r.avant) throw RetoucheRefusee("La sauvegarde de ${r.fichier.name} est abîmée")
        attente.mkdirs()
        val temporaire = File(attente, "annulation")
        try {
            temporaire.writeBytes(original)
            bibliotheque.ranger(temporaire, r.fichier, modele = r.vers)
        } finally { temporaire.delete() }
        r.fichier.setLastModified(r.modifieAvant)
        if (r.vers != r.fichier) r.vers.delete()
        oublier(r)
        // Rendu à sa fausse extension, il reste à réparer. Ses métadonnées seront reproposées par un nouveau scan, pas dans la foulée.
        suivre(
            r.vers, r.fichier, if (r.champs.isEmpty()) null else emptyList(),
            cible = r.vers.extension.takeIf { r.vers != r.fichier && it != r.fichier.extension }, revoir = r.champs.isNotEmpty(),
        )
    }

    private fun restaurer(r: Retouche) {
        if (r.fichier.exists()) throw RetoucheRefusee("${r.fichier.name} existe de nouveau")
        val sauvegarde = File(sauvegardes, r.id)
        if (empreinteSure(sauvegarde.readBytes()) != r.avant) throw RetoucheRefusee("La sauvegarde de ${r.fichier.name} est abîmée")
        bibliotheque.ranger(sauvegarde, r.fichier)
        r.fichier.setLastModified(r.modifieAvant)
        oublier(r)
    }

    /** L'utilisateur a tranché : on ne lui repropose rien tant que le fichier ne change pas. */
    fun classer(fichier: File) = propositions.suivre(fichier, fichier, emptyList(), cible = propositions[fichier]?.cible)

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
            if (r.vers != r.fichier) put("vers", r.vers.path)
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
