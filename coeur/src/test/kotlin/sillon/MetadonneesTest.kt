package sillon

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.createTempDirectory
import kotlin.system.measureTimeMillis
import kotlin.test.*

class MetadonneesTest {
    private val racine = createTempDirectory().toFile()
    private val cles = ClesAcoustId(File(racine, "app").apply { writeText("APP") }, File(racine, "moi"))
    private val video = Video("v", "Spider ZED - Content (Clip officiel)", "Spider ZED", 178)
    private val demandes = CopyOnWriteArrayList<String>()

    private var son = """{"status":"ok","results":[]}"""
    private var enregistrements = "[]"
    private var pistes = "[]"
    private var enPanne = emptySet<String>()
    private val serveur = FauxServeur { chemin, _, _ ->
        demandes += chemin
        val service = chemin.split('/')[1]
        when {
            service in enPanne -> 500 to "panne"
            service == "son" -> 200 to son
            service == "mb" -> 200 to """{"recordings":$enregistrements}"""
            chemin == "/deezer/search" -> 200 to """{"data":$pistes}"""
            chemin.startsWith("/deezer/album/") -> 200 to
                """{"release_date":"2020-11-06","record_type":"album","artist":{"name":"Spider Zed"},"genres":{"data":[{"name":"Rap"}]},"cover_xl":"$adresse/image/deezer"}"""
            chemin.startsWith("/deezer/track/") -> 200 to """{"track_position":4}"""
            chemin == "/image/deezer" -> 200 to "IMAGE DEEZER"
            chemin.startsWith("/caa/release-group/") -> 200 to "IMAGE CAA"
            chemin == "/paroles/get" -> 200 to """{"plainLyrics":"la la","syncedLyrics":"[00:01.00] la la"}"""
            else -> 404 to "{}"
        }
    }
    private val adresse: String get() = serveur.url
    @AfterTest fun nettoyer() { serveur.close(); racine.deleteRecursively() }

    private val ecoute = Ecoute(178.4, "AQ")
    private fun chercheur() = Metadonnees(
        File(racine, "cache"), cles,
        Adresses("$adresse/son", "$adresse/mb", "$adresse/deezer", "$adresse/caa", "$adresse/paroles"), accelerer = true,
    )
    private fun chercher(v: Video = video) = chercheur().chercher(v, ecoute)

    private fun reconnu(titre: String, artiste: String, vararg groupes: String, score: Double = 0.99) {
        son = """{"status":"ok","results":[{"score":$score,"recordings":[{"id":"R1","title":"$titre","duration":178,
            "artists":[{"name":"$artiste","joinphrase":" ft. "},{"name":"Invité"}],"releasegroups":[${groupes.joinToString()}]}]}]}"""
    }
    private fun groupe(album: String, type: String, annee: Int, secondaire: Boolean = false, artiste: String = "Spider ZED") =
        """{"id":"G${album.length}","title":"$album","type":"$type",${if (secondaire) "\"secondarytypes\":[\"Compilation\"]," else ""}"artists":[{"name":"$artiste"}],
            "releases":[{"date":{"year":${annee + 3}},"mediums":[{"tracks":[{"position":9}]}]},{"date":{"year":$annee,"month":2},"mediums":[{"tracks":[{"position":4}]}]}]}"""
    private fun sortie(album: String, type: String, date: String, secondaire: String = "", artiste: String = "Spider ZED", piste: Int = 4) =
        """{"title":"$album","status":"Official","date":"$date","artist-credit":[{"name":"$artiste"}],
           "release-group":{"id":"G${album.length}","primary-type":"$type","secondary-types":[$secondaire]},"media":[{"track":[{"number":"$piste"}]}]}"""
    private fun enregistrement(vararg sorties: String, titre: String = "Content", duree: Int = 178, annee: Int = 2020) =
        """[{"id":"R1","title":"$titre","length":${duree}000,"first-release-date":"$annee-11-06",
            "artist-credit":[{"name":"Spider ZED","joinphrase":" ft. "},{"name":"Invité"}],"releases":[${sorties.joinToString()}]}]"""
    private fun deezer(titre: String = "Content", album: String = "Jeune intermittent", duree: Int = 177) =
        """[{"id":1,"title":"$titre","duration":$duree,"artist":{"name":"Spider Zed"},"album":{"id":2,"title":"$album"}}]"""

    @Test fun `un morceau reconnu au son reçoit une fiche complète`() {
        reconnu("Content", "Spider ZED", groupe("Jeune Intermittent", "Album", 2020))
        pistes = deezer()
        val f = chercher()!!
        assertEquals(
            Fiche("Content", "Spider ZED ft. Invité", "Spider ZED", "Jeune Intermittent", 2020, 4, "Rap", "[00:01.00] la la"),
            f.copy(pochette = null),
        )
        assertEquals("IMAGE DEEZER", f.pochette!!.decodeToString())
        assertFalse(demandes.any { it.startsWith("/mb") }, "MusicBrainz est inutile quand le son est reconnu")
    }

    @Test fun `l'album studio d'origine passe avant le reste`() {
        reconnu(
            "Content", "Spider ZED", groupe("Best of", "Album", 2015, secondaire = true), groupe("Tubes", "Album", 2014, artiste = "Various Artists"),
            groupe("Nouvel an Setlist", "Album", 2012),
            groupe("Le single", "Single", 2016), groupe("Réédition", "Album", 2022), groupe("Original", "Album", 2017), groupe("Un EP", "EP", 2013),
        )
        val f = chercher()!!
        assertEquals("Original", f.album)
        assertEquals(2012, f.annee, "année de la première sortie du morceau")
        assertEquals("IMAGE CAA", f.pochette!!.decodeToString())
    }

    @Test fun `une compilation cède la place à l'album trouvé sur Deezer`() {
        reconnu("Content", "Spider ZED", groupe("Tubes", "Album", 2019, artiste = "Various Artists"))
        assertEquals("Tubes", chercher()!!.album)
        File(racine, "cache").deleteRecursively(); pistes = deezer(duree = 160)
        val f = chercher()!!
        assertEquals(listOf("Jeune intermittent", 2019), listOf(f.album, f.annee))
    }

    @Test fun `le son et le titre se contredisent, rien n'est appliqué`() {
        reconnu("Autre chose", "Quelqu'un")
        enregistrements = enregistrement(sortie("X", "Album", "2020")); pistes = deezer()
        assertNull(chercher())
    }

    @Test fun `une autre version n'est pas le même morceau`() {
        enregistrements = enregistrement(sortie("X", "Album", "2020")); pistes = deezer()
        reconnu("Content", "Spider ZED", groupe("X", "Album", 2020))
        for (titre in listOf("Content (Sped Up)", "Content (Live)", "Content (Bob Remix)", "Content - Cover"))
            assertNull(chercher(video.copy(titre = "Spider ZED - $titre")), titre)
        File(racine, "cache").deleteRecursively()
        reconnu("Content (live)", "Spider ZED")
        assertNull(chercher())
        assertFalse(Correspondance(video.copy(titre = "Spider ZED - Content (Bob Remix)")).concorde(Candidat("Content (Eve Remix)", listOf("Spider ZED"), 178.0)))
        assertTrue(Correspondance(video.copy(titre = "Spider ZED - Content (Bob Remix)")).concorde(Candidat("Content (Bob remix)", listOf("Spider ZED"), 178.0)))
    }

    @Test fun `sans le son, titre, artiste et durée doivent concorder`() {
        enregistrements = enregistrement(sortie("Jeune Intermittent", "Album", "2020"))
        assertEquals("Jeune Intermittent", chercher()!!.album)
        assertNull(chercher(video.copy(duree = 300)))
        enregistrements = enregistrement(sortie("X", "Album", "2020"), titre = "Contentement")
        assertNull(Metadonnees(File(racine, "cache2"), cles, Adresses("$adresse/son", "$adresse/mb", "$adresse/deezer", "$adresse/caa", "$adresse/paroles"), true).chercher(video, Ecoute(178.0, null)))
    }

    @Test fun `un score faible ne reconnaît rien`() {
        reconnu("Autre chose", "Quelqu'un", score = 0.4)
        pistes = deezer()
        assertEquals("Jeune intermittent", chercher()!!.album, "Deezer prend le relais")
    }

    @Test fun `chaque service peut tomber en panne`() {
        reconnu("Content", "Spider ZED", groupe("Jeune Intermittent", "Album", 2020))
        enregistrements = enregistrement(sortie("Jeune Intermittent", "Album", "2020")); pistes = deezer()
        for (service in listOf("son", "mb", "deezer", "paroles", "caa", "image")) {
            File(racine, "cache").deleteRecursively(); enPanne = setOf(service)
            assertEquals("Content", chercher()?.titre, service)
        }
        File(racine, "cache").deleteRecursively(); enPanne = setOf("deezer")
        reconnu("Content", "Spider ZED")
        assertTrue(chercher()!!.provisoire, "sans album à cause d'une panne")
        enPanne = emptySet(); pistes = "[]"
        assertFalse(chercher()!!.provisoire, "sans album, mais tous les services ont répondu")
        File(racine, "cache").deleteRecursively(); enPanne = setOf("son", "mb", "deezer", "paroles", "caa")
        val m = chercheur()
        repeat(4) { assertNull(m.chercher(video, ecoute)) }
        assertContains(m.avis.toString(), "MusicBrainz")
        assertTrue(demandes.count { it.startsWith("/mb") } <= 12, "un service en panne n'est plus sollicité")
    }

    @Test fun `les réponses sont gardées, pas les pannes`() {
        enregistrements = enregistrement(sortie("A", "Album", "2020")); pistes = "[]"
        enPanne = setOf("mb"); assertNull(chercher()); enPanne = emptySet(); pistes = deezer(album = "A")
        File(racine, "cache").listFiles()!!.filter { "data" in it.readText() }.forEach { it.delete() }
        assertEquals("A", chercher()!!.album)
        demandes.clear()
        assertEquals("A", chercher()!!.album)
        assertEquals(listOf("/image/deezer"), demandes.toList())
    }

    @Test fun `AcoustID qui exige une clé personnelle donne un avis et laisse la place aux autres`() {
        son = """{"status":"error","error":{"code":21,"message":"user key required"}}"""
        enregistrements = enregistrement(sortie("A", "Album", "2020"))
        val m = chercheur()
        assertEquals("A", m.chercher(video, ecoute)!!.album)
        assertContains(m.avis.single(), "sillon acoustid")
    }

    @Test fun `relier AcoustID garde la clé une fois approuvée`() {
        var essais = 0
        FauxServeur { chemin, _, _ ->
            if (chemin == "/user/request_link") 200 to """{"user":{"apikey":"MOI","link":{"code":"AB","url":"https://x"}}}"""
            else 200 to """{"key":{"state":"${if (essais++ < 2) "pending" else "approved"}"}}"""
        }.use {
            val c = ClesAcoustId(File(racine, "app"), File(racine, "moi"), it.url)
            assertTrue(c.relier("PC", pauseMs = 1) { url, code -> assertEquals("https://x AB", "$url $code") })
            assertEquals("MOI", c.utilisateur)
        }
    }

    @Test fun `le débit est limité même avec plusieurs fils`() {
        val service = ServiceWeb("Test", 60, File(racine, "c"))
        val duree = measureTimeMillis {
            (1..5).map { i -> kotlin.concurrent.thread { service.json("$adresse/mb/$i") } }.forEach { it.join() }
        }
        assertTrue(duree >= 240, "$duree ms pour 5 requêtes")
    }

    @Test fun `les morceaux sont rangés par artiste de l'album puis album`() {
        val b = Bibliotheque(racine)
        fun place(f: Fiche) = b.place(f, "opus", emptySet()).relativeTo(racine).path
        assertEquals("A/B_C/07 T.opus", place(Fiche("T", "A ft. Z", "A", "B:C", piste = 7)))
        assertEquals("A/B/T.opus", place(Fiche("T", "A ft. Z", "A feat. Z", "B")))
        assertEquals("A/T.opus", place(Fiche("T", "A feat. Z", piste = 7)))
        File(racine, "Orelsan/Civilisation/03 La Quête.opus").apply { parentFile.mkdirs(); writeText("") }
        assertEquals("Orelsan/Civilisation/01 X.opus", Bibliotheque(racine).place(Fiche("X", "ORELSAN", "ORELSAN", "civilisation", piste = 1), "opus", emptySet()).relativeTo(racine).path)
        assertNotNull(Bibliotheque(racine).ressemblance(TitreArtiste("La quete", "Orelsan")))
    }

    @Test fun `une recherche par nom donne des morceaux, complétés au moment de les ranger`() {
        FauxServeur { chemin, _, _ ->
            when (chemin) {
                "/search" -> 200 to """{"data":[{"title":"Shonen","duration":154,"artist":{"name":"Invité"},"album":{"id":4,"title":"Civilisation","cover_medium":"m","cover_xl":"xl"}},{"title":"Sans album"}]}"""
                "/album/4" -> 200 to """{"release_date":"2021-11-19","artist":{"name":"Orelsan"},"genres":{"data":[{"name":"Rap"}]}}"""
                "/album/4/tracks" -> 200 to """{"data":[{"title":"Autre","duration":154,"track_position":1},{"title":"Shonen","duration":154,"track_position":2}]}"""
                else -> 404 to "{}"
            }
        }.use {
            val m = Metadonnees(File(racine, "cache"), null, Adresses(deezer = it.url, paroles = it.url), accelerer = true)
            val trouve = m.chercher("shonen").single()
            assertEquals(Conseil("Shonen", "Invité", 154, album = AlbumConnu("4", "Civilisation", "Invité", vignette = "m", pochette = "xl")), trouve)
            assertEquals(Fiche("Shonen", "Invité", "Orelsan", "Civilisation", 2021, 2, "Rap"), m.fiche(trouve))
        }
    }

    @Test fun `un album donne ses pistes, sans single ni compilation`() {
        FauxServeur { chemin, _, _ ->
            fun a(id: Int, titre: String, type: String, artiste: String = "Orelsan") = """{"id":$id,"title":"$titre","record_type":"$type","artist":{"name":"$artiste"},"cover_medium":"m","cover_xl":"xl"}"""
            when (chemin) {
                "/search/album" -> 200 to """{"data":[${a(1, "Civilisation", "single")},${a(2, "Civilisation (Édition Ultime)", "album")},${a(3, "Civilisation", "album", "Autre")},${a(4, "Civilisation", "album")}]}"""
                "/album/4" -> 200 to """{"release_date":"2021-11-19","genres":{"data":[{"name":"Rap"}]}}"""
                "/album/4/tracks" -> 200 to """{"data":[{"title":"Shonen","duration":154,"track_position":1,"artist":{"name":"Orelsan"}}]}"""
                else -> 404 to "{}"
            }
        }.use {
            val m = Metadonnees(File(racine, "cache"), null, Adresses(deezer = it.url, paroles = it.url), accelerer = true)
            val album = AlbumConnu("4", "Civilisation", "Orelsan", 2021, "Rap", "m", "xl")
            assertEquals(album to listOf(Conseil("Shonen", "Orelsan", 154, album = album, piste = 1)), m.album("OrelSan", "civilisation"))
            assertNull(m.album("Orelsan", "Inconnu"))
            assertEquals(Fiche("Shonen", "Orelsan", "Orelsan", "Civilisation", 2021, 1, "Rap"), m.fiche(m.album("Orelsan", "Civilisation")!!.second.single()))
        }
    }

    @Test fun `un artiste donne ses sorties, albums puis EP puis singles`() {
        FauxServeur { chemin, _, _ ->
            fun a(id: Int, titre: String, type: String, date: String) = """{"id":$id,"title":"$titre","record_type":"$type","release_date":"$date","cover_medium":"m"}"""
            when (chemin) {
                "/search/artist" -> 200 to """{"data":[{"id":1,"name":"Orelsan Tribute","nb_fan":9999},{"id":2,"name":"OrelSan","nb_fan":3},{"id":3,"name":"Orelsan","nb_fan":900}]}"""
                "/artist/3/albums" -> 200 to """{"data":[${a(5, "Zone", "single", "2010-01-01")},${a(6, "Best", "compile", "2015-01-01")},${a(7, "Civilisation", "album", "2021-11-19")},${a(8, "Perdu", "album", "2009-02-16")},${a(9, "Petit", "ep", "2022-01-01")}]}"""
                "/search/album" -> 200 to """{"data":[{"id":7,"title":"Civilisation","record_type":"album","artist":{"name":"Orelsan"}}]}"""
                else -> 404 to "{}"
            }
        }.use {
            val m = Metadonnees(File(racine, "cache"), null, Adresses(deezer = it.url, paroles = it.url), accelerer = true)
            assertEquals(listOf("Perdu", "Civilisation", "Petit", "Zone"), m.sorties("orelsan")!!.map { a -> a.titre })
            assertEquals(TypeDeSortie.EP, m.sorties("orelsan")!![2].type); assertNull(m.sorties("Inconnu"))
            assertEquals(listOf(AlbumConnu("7", "Civilisation", "Orelsan")), m.chercherAlbums("civi"))
        }
    }

    @Test fun `les paroles d'un essai ne sont calées que si la durée est la bonne`() {
        FauxServeur { chemin, p, _ ->
            when {
                chemin == "/get" && p["duration"] == "100" -> 200 to """{"syncedLyrics":"[00:01.00] exact"}"""
                chemin == "/search" -> 200 to """[{"trackName":"Autre","artistName":"A","duration":200,"plainLyrics":"faux"},{"trackName":"Un","artistName":"A","duration":200.5,"plainLyrics":"texte","syncedLyrics":"[00:01.00] calé"}]"""
                else -> 404 to "{}"
            }
        }.use {
            val m = Metadonnees(File(racine, "cache"), null, Adresses(deezer = it.url, paroles = it.url), accelerer = true)
            fun de(duree: Int, titre: String = "Un (Clip)") = m.paroles(Conseil(titre, "A feat. B", duree))
            assertEquals("[00:01.00] exact", de(100)); assertEquals("[00:01.00] calé", de(201)); assertEquals("texte", de(240)); assertNull(de(200, "Deux"))
        }
    }
}
