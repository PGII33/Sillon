package sillon

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class MisesAJourTest {
    private val racine = createTempDirectory().toFile()
    @AfterTest fun nettoyer() { racine.deleteRecursively() }

    @Test fun `les versions se comparent par nombres`() {
        assertTrue(Version.lire("v0.10.0")!! > Version.lire("0.9.12")!!); assertEquals("1.2.3", Version.lire("v1.2.3").toString())
        for (faux in listOf("", "1.2", "v1.2.3-essai", "abc")) assertNull(Version.lire(faux))
        assertNotNull(Version.ACTUELLE)
    }

    private class Source(var publiee: Version?, override var libre: Boolean = true) : SourceDeVersions {
        val preparees = ArrayList<Version>(); var installee: Version? = null; var panne: String? = null
        override fun derniere() = publiee
        override fun preparer(version: Version, avance: (Float) -> Unit) { panne?.let { throw MiseAJourImpossible(it) }; avance(0.5f); preparees += version }
        override fun installer(version: Version) { installee = version }
    }

    @Test fun `une nouvelle version se prépare une fois, l'ancienne ou la même jamais`() {
        val source = Source(Version(1, 0, 0)); val m = MisesAJour(source, Version(1, 0, 0))
        m.chercher(true); assertNull(m.suivi.value.nouvelle); assertTrue(m.suivi.value.verifiee)
        source.publiee = Version(0, 9, 0); m.chercher(true); assertNull(m.suivi.value.nouvelle)
        source.publiee = Version(1, 1, 0); m.installer(); assertNull(source.installee, "rien n'est prêt")
        repeat(2) { m.chercher(true) }
        assertEquals(listOf(Version(1, 1, 0)), source.preparees); m.installer(); assertEquals(Version(1, 1, 0), source.installee)
        source.publiee = Version(1, 2, 0); source.panne = "Plus de place"; m.chercher(true)
        assertEquals("Plus de place", m.suivi.value.erreur); assertFalse(m.suivi.value.prete); assertFalse(m.suivi.value.prepare)
    }

    @Test fun `en 4G, seule une demande télécharge`() {
        val source = Source(Version(2, 0, 0), libre = false); val m = MisesAJour(source, Version(1, 0, 0))
        m.chercher(true); assertEquals(Version(2, 0, 0), m.suivi.value.nouvelle); assertFalse(m.suivi.value.prete)
        m.chercher(false); assertTrue(m.suivi.value.prete)
    }

    @Test fun `le fichier de GitHub est vérifié, même servi par un autre serveur`() {
        val contenu = "APPLI".repeat(50_000).toByteArray()
        var empreinte = MessageDigest.getInstance("SHA-256").digest(contenu).joinToString("") { "%02x".format(it) }
        var publie = true
        val serveur = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url = "http://127.0.0.1:${serveur.address.port}"
        serveur.createContext("/") { e ->
            val chemin = e.requestURI.path
            val corps = when {
                chemin == "/ailleurs" -> contenu
                chemin == "/releases/latest" -> if (!publie) null else """{"tag_name":"v3.0.0","assets":[{"name":"sillon-3.0.0-x86_64.apk","url":"$url/faux","size":1},{"name":"sillon-3.0.0-arm64-v8a.apk","url":"$url/fichier","size":${contenu.size},"digest":"sha256:$empreinte"}]}""".toByteArray()
                else -> ByteArray(0)
            }
            if (chemin == "/fichier") e.responseHeaders.add("Location", "$url/ailleurs")
            e.sendResponseHeaders(if (corps == null) 404 else if (chemin == "/fichier") 302 else 200, if (corps == null || corps.isEmpty()) -1 else corps.size.toLong())
            e.responseBody.use { if (corps != null && corps.isNotEmpty()) it.write(corps) }
        }
        serveur.start()
        try {
            val dossier = File(racine, "versions"); publie = false
            val g = VersionsGitHub(dossier, "-arm64-v8a.apk", url)
            assertNull(g.derniere(), "rien de publié"); publie = true
            val v = g.derniere()!!; assertEquals(Version(3, 0, 0), v)
            var avance = 0f; g.telecharger(v) { avance = it }
            assertContentEquals(contenu, g.fichier(v).readBytes()); assertEquals(1f, avance)
            g.oublier(v); assertEquals(emptyList(), dossier.list()!!.toList())
            empreinte = "0".repeat(64); g.derniere()
            assertFailsWith<MiseAJourImpossible> { g.telecharger(v) {} }; assertFalse(g.fichier(v).exists())
        } finally { serveur.stop(0) }
    }
}
