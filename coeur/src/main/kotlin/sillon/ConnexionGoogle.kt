package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Il faut (re)faire la connexion Google. Le message est affichable tel quel. */
class ConnexionRequise(message: String) : Exception(message)

/** Identifiants du projet Google Cloud, lus dans le JSON téléchargé (client « Application de bureau »). */
class ClientGoogle(val id: String, val secret: String, val urlConnexion: String, val urlJeton: String) {
    companion object {
        fun lire(fichier: File): ClientGoogle {
            if (!fichier.exists()) throw ConnexionRequise("Identifiants Google absents : place le JSON téléchargé dans $fichier")
            val installe = Json.parseToJsonElement(fichier.readText()).jsonObject.objet("installed")
                ?: throw ConnexionRequise("$fichier n'est pas un client de type « Application de bureau »")
            fun champ(nom: String) = installe.texte(nom) ?: throw ConnexionRequise("Champ « $nom » absent de $fichier")
            return ClientGoogle(champ("client_id"), champ("client_secret"), champ("auth_uri"), champ("token_uri"))
        }
    }
}

/**
 * Connexion par le navigateur, avec retour sur un port local (OAuth 2, PKCE).
 * Seul le jeton de renouvellement est gardé, dans un fichier lisible par l'utilisateur seul.
 */
class ConnexionGoogle(private val client: ClientGoogle, private val fichierJeton: File) {
    private var acces: String? = null
    private var expiration = 0L

    fun connecter(attenteMs: Int = 5 * 60_000, ouvrirNavigateur: (String) -> Unit) {
        val verificateur = alea()
        val etat = alea()
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { serveur ->
            val retour = "http://127.0.0.1:${serveur.localPort}"
            ouvrirNavigateur(
                client.urlConnexion + "?" + encoder(
                    mapOf(
                        "client_id" to client.id,
                        "redirect_uri" to retour,
                        "response_type" to "code",
                        "scope" to "https://www.googleapis.com/auth/youtube",
                        "code_challenge" to base64(MessageDigest.getInstance("SHA-256").digest(verificateur.toByteArray())),
                        "code_challenge_method" to "S256",
                        "state" to etat,
                        "access_type" to "offline",
                        "prompt" to "consent",
                    ),
                ),
            )
            val code = attendreCode(serveur, etat, System.currentTimeMillis() + attenteMs)
            val reponse = http(
                client.urlJeton,
                mapOf(
                    "client_id" to client.id, "client_secret" to client.secret, "code" to code,
                    "code_verifier" to verificateur, "grant_type" to "authorization_code", "redirect_uri" to retour,
                ),
            )
            if (reponse.code != 200) throw ConnexionRequise("Google a refusé la connexion (${motif(reponse)})")
            val renouvellement = reponse.json.texte("refresh_token")
                ?: throw ConnexionRequise("Google n'a pas donné de jeton durable, recommence la connexion")
            garder(reponse.json)
            ecrirePrive(fichierJeton, renouvellement)
        }
    }

    /** Jeton d'accès valide, renouvelé si besoin. */
    @Synchronized
    fun jeton(): String {
        acces?.let { if (System.currentTimeMillis() < expiration) return it }
        if (!fichierJeton.exists()) throw ConnexionRequise("Aucun compte Google connecté")
        val reponse = http(
            client.urlJeton,
            mapOf(
                "client_id" to client.id, "client_secret" to client.secret,
                "refresh_token" to fichierJeton.readText().trim(), "grant_type" to "refresh_token",
            ),
        )
        if (reponse.code == 400 && motif(reponse) == "invalid_grant") {
            fichierJeton.delete()
            throw ConnexionRequise("La connexion Google a expiré ou a été retirée")
        }
        if (reponse.code != 200) throw ErreurYoutube("Google ne répond pas correctement (${motif(reponse)})")
        garder(reponse.json)
        return acces!!
    }

    private fun garder(json: JsonObject) {
        acces = json.texte("access_token")
        // Une minute de marge pour ne pas partir avec un jeton qui expire en route.
        expiration = System.currentTimeMillis() + ((json.texte("expires_in")?.toLongOrNull() ?: 0) - 60) * 1000
    }

    private fun attendreCode(serveur: ServerSocket, etat: String, limite: Long): String {
        while (true) {
            val reste = limite - System.currentTimeMillis()
            if (reste <= 0) throw ConnexionRequise("Connexion abandonnée : pas de réponse du navigateur")
            // Attente courte, pour pouvoir abandonner en interrompant le fil.
            if (Thread.interrupted()) throw InterruptedException()
            serveur.soTimeout = minOf(reste, 500).toInt()
            val prise = try { serveur.accept() } catch (_: SocketTimeoutException) { continue }
            prise.use {
                it.soTimeout = 5_000
                // Le navigateur peut ouvrir des connexions vides ou demander /favicon.ico : on les ignore.
                val chemin = try {
                    it.getInputStream().bufferedReader().readLine()?.split(' ')?.getOrNull(1)
                } catch (_: SocketTimeoutException) { null } ?: return@use
                val parametres = chemin.substringAfter('?', "").split('&').filter { p -> '=' in p }
                    .associate { p -> p.substringBefore('=') to URLDecoder.decode(p.substringAfter('='), "UTF-8") }
                val valide = parametres["state"] == etat
                val code = parametres["code"].takeIf { valide }
                val texte = when {
                    code != null -> "Sillon est connecté. Tu peux fermer cet onglet et revenir dans Sillon."
                    valide -> "Connexion refusée. Tu peux fermer cet onglet."
                    else -> "Page inconnue."
                }
                val corps = "<!doctype html><meta charset=utf-8><meta name=viewport content=\"width=device-width\"><title>Sillon</title><p>$texte".toByteArray()
                it.getOutputStream().run {
                    write("HTTP/1.1 ${if (valide) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${corps.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(corps)
                    flush()
                }
                if (code != null) return code
                if (valide) throw ConnexionRequise("Connexion refusée (${parametres["error"] ?: "sans raison"})")
            }
        }
    }

    private fun motif(reponse: ReponseHttp) =
        runCatching { reponse.json.texte("error") }.getOrNull() ?: "code ${reponse.code}"

    private fun alea() = base64(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private fun base64(octets: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(octets)
}

/** Écrit un secret lisible par l'utilisateur seul, mis en place d'un coup. */
internal fun ecrirePrive(fichier: File, texte: String) {
    val dossier = fichier.absoluteFile.parentFile.toPath()
    Files.createDirectories(dossier)
    val temporaire = Files.createTempFile(
        dossier, "prive", null, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
    )
    Files.write(temporaire, texte.toByteArray())
    Files.move(temporaire, fichier.toPath(), REPLACE_EXISTING)
}
