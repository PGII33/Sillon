package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * Ce que porte déjà un morceau. [tags] : noms de [Champ] seulement. [image] : vraie piste vidéo, pas une pochette.
 * [cible] : extension que ce son devrait avoir, nulle si Sillon ne sait pas l'étiqueter. [conforme] : il l'a déjà, dans le bon conteneur.
 * [duree] en secondes, d'après l'en-tête du fichier. [video] : celle dont Sillon l'a tiré.
 */
data class Lecture(
    val tags: Map<Champ, String>, val pochette: Boolean, val image: Boolean, val cible: String? = null, val conforme: Boolean = true,
    val duree: Double = 0.0, val video: String? = null,
)

/** Les métadonnées que Sillon sait proposer. [cle] : nom chez ffmpeg. */
enum class Champ(val cle: String, val nom: String) {
    TITRE("title", "Titre"), ARTISTE("artist", "Artiste"), ARTISTE_ALBUM("album_artist", "Artiste de l'album"), ALBUM("album", "Album"),
    ANNEE("date", "Année"), PISTE("track", "Piste"), GENRE("genre", "Genre"), PAROLES("lyrics", "Paroles"), POCHETTE("", "Pochette");

    internal companion object { /** Ceux qui décident de la place du fichier. */ val RANGEMENT = setOf(TITRE, ARTISTE, ARTISTE_ALBUM, ALBUM, PISTE) }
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
    /** Pour repérer les doublons : titre et artiste comparables, durée en secondes. */
    val identite: String? = null, val duree: Int = 0,
    /** Extension que le fichier devrait avoir, si la sienne est fausse. */
    val cible: String? = null,
) {
    /** Le fichier n'a pas changé depuis le scan. */
    val aJour: Boolean get() = fichier.length() == taille && fichier.lastModified() == modifie
    /** Coché d'avance : seulement ce qui remplit un vide, et de façon sûre. La piste d'un autre album que celui déjà noté serait fausse. */
    fun coche(c: Changement) = sure && !c.correction &&
        (c.champ !in LIES_A_L_ALBUM || changements.none { it.champ == Champ.ALBUM && it.correction })

    private companion object { val LIES_A_L_ALBUM = setOf(Champ.PISTE, Champ.ARTISTE_ALBUM, Champ.POCHETTE) }
}

internal fun dossierPochettes(donnees: File) = File(donnees, "pochettes")

/** Résultats des scans, gardés sur disque hors de la bibliothèque. [concerne] : écarte les fichiers qui n'en font plus partie. */
class Propositions(donnees: File, private val concerne: (File) -> Boolean = { true }) {
    private val lignes = LignesSures(File(donnees, "propositions.jsonl"))
    private val dossierPochettes = dossierPochettes(donnees)
    private val toutes = lignes.lire(::lire).associateByTo(LinkedHashMap()) { it.fichier }

    @Synchronized operator fun get(fichier: File): Proposition? = toutes[fichier]

    /** Celles qui ont quelque chose à proposer et valent encore. */
    @Synchronized fun enAttente(): List<Proposition> = connus().filter { it.changements.isNotEmpty() }

    /** Morceaux qui valent encore, tous résultats confondus. */
    @Synchronized fun connus(): List<Proposition> = toutes.values.filter { concerne(it.fichier) && it.aJour }

    /** Groupes de morceaux qui semblent être le même : même titre, même artiste, même version, durée proche. */
    fun doublons(): List<List<Proposition>> = connus().filter { !it.identite.isNullOrEmpty() }.groupBy { it.identite }.values.flatMap { memes ->
        val groupes = ArrayList<MutableList<Proposition>>()
        memes.sortedBy { it.duree }.forEach { p -> groupes.lastOrNull()?.takeIf { p.duree - it.last().duree <= 3 }?.add(p) ?: groupes.add(mutableListOf(p)) }
        groupes.filter { it.size > 1 }
    }

    /** Le fichier a changé de place ou de contenu, de notre fait : ce qu'on savait de lui le suit. [restants] : ce qui reste à proposer, inchangé si nul. [revoir] : le prochain scan l'examinera de nouveau. */
    @Synchronized internal fun suivre(ancien: File, nouveau: File, restants: List<Changement>? = null, cible: String? = null, revoir: Boolean = false) {
        val connu = toutes[ancien] ?: Proposition(ancien, 0, 0)
        noter(connu.copy(
            fichier = nouveau, taille = nouveau.length(), modifie = nouveau.lastModified(),
            changements = restants ?: connu.changements, cible = cible, retenter = revoir || connu.retenter,
        ))
    }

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
        p.identite?.let { put("identite", it); put("duree", p.duree) }
        p.cible?.let { put("cible", it) }
        putJsonArray("changements") {
            p.changements.forEach { c -> addJsonObject { put("champ", c.champ.name); c.avant?.let { put("avant", it) }; put("apres", c.apres) } }
        }
    }

    private fun lire(o: JsonObject) = Proposition(
        File(o.texte("fichier")!!), o.texte("taille")!!.toLong(), o.texte("modifie")!!.toLong(), o.texte("sure") == "true",
        o.liste("changements").map { Changement(Champ.valueOf(it.texte("champ")!!), it.texte("avant"), it.texte("apres")!!) },
        o.texte("note"), o.texte("retenter") == "true", o.texte("identite"), o.texte("duree")?.toInt() ?: 0, o.texte("cible"),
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
    fun lancer(annoncer: (total: Int) -> Unit = {}, suivi: (fait: Int, total: Int, Proposition) -> Unit): BilanScan {
        val tous = bibliotheque.morceaux(exclusions)
        val aLire = tous.filter { f -> propositions[f].let { it == null || !it.aJour || it.retenter } }
        annoncer(aLire.size)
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
        val video = identite(f, lecture, ecoute)
        val trouvee = chercheur.examiner(video, ecoute)
        val base = vierge.copy(
            identite = pourDoublons(deduire(video.titre, "").let { if (lecture.tags[Champ.ARTISTE] == null && artisteDuNom(f) == null) it.copy(artiste = ARTISTE_INCONNU) else it }, trouvee),
            duree = video.duree, cible = lecture.cible.takeUnless { lecture.conforme },
        )
        val fiche = trouvee?.fiche ?: return base.copy(note = "Morceau non reconnu", retenter = trouvee?.panne == true)
        val nouveaux = buildMap {
            fiche.tags().forEach { (cle, valeur) -> Champ.entries.find { it.cle == cle }?.let { put(it, valeur) } }
            if (!lecture.pochette) fiche.pochette?.let { put(Champ.POCHETTE, propositions.garderPochette(it)) }
        }
        val changements = nouveaux.mapNotNull { (champ, apres) ->
            val avant = lecture.tags[champ]
            Changement(champ, avant, apres).takeUnless { avant != null && equivalents(champ, avant, apres) }
        }
        return base.copy(sure = trouvee.sure, changements = changements, retenter = trouvee.panne)
    }

    /** Une correspondance douteuse ne sert que si l'artiste manque et que le titre est le même : le nom d'un dossier n'est pas une preuve. */
    private fun pourDoublons(deduit: TitreArtiste, trouvee: Trouvaille?): String {
        val trouve = trouvee?.fiche?.takeIf { trouvee.sure || deduit.artiste == ARTISTE_INCONNU && memeNom(it.titre, deduit.titre) }
        return identiteComparable(trouve?.let { TitreArtiste(it.titre, it.artiste) } ?: deduit)
    }

    /** Le morceau présenté comme une vidéo, pour chercher avec les mêmes règles que la récolte. */
    private fun identite(f: File, l: Lecture, e: Ecoute): Video {
        val relatif = chemin(f)
        val deduit = nomDeduit(f)
        val artiste = l.tags[Champ.ARTISTE] ?: artisteDuNom(f) ?: relatif.first().takeIf { relatif.size > 1 }.orEmpty()
        return Video("", listOf(artiste, l.tags[Champ.TITRE] ?: deduit.titre).filter { it.isNotEmpty() }.joinToString(" - "), "", Math.round(e.duree).toInt())
    }

    private fun chemin(f: File) = f.relativeTo(bibliotheque.dossier).invariantSeparatorsPath.split('/')

    private fun artisteDuNom(f: File) = nomDeduit(f).artiste.takeIf { it != ARTISTE_INCONNU }

    private fun nomDeduit(f: File): TitreArtiste {
        // Numéro de piste : « 03 », « 3. », ou tout nombre dans un dossier d'album. « 99 Luftballons » garde le sien.
        val numero = if (chemin(f).size > 2) """^\d{1,3}[ ._-]+(?=\D)""" else """^(0\d[ ._-]+|\d{1,3}\s?[._-]\s*)(?=\D)"""
        return deduire(f.nameWithoutExtension.replace(Regex(numero), "").replace('_', ' '), "")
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
