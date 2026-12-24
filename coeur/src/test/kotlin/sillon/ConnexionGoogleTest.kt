package sillon

import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class ConnexionGoogleTest {
    private val dossier = createTempDirectory().toFile()
    private val jeton = File(dossier, "sillon/jeton")
    @AfterTest fun nettoyer() { dossier.deleteRecursively() }

    private fun client(serveur: FauxServeur) = ClientGoogle("moi", "secret", "${serveur.url}/auth", "${serveur.url}/token")
    private fun visiter(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).responseCode

    @Test fun `la connexion garde un jeton lisible par l'utilisateur seul`() {
        var defi = ""
        FauxServeur { _, p, _ ->
            val attendu = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(p["code_verifier"]!!.toByteArray()))
            if (p["code"] == "le code" && attendu == defi) 200 to """{"access_token":"A","refresh_token":"R","expires_in":3600}"""
            else 400 to """{"error":"invalid_request"}"""
        }.use { serveur ->
            val connexion = ConnexionGoogle(client(serveur), jeton)
            connexion.connecter { url ->
                val p = lireParametres(url.substringAfter('?'))
                defi = p["code_challenge"]!!
                thread {
                    assertEquals(404, visiter("${p["redirect_uri"]}/favicon.ico"))
                    assertEquals(404, visiter("${p["redirect_uri"]}/?state=pirate&code=vole"))
                    visiter("${p["redirect_uri"]}/?state=${p["state"]}&code=le+code")
                }
            }
            assertEquals("A", connexion.jeton())
            assertEquals("R", jeton.readText())
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(jeton.toPath())))
        }
    }

    @Test fun `un refus dans le navigateur donne un message clair`() {
        FauxServeur { _, _, _ -> 500 to "" }.use { serveur ->
            val e = assertFailsWith<ConnexionRequise> {
                ConnexionGoogle(client(serveur), jeton).connecter { url ->
                    val p = lireParametres(url.substringAfter('?'))
                    thread { visiter("${p["redirect_uri"]}/?state=${p["state"]}&error=access_denied") }
                }
            }
            assertEquals("Connexion refusée (access_denied)", e.message)
            assertFalse(jeton.exists())
        }
    }

    @Test fun `sans réponse du navigateur, la connexion est abandonnée`() {
        FauxServeur { _, _, _ -> 500 to "" }.use { serveur ->
            assertFailsWith<ConnexionRequise> { ConnexionGoogle(client(serveur), jeton).connecter(attenteMs = 50) {} }
        }
    }

    @Test fun `le jeton d'accès est renouvelé puis réutilisé`() {
        var appels = 0
        FauxServeur { _, p, _ -> appels++; 200 to """{"access_token":"${p["refresh_token"]}-$appels","expires_in":3600}""" }.use { serveur ->
            jeton.parentFile.mkdirs(); jeton.writeText("R")
            val connexion = ConnexionGoogle(client(serveur), jeton)
            assertEquals(listOf("R-1", "R-1"), List(2) { connexion.jeton() })
        }
    }

    @Test fun `une connexion expirée demande de se reconnecter, une panne non`() {
        var reponse = 503 to "panne"
        FauxServeur { _, _, _ -> reponse }.use { serveur ->
            jeton.parentFile.mkdirs(); jeton.writeText("R")
            val connexion = ConnexionGoogle(client(serveur), jeton)
            assertFailsWith<ErreurYoutube> { connexion.jeton() }
            assertTrue(jeton.exists())
            reponse = 400 to """{"error":"invalid_grant"}"""
            assertFailsWith<ConnexionRequise> { connexion.jeton() }
            assertFalse(jeton.exists(), "un jeton refusé ne sert plus")
        }
    }
}
