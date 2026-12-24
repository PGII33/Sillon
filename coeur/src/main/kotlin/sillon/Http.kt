package sillon

import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

internal class ReponseHttp(val code: Int, val corps: String) {
    val json: JsonObject get() = Json.parseToJsonElement(corps).jsonObject
}

internal fun encoder(parametres: Map<String, String>) =
    parametres.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

/** Requête HTTP simple. [formulaire] ou [json] non nul : envoi en POST. HttpURLConnection existe sur Android et sur PC. */
internal fun http(
    url: String, formulaire: Map<String, String>? = null, json: JsonObject? = null, jeton: String? = null, methode: String? = null,
): ReponseHttp {
    val connexion = URI(url).toURL().openConnection() as HttpURLConnection
    connexion.connectTimeout = 15_000
    connexion.readTimeout = 30_000
    jeton?.let { connexion.setRequestProperty("Authorization", "Bearer $it") }
    methode?.let { connexion.requestMethod = it }
    val corps = formulaire?.let(::encoder) ?: json?.toString()
    if (corps != null) {
        connexion.requestMethod = "POST"
        connexion.doOutput = true
        connexion.setRequestProperty("Content-Type", if (json != null) "application/json" else "application/x-www-form-urlencoded")
        connexion.outputStream.use { it.write(corps.toByteArray()) }
    }
    val code = connexion.responseCode
    val flux = if (code < 400) connexion.inputStream else connexion.errorStream
    return ReponseHttp(code, flux?.use { it.readBytes().decodeToString() }.orEmpty())
}

internal fun JsonObject.texte(cle: String): String? = (this[cle] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.objet(cle: String): JsonObject? = this[cle] as? JsonObject
