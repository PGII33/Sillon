package sillon

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder

/** Faux Google local : aucune requête de test ne sort de la machine. */
class FauxServeur(repondre: (chemin: String, parametres: Map<String, String>, autorisation: String?) -> Pair<Int, String>) : AutoCloseable {
    private val serveur = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { e ->
            val brut = (e.requestURI.rawQuery ?: "") + "&" + e.requestBody.readBytes().decodeToString()
            val (code, corps) = repondre(e.requestURI.path, lireParametres(brut), e.requestHeaders.getFirst("Authorization"))
            val octets = corps.toByteArray()
            e.sendResponseHeaders(code, if (code == 204) -1 else octets.size.toLong())
            e.responseBody.use { if (code != 204) it.write(octets) }
        }
        start()
    }
    val url = "http://127.0.0.1:${serveur.address.port}"
    override fun close() = serveur.stop(0)
}

fun lireParametres(brut: String) = brut.split('&').filter { '=' in it }
    .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
