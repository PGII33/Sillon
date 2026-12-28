package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** Adresses des services, remplaçables dans les tests. */
data class Adresses(
    val acoustId: String = ClesAcoustId.ADRESSE,
    val musicBrainz: String = "https://musicbrainz.org/ws/2",
    val deezer: String = "https://api.deezer.com",
    val pochettes: String = "https://coverartarchive.org",
    val paroles: String = "https://lrclib.net/api",
)

/**
 * AcoustID reconnaît le son et donne l'album (copie de la base MusicBrainz, bien plus rapide qu'elle).
 * Sinon MusicBrainz cherche par le nom. Deezer donne genre et pochette, ou remplace les deux. LRCLIB donne les paroles. Chaque service peut manquer sans bloquer les autres.
 */
class Metadonnees(
    private val cache: File,
    private val cles: ClesAcoustId?,
    private val adresses: Adresses = Adresses(),
    private val accelerer: Boolean = false,
) : ChercheurDeFiches, ChercheurDAlbums {
    /** Ce que l'utilisateur doit savoir après la récolte, chaque message une seule fois. */
    val avis: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val agent = mapOf("User-Agent" to "Sillon/${Version.ACTUELLE}")
    private fun service(nom: String, intervalle: Long, entetes: Map<String, String> = agent) =
        ServiceWeb(nom, if (accelerer) 0 else intervalle, cache, entetes, if (accelerer) 0 else 2_000)

    private val acoustId = service(
        "AcoustID", 350,
        agent + listOfNotNull(cles?.application?.let { "Acoustid-App-Key" to it }, cles?.utilisateur?.let { "Acoustid-User-Key" to it }),
    )
    private val musicBrainz = ServiceWeb("MusicBrainz", if (accelerer) 0 else 1_100, cache, agent, if (accelerer) 0 else 2_000, delaiMs = 20_000)
    private val deezer = service("Deezer", 120)
    private val pochettes = service("Cover Art Archive", 100)
    private val lrclib = service("LRCLIB", 100)

    override fun examiner(video: Video, ecoute: Ecoute): Trouvaille? {
        val correspondance = Correspondance(video)
        val pannes = AtomicBoolean()
        val reconnus = essayer(pannes) { reconnaitre(ecoute) }.orEmpty()
        val confirmes = reconnus.filter { correspondance.confirme(it.candidat) }
        // Le son dit autre chose que le titre : l'un des deux se trompe, à l'utilisateur de trancher.
        val sure = reconnus.isEmpty() || confirmes.isNotEmpty()

        val enregistrements = confirmes.ifEmpty { reconnus }.ifEmpty { essayer(pannes) { chercherMusicBrainz(video, correspondance) }.orEmpty() }
        val choix = enregistrements.flatMap { e -> e.sorties.map { e to it } }.minWithOrNull(compareBy(PREFERENCE) { it.second })
        val e = choix?.first ?: enregistrements.firstOrNull()
        val connue = choix?.second
        // Une compilation ne vaut que si Deezer ne connaît pas mieux.
        val faible = connue == null || connue.rang >= COMPILATION
        val surDeezer = essayer(pannes) { chercherDeezer(video, correspondance, e?.candidat, connue?.album.takeUnless { faible }, connue != null) }
        val sortie = connue.takeUnless { surDeezer?.fiche != null }

        val base = when {
            sortie != null -> Fiche(
                e!!.candidat.titre, e.artiste, sortie.artiste, sortie.album,
                enregistrements.flatMap { it.annees }.minOrNull(), sortie.piste,
            )
            surDeezer?.fiche != null -> surDeezer.fiche.copy(
                annee = (enregistrements.flatMap { it.annees } + listOfNotNull(surDeezer.fiche.annee)).minOrNull(),
            )
            // Titre et artiste sont sûrs, mais l'album reste inconnu.
            e != null -> Fiche(e.candidat.titre, e.artiste)
            else -> return Trouvaille(null, false, pannes.get())
        }
        val pochette = surDeezer?.pochette?.let { url -> essayer(pannes) { deezer.image(url) } }
            ?: sortie?.groupe?.let { essayer(pannes) { pochettes.image("${adresses.pochettes}/release-group/$it/front-500") } }
        val fiche = base.copy(
            genre = surDeezer?.genre, pochette = pochette, paroles = essayer(pannes) { paroles(base, video.duree) },
            provisoire = base.album == null && pannes.get(),
        )
        return Trouvaille(fiche, sure, pannes.get())
    }

    /** Un service absent ou une réponse inattendue ne doit jamais empêcher d'acquérir le morceau. */
    private fun <T> essayer(pannes: AtomicBoolean, action: () -> T?): T? = try {
        action()
    } catch (e: ServiceIndisponible) {
        pannes.set(true); avis += e.message!!; null
    } catch (e: InterruptedException) {
        throw e
    } catch (_: Exception) { null }

    /** Un album, EP ou single où figure l'enregistrement. */
    private class Sortie(val album: String, val artiste: String, val groupe: String, val rang: Int, val date: String, val piste: Int?)

    private class Enregistrement(val candidat: Candidat, val artiste: String, val sorties: List<Sortie>, premiere: String?) {
        val annees = (sorties.map { it.date } + premiere.orEmpty()).mapNotNull { it.take(4).toIntOrNull() }
    }

    private fun rang(type: String?, secondaires: Boolean, artiste: String, album: String) = when {
        artiste == "Various Artists" -> 5
        secondaires || RECUEIL.containsMatchIn(album) -> COMPILATION
        else -> when (type?.lowercase()) { "album" -> 0; "ep" -> 1; "single" -> 2; else -> 3 }
    }

    private fun nomComplet(credits: List<JsonObject>) = credits.joinToString("") { it.texte("name")!! + it.texte("joinphrase").orEmpty() }

    // ---- AcoustID

    private fun reconnaitre(ecoute: Ecoute): List<Enregistrement> {
        val empreinte = ecoute.empreinte
        val duree = ecoute.duree.toInt()
        if (cles?.application == null || empreinte == null) return emptyList()
        val reponse = acoustId.json(
            "${adresses.acoustId}/lookup",
            mapOf("duration" to "$duree", "fingerprint" to empreinte, "meta" to "recordings releasegroups releases tracks compress"),
            cle = "lookup sorties $duree $empreinte",
        ) ?: return emptyList()
        reponse.objet("error")?.let {
            avis += when (it.texte("code")) {
                "21", "6" -> "AcoustID demande ton accord pour reconnaître les morceaux au son (Réglages, ou commande « sillon acoustid »)"
                else -> "AcoustID a refusé la demande : ${it.texte("message")}"
            }
            return emptyList()
        }
        return reponse.liste("results").filter { (it.texte("score")?.toDouble() ?: 0.0) >= SCORE_SUR }
            .flatMap { it.liste("recordings") }.distinctBy { it.texte("id") }.mapNotNull { r ->
                val artistes = r.liste("artists")
                val candidat = Candidat(r.texte("title") ?: return@mapNotNull null, artistes.map { it.texte("name")!! }, r.texte("duration")?.toDouble())
                Enregistrement(candidat, nomComplet(artistes), r.liste("releasegroups").map { sortieAcoustId(it, nomComplet(artistes)) }, null)
            }
    }

    private fun sortieAcoustId(groupe: JsonObject, artisteMorceau: String): Sortie {
        // La réponse compressée omet l'artiste de l'album quand c'est celui du morceau.
        val artiste = nomComplet(groupe.liste("artists")).ifEmpty { artisteMorceau }
        val premiere = groupe.liste("releases").minByOrNull { date(it).ifEmpty { "9999" } }
        return Sortie(
            groupe.texte("title")!!, artiste, groupe.texte("id")!!,
            rang(groupe.texte("type"), groupe["secondarytypes"] != null, artiste, groupe.texte("title")!!), premiere?.let(::date).orEmpty(),
            premiere?.liste("mediums")?.firstOrNull()?.liste("tracks")?.firstOrNull()?.texte("position")?.toIntOrNull(),
        )
    }

    private fun date(sortie: JsonObject): String = sortie.objet("date")?.let { d ->
        listOf("year" to 4, "month" to 2, "day" to 2).map { (cle, taille) -> d.texte(cle)?.padStart(taille, '0') }.takeWhile { it != null }.joinToString("-")
    }.orEmpty()

    // ---- MusicBrainz

    private fun chercherMusicBrainz(video: Video, correspondance: Correspondance): List<Enregistrement> {
        val m = deduire(video.titre, video.chaine)
        val requete = "recording:${guillemets(m.titre)} AND artist:${guillemets(m.artiste)}"
        val reponse = musicBrainz.json("${adresses.musicBrainz}/recording?" + encoder(mapOf("query" to requete, "fmt" to "json", "limit" to "25")))
        return reponse?.liste("recordings").orEmpty().mapNotNull { r ->
            val credits = r.liste("artist-credit")
            val candidat = Candidat(
                r.texte("title")!!, credits.map { it.texte("name")!! }, r.texte("length")?.toDouble()?.div(1000), r.texte("disambiguation").orEmpty(),
            )
            if (!correspondance.concorde(candidat)) return@mapNotNull null
            val officielles = r.liste("releases").filter { it.texte("status").let { s -> s == null || s == "Official" } }
            Enregistrement(candidat, nomComplet(credits), officielles.map { s ->
                val groupe = s.objet("release-group")
                val artiste = nomComplet(s.liste("artist-credit")).ifEmpty { candidat.artistes.first() }
                Sortie(
                    s.texte("title")!!, artiste, groupe?.texte("id").orEmpty(),
                    rang(groupe?.texte("primary-type"), !(groupe?.get("secondary-types") as? JsonArray).isNullOrEmpty(), artiste, s.texte("title")!!), s.texte("date").orEmpty(),
                    s.liste("media").firstOrNull()?.liste("track")?.firstOrNull()?.texte("number")?.toIntOrNull(),
                )
            }, r.texte("first-release-date"))
        }
    }

    // ---- Deezer

    /** [fiche] nulle si l'album choisi ailleurs reste la référence ; [pochette] n'est donnée que pour le même album. */
    private class TrouveDeezer(val fiche: Fiche?, val genre: String?, val pochette: String?)

    private fun chercherDeezer(
        video: Video, correspondance: Correspondance, connu: Candidat?, album: String?, sansCompilation: Boolean,
    ): TrouveDeezer? {
        val m = connu?.let { TitreArtiste(it.titre, it.artistes.first()) } ?: deduire(video.titre, video.chaine)
        val trouves = deezer.json("${adresses.deezer}/search?" + encoder(mapOf("q" to "${m.artiste} ${m.titre}", "limit" to "25")))?.liste("data").orEmpty()
        val pistes = trouves.filter { t ->
            val c = Candidat(t.texte("title")!!, listOf(t.objet("artist")!!.texte("name")!!), t.texte("duration")?.toDouble())
            correspondance.concorde(c) || connu != null && correspondance.confirme(c)
        }.distinctBy { it.objet("album")!!.texte("id") }

        if (album != null) {
            val meme = pistes.firstOrNull { memeNom(it.objet("album")!!.texte("title")!!, album) }
            val details = (meme ?: pistes.firstOrNull())?.let(::albumDeezer) ?: return null
            return TrouveDeezer(null, genre(details), details.texte("cover_xl").takeIf { meme != null })
        }
        val (piste, details) = pistes.take(4).mapNotNull { p -> albumDeezer(p)?.let { p to it } }
            .minWithOrNull(compareBy({ rangDeezer(it.second) }, { it.second.texte("release_date") ?: "9999" })) ?: return null
        if (sansCompilation && rangDeezer(details) >= COMPILATION) return TrouveDeezer(null, genre(details), null)
        val artisteAlbum = details.objet("artist")?.texte("name") ?: m.artiste
        return TrouveDeezer(
            Fiche(
                piste.texte("title")!!, piste.objet("artist")!!.texte("name")!!, artisteAlbum, piste.objet("album")!!.texte("title"),
                // La date d'une compilation n'est pas celle du morceau.
                annee = details.texte("release_date")?.take(4)?.toIntOrNull().takeIf { rangDeezer(details) < COMPILATION },
                piste = deezer.json("${adresses.deezer}/track/${piste.texte("id")}")?.texte("track_position")?.toIntOrNull(),
            ),
            genre(details), details.texte("cover_xl"),
        )
    }

    private fun albumDeezer(piste: JsonObject) = deezer.json("${adresses.deezer}/album/${piste.objet("album")!!.texte("id")}")
    private fun genre(album: JsonObject) = album.objet("genres")?.liste("data")?.firstOrNull()?.texte("name")
    private fun rangDeezer(album: JsonObject) =
        rang(album.texte("record_type"), album.texte("record_type") == "compile", album.objet("artist")?.texte("name").orEmpty(), album.texte("title").orEmpty())

    // ---- Albums

    override fun album(artiste: String, titre: String): Pair<AlbumConnu, List<Conseil>>? {
        fun meme(a: String, b: String) = a == b || mots(a).isNotEmpty() && mots(a) == mots(b)
        val trouve = deezer.json("${adresses.deezer}/search/album?" + encoder(mapOf("q" to "$artiste $titre", "limit" to "25")))?.liste("data").orEmpty()
            .filter { a ->
                val nom = a.texte("title")!!
                meme(a.objet("artist")?.texte("name").orEmpty(), artiste) && a.texte("record_type") !in setOf("single", "compile") && !RECUEIL.containsMatchIn(nom) &&
                    (meme(nom, titre) || mots(titre).isNotEmpty() && memeNom(nom, titre))
            }.minByOrNull { if (meme(it.texte("title")!!, titre)) 0 else 1 } ?: return null
        return pistes(connu(trouve, trouve.objet("artist")!!.texte("name")!!))
    }

    private fun connu(a: JsonObject, artiste: String) = AlbumConnu(
        a.texte("id")!!, a.texte("title")!!, artiste, a.texte("release_date")?.take(4)?.toIntOrNull()?.takeIf { it > 0 }, vignette = a.texte("cover_medium"), pochette = a.texte("cover_xl"),
        type = when (a.texte("record_type")) { "single" -> TypeDeSortie.SINGLE; "ep" -> TypeDeSortie.EP; else -> TypeDeSortie.ALBUM },
    )

    override fun chercherAlbums(texte: String): List<AlbumConnu> =
        deezer.json("${adresses.deezer}/search/album?" + encoder(mapOf("q" to texte, "limit" to "12")), conservationMs = SEMAINE_MS)?.liste("data").orEmpty()
            .mapNotNull { a -> a.objet("artist")?.texte("name")?.let { connu(a, it) } }

    override fun pistes(album: AlbumConnu): Pair<AlbumConnu, List<Conseil>>? {
        val details = deezer.json("${adresses.deezer}/album/${album.id}")?.takeIf { "error" !in it } ?: return null
        val complet = album.copy(annee = details.texte("release_date")?.take(4)?.toIntOrNull()?.takeIf { it > 0 } ?: album.annee, genre = genre(details))
        return complet to deezer.json("${adresses.deezer}/album/${album.id}/tracks?limit=200")?.liste("data").orEmpty().map { p ->
            Conseil(p.texte("title")!!, p.objet("artist")!!.texte("name")!!, p.texte("duration")?.toIntOrNull() ?: 0, album = complet, piste = p.texte("track_position")?.toIntOrNull())
        }
    }

    override fun sorties(artiste: String): List<AlbumConnu>? {
        val voulu = artisteComparable(artiste)
        // Des homonymes existent : le plus suivi.
        val trouve = deezer.json("${adresses.deezer}/search/artist?" + encoder(mapOf("q" to artiste, "limit" to "25")))?.liste("data").orEmpty()
            .filter { artisteComparable(it.texte("name").orEmpty()) == voulu }.maxByOrNull { it.texte("nb_fan")?.toIntOrNull() ?: 0 } ?: return null
        val nom = trouve.texte("name")!!
        val toutes = buildList {
            do {
                val page = deezer.json("${adresses.deezer}/artist/${trouve.texte("id")}/albums?limit=$PAGE&index=$size", conservationMs = SEMAINE_MS)?.liste("data").orEmpty()
                addAll(page)
            } while (page.size == PAGE && size < 5 * PAGE)
        }
        return toutes.distinctBy { it.texte("id") }
            .filter { it.texte("record_type") != "compile" && !RECUEIL.containsMatchIn(it.texte("title").orEmpty()) }
            .sortedBy { it.texte("release_date") ?: "9999" }.map { connu(it, nom) }.sortedBy { it.type }
    }

    override fun chercher(texte: String): List<Conseil> =
        deezer.json("${adresses.deezer}/search?" + encoder(mapOf("q" to texte, "limit" to "15")))?.liste("data").orEmpty().mapNotNull { t ->
            val artiste = t.objet("artist")?.texte("name") ?: return@mapNotNull null
            val a = t.objet("album") ?: return@mapNotNull null
            Conseil(
                t.texte("title") ?: return@mapNotNull null, artiste, t.texte("duration")?.toIntOrNull() ?: 0,
                album = AlbumConnu(a.texte("id") ?: return@mapNotNull null, a.texte("title").orEmpty(), artiste, vignette = a.texte("cover_medium"), pochette = a.texte("cover_xl")),
            )
        }

    /** Une recherche ne dit ni l'année, ni le genre, ni le numéro de piste, ni l'artiste de l'album. */
    private fun completer(c: Conseil): Conseil {
        val album = c.album!!
        val details = deezer.json("${adresses.deezer}/album/${album.id}") ?: return c
        val piste = deezer.json("${adresses.deezer}/album/${album.id}/tracks?limit=200")?.liste("data").orEmpty().find { it.texte("title") == c.titre && it.texte("duration") == "${c.duree}" }
        return c.copy(
            piste = piste?.texte("track_position")?.toIntOrNull(),
            album = album.copy(artiste = details.objet("artist")?.texte("name") ?: album.artiste, annee = details.texte("release_date")?.take(4)?.toIntOrNull()?.takeIf { it > 0 }, genre = genre(details)),
        )
    }

    override fun fiche(piste: Conseil): Fiche {
        val sansPlus = AtomicBoolean()
        val complete = if (piste.piste != null) piste else essayer(sansPlus) { completer(piste) } ?: piste
        val album = complete.album!!
        val base = Fiche(piste.titre, piste.artiste, album.artiste, album.titre, album.annee, complete.piste, album.genre)
        return base.copy(pochette = album.pochette?.let { essayer(sansPlus) { deezer.image(it) } }, paroles = essayer(sansPlus) { paroles(base, piste.duree) })
    }

    // ---- LRCLIB

    /** Une vidéo n'a pas toujours la durée du morceau : à défaut du même enregistrement, le texte sans ses instants. */
    override fun paroles(c: Conseil): String? {
        val (titre, artiste) = titreAChercher(c.titre) to Fiche(c.titre, c.artiste).dossierArtiste
        paroles(Fiche(titre, artiste), c.duree)?.let { return it }
        val trouvees = lrclib.json("${adresses.paroles}/search?" + encoder(mapOf("artist_name" to artiste, "track_name" to titre)), conservationMs = SEMAINE_MS)?.liste("data").orEmpty()
            .filter { memeNom(it.texte("trackName").orEmpty(), titre) && artisteComparable(Fiche("", it.texte("artistName").orEmpty()).dossierArtiste) == artisteComparable(artiste) }
            .sortedBy { abs((it.texte("duration")?.toDoubleOrNull() ?: 0.0) - c.duree) }
        fun JsonObject.texteOuRien(cle: String) = texte(cle)?.ifBlank { null }
        return trouvees.filter { abs((it.texte("duration")?.toDoubleOrNull() ?: 0.0) - c.duree) <= 2.5 }.firstNotNullOfOrNull { it.texteOuRien("syncedLyrics") }
            ?: trouvees.firstNotNullOfOrNull { it.texteOuRien("plainLyrics") }
    }

    private fun paroles(f: Fiche, duree: Int): String? {
        val r = lrclib.json(
            "${adresses.paroles}/get?" + encoder(mapOf("artist_name" to f.dossierArtiste, "track_name" to f.titre, "duration" to duree.toString())),
        ) ?: return null
        return r.texte("syncedLyrics")?.ifBlank { null } ?: r.texte("plainLyrics")?.ifBlank { null }
    }

    private fun guillemets(texte: String) = "\"" + texte.replace(Regex("""["\\]"""), " ") + "\""

    private companion object {
        const val COMPILATION = 4
        const val PAGE = 100
        /** Pour ce qui change : un artiste sort de nouveaux titres. */
        const val SEMAINE_MS = 7L * 24 * 3600 * 1000
        const val SCORE_SUR = 0.85
        /** Recueils que MusicBrainz et Deezer rangent parfois parmi les albums. */
        val RECUEIL = Regex("""\b(setlist|playlist|best of|greatest hits)\b""", RegexOption.IGNORE_CASE)
        val PREFERENCE = compareBy<Sortie>({ it.rang }, { it.date.ifEmpty { "9999" } }, { it.piste == null })
    }
}

internal fun JsonObject.liste(cle: String): List<JsonObject> = (this[cle] as? JsonArray)?.map { it.jsonObject }.orEmpty()
