package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

/** Ce que porte déjà un morceau. [tags] : noms de [Champ] seulement. [image] : vraie piste vidéo, pas une pochette.
 * [extension] : celle qui correspond au contenu, quoi que dise le nom du fichier. */
data class Lecture(val tags: Map<Champ, String>, val pochette: Boolean, val image: Boolean, val extension: String? = null)

/** Les métadonnées que Sillon sait proposer. [cle] : nom chez ffmpeg. */
enum class Champ(val cle: String, val nom: String) {
    TITRE("title", "Titre"), ARTISTE("artist", "Artiste"), ARTISTE_ALBUM("album_artist", "Artiste de l'album"), ALBUM("album", "Album"),
    ANNEE("date", "Année"), PISTE("track", "Piste"), GENRE("genre", "Genre"), PAROLES("lyrics", "Paroles"), POCHETTE("", "Pochette"),
}

/** [avant] nul : le champ est vide. Pour la pochette, [apres] est le nom d'un fichier gardé par [Propositions]. */
data class Changement(val champ: Champ, val avant: String?, val apres: String) {
    val correction: Boolean get() = avant != null
}

/**
 * Métadonnées suggérées pour [fichier], tel qu'il était au moment du scan ([taille], [modifie]).
 * [changements] vide : rien à proposer. [retenter] : un service était en panne.
 */
data class Proposition(
    val fichier: File, val taille: Long, val modifie: Long, val sure: Boolean = false,
    val changements: List<Changement> = emptyList(), val note: String? = null, val retenter: Boolean = false,
) {
    /** Le fichier n'a pas changé depuis le scan. */
    val aJour: Boolean get() = fichier.length() == taille && fichier.lastModified() == modifie
    /** Coché d'avance : seulement ce qui remplit un vide, et de façon sûre. La piste d'un autre album que celui déjà noté serait fausse. */
    fun coche(c: Changement) = sure && !c.correction &&
        (c.champ !in LIES_A_L_ALBUM || changements.none { it.champ == Champ.ALBUM && it.correction })

    private companion object { val LIES_A_L_ALBUM = setOf(Champ.PISTE, Champ.ARTISTE_ALBUM, Champ.POCHETTE) }
}

/** Résultats des scans, gardés sur disque hors de la bibliothèque. */
class Propositions(donnees: File) {
    private val lignes = LignesSures(File(donnees, "propositions.jsonl"))
    private val dossierPochettes = File(donnees, "pochettes")
    private val toutes = lignes.lire(::lire).associateByTo(LinkedHashMap()) { it.fichier }

    @Synchronized operator fun get(fichier: File): Proposition? = toutes[fichier]

    /** Celles qui ont quelque chose à proposer et valent encore. */
    @Synchronized fun enAttente(): List<Proposition> = toutes.values.filter { it.changements.isNotEmpty() && it.aJour }

    @Synchronized fun noter(p: Proposition) { lignes.ajouter(listOf(ecrire(p))); toutes[p.fichier] = p }

    fun pochette(c: Changement) = File(dossierPochettes, c.apres)

    internal fun garderPochette(image: ByteArray): String {
        val nom = empreinteTexte(image)
        val fichier = File(dossierPochettes.apply { mkdirs() }, nom)
        if (!fichier.exists()) {
            val temporaire = File.createTempFile("pochette", null, dossierPochettes)
            temporaire.writeBytes(image)
            if (!temporaire.renameTo(fichier)) throw IOException("impossible d'écrire $fichier")
        }
        return nom
    }

    private fun ecrire(p: Proposition) = buildJsonObject {
        put("fichier", p.fichier.path); put("taille", p.taille); put("modifie", p.modifie)
        if (p.sure) put("sure", true)
        if (p.retenter) put("retenter", true)
        p.note?.let { put("note", it) }
        putJsonArray("changements") {
            p.changements.forEach { c -> addJsonObject { put("champ", c.champ.name); c.avant?.let { put("avant", it) }; put("apres", c.apres) } }
        }
    }

    private fun lire(o: JsonObject) = Proposition(
        File(o.texte("fichier")!!), o.texte("taille")!!.toLong(), o.texte("modifie")!!.toLong(), o.texte("sure") == "true",
        o.liste("changements").map { Changement(Champ.valueOf(it.texte("champ")!!), it.texte("avant"), it.texte("apres")!!) },
        o.texte("note"), o.texte("retenter") == "true",
    )
}

data class BilanScan(val lus: Int, val inchanges: Int)

/** Lit la bibliothèque et produit des propositions. N'écrit jamais dans la bibliothèque. */
class Scan(
    private val bibliotheque: Bibliotheque,
    private val exclusions: List<String>,
    private val audio: OutilsAudio,
    private val chercheur: ChercheurDeFiches,
    private val propositions: Propositions,
    private val paralleles: Int = 3,
) {
    /** Interrompre le fil appelant arrête le scan ; le suivant reprendra la suite. [suivi] peut venir de plusieurs fils. */
    fun lancer(suivi: (fait: Int, total: Int, Proposition) -> Unit): BilanScan {
        val tous = bibliotheque.morceaux(exclusions)
        val aLire = tous.filter { f -> propositions[f].let { it == null || !it.aJour || it.retenter } }
        val faits = AtomicInteger()
        val fils = Executors.newFixedThreadPool(paralleles, ::FilArretable)
        try {
            aLire.map { f ->
                fils.submit {
                    val p = examiner(f)
                    propositions.noter(p)
                    suivi(faits.incrementAndGet(), aLire.size, p)
                }
            }.forEach { try { it.get() } catch (e: ExecutionException) { throw e.cause ?: e } }
        } finally {
            fils.shutdownNow()
            fils.awaitTermination(10, TimeUnit.SECONDS)
        }
        return BilanScan(aLire.size, tous.size - aLire.size)
    }

    private fun examiner(f: File): Proposition {
        val vierge = Proposition(f, f.length(), f.lastModified())
        val lecture = audio.lire(f)
        val ecoute = audio.ecouter(f)
        if (lecture == null || ecoute == null) return vierge.copy(note = "Fichier illisible ou abîmé")
        val trouvee = chercheur.examiner(identite(f, lecture, ecoute), ecoute)
        val fiche = trouvee?.fiche ?: return vierge.copy(note = "Morceau non reconnu", retenter = trouvee?.panne == true)
        val nouveaux = buildMap {
            fiche.tags().forEach { (cle, valeur) -> Champ.entries.find { it.cle == cle }?.let { put(it, valeur) } }
            if (!lecture.pochette) fiche.pochette?.let { put(Champ.POCHETTE, propositions.garderPochette(it)) }
        }
        val changements = nouveaux.mapNotNull { (champ, apres) ->
            val avant = lecture.tags[champ]
            Changement(champ, avant, apres).takeUnless { avant != null && equivalents(champ, avant, apres) }
        }
        return vierge.copy(sure = trouvee.sure, changements = changements, retenter = trouvee.panne)
    }

    /** Le morceau présenté comme une vidéo, pour chercher avec les mêmes règles que la récolte. */
    private fun identite(f: File, l: Lecture, e: Ecoute): Video {
        val relatif = f.relativeTo(bibliotheque.dossier).invariantSeparatorsPath.split('/')
        // Numéro de piste : « 03 », « 3. », ou tout nombre dans un dossier d'album. « 99 Luftballons » garde le sien.
        val numero = if (relatif.size > 2) """^\d{1,3}[ ._-]+(?=\D)""" else """^(0\d[ ._-]+|\d{1,3}\s?[._-]\s*)(?=\D)"""
        val nom = f.nameWithoutExtension.replace(Regex(numero), "").replace('_', ' ')
        val deduit = deduire(nom, "")
        val artiste = l.tags[Champ.ARTISTE] ?: deduit.artiste.takeIf { it != ARTISTE_INCONNU } ?: relatif.first().takeIf { relatif.size > 1 }.orEmpty()
        return Video("", listOf(artiste, l.tags[Champ.TITRE] ?: deduit.titre).filter { it.isNotEmpty() }.joinToString(" - "), "", Math.round(e.duree).toInt())
    }

    /** Différences sans intérêt : casse, accents, date complète ou « 4/12 ». */
    private fun equivalents(champ: Champ, avant: String, apres: String) = when (champ) {
        Champ.ANNEE -> avant.take(4) == apres.take(4)
        Champ.PISTE -> avant.substringBefore('/').trim().toIntOrNull() == apres.toIntOrNull()
        // Des paroles présentes ou un genre choisi ne sont jamais remis en cause.
        Champ.PAROLES, Champ.GENRE, Champ.POCHETTE -> true
        else -> mots(avant).ifEmpty { avant } == mots(apres).ifEmpty { apres }
    }
}
