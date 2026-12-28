package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Un service en panne ou qui refuse : on s'en passe, sans gêner la récolte. */
internal class ServiceIndisponible(message: String) : IOException(message)

/**
 * Accès à un service web : débit limité, réponses gardées sur disque, abandon après deux pannes de suite.
 * [intervalleMs] : temps minimal entre deux requêtes, tous fils confondus.
 */
internal class ServiceWeb(
    private val nom: String,
    private val intervalleMs: Long,
    private val cache: File,
    private val entetes: Map<String, String> = emptyMap(),
    private val attenteRefusMs: Long = 2_000,
    private val delaiMs: Int = 10_000,
) {
    private var prochaine = 0L
    private var pannes = 0

    /** Réponse JSON, ou null si le service ne connaît pas la ressource. [cle] identifie la requête dans le cache, gardée [conservationMs]. Une liste seule est rendue sous « data ». */
    fun json(url: String, formulaire: Map<String, String>? = null, cle: String = url, conservationMs: Long = CONSERVATION_MS): JsonObject? {
        val garde = File(cache, empreinteTexte("$nom $cle".toByteArray()) + ".json")
        if (garde.exists() && System.currentTimeMillis() - garde.lastModified() < conservationMs)
            runCatching { return garde.readText().takeIf { it.isNotEmpty() }?.let(::objet) }
        val reponse = demander(url, formulaire)
        if (reponse.code == 404) { ecrire(garde, ""); return null }
        val json = runCatching { objet(reponse.corps) }.getOrNull() ?: throw ServiceIndisponible("$nom a répondu ${reponse.code}")
        // Une erreur n'est jamais gardée : elle peut être passagère.
        if (reponse.code == 200 && "error" !in json) ecrire(garde, reponse.corps)
        return json
    }

    private fun objet(corps: String) = Json.parseToJsonElement(corps).let { if (it is JsonArray) buildJsonObject { put("data", it) } else it.jsonObject }

    fun image(url: String): ByteArray? = demander(url, null).takeIf { it.code == 200 }?.octets

    private fun demander(url: String, formulaire: Map<String, String>?): ReponseHttp {
        repeat(3) { essai ->
            if (synchronized(this) { pannes } >= 2) throw ServiceIndisponible("$nom ne répond pas")
            attendreSonTour()
            val reponse = try {
                http(url, formulaire, entetes = entetes, delaiMs = delaiMs)
            } catch (e: IOException) {
                synchronized(this) { pannes++ }
                throw ServiceIndisponible("$nom ne répond pas")
            }
            when {
                reponse.code == 429 || reponse.code == 503 ->
                    if (essai < 2) synchronized(this) { prochaine = maxOf(prochaine, System.currentTimeMillis() + attenteRefusMs * (essai + 1)) }
                reponse.code >= 500 -> { synchronized(this) { pannes++ }; throw ServiceIndisponible("$nom a répondu ${reponse.code}") }
                else -> { synchronized(this) { pannes = 0 }; return reponse }
            }
        }
        synchronized(this) { pannes++ }
        throw ServiceIndisponible("$nom est surchargé")
    }

    private fun attendreSonTour() {
        val attente = synchronized(this) {
            val maintenant = System.currentTimeMillis()
            val tour = maxOf(maintenant, prochaine)
            prochaine = tour + intervalleMs
            tour - maintenant
        }
        if (attente > 0) Thread.sleep(attente)
    }

    private fun ecrire(garde: File, texte: String) {
        runCatching {
            cache.mkdirs()
            val temporaire = File.createTempFile("cache", null, cache)
            temporaire.writeText(texte)
            temporaire.renameTo(garde)
        }.getOrDefault(false)
    }

    private companion object { const val CONSERVATION_MS = 90L * 24 * 3600 * 1000 }
}

/** Nom de fichier stable tiré d'un contenu. */
internal fun empreinteTexte(octets: ByteArray) = MessageDigest.getInstance("SHA-256").digest(octets).joinToString("") { "%02x".format(it) }
