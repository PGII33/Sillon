package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException

/**
 * Clés AcoustID : celle de l'application, et celle de l'utilisateur, exigée à partir du 1er janvier 2027.
 * La seconde s'obtient par un lien que l'utilisateur approuve.
 */
class ClesAcoustId(private val fichierApplication: File, private val fichierUtilisateur: File, private val base: String = ADRESSE) {
    val application: String? get() = lire(fichierApplication)
    val utilisateur: String? get() = lire(fichierUtilisateur)

    /** [montrer] reçoit l'adresse à ouvrir et le code à y vérifier. Rend vrai si l'utilisateur a approuvé. */
    fun relier(appareil: String, attenteMs: Long = 10 * 60_000, pauseMs: Long = 3_000, montrer: (url: String, code: String) -> Unit): Boolean {
        val app = application ?: throw ErreurYoutube("Clé d'application AcoustID absente : $fichierApplication")
        val demande = http("$base/user/request_link", mapOf("device" to appareil), entetes = mapOf("Acoustid-App-Key" to app))
        val reponse = runCatching { demande.json.objet("user") }.getOrNull() ?: throw IOException("AcoustID a refusé la demande (${demande.code})")
        val cle = reponse.texte("apikey")!!
        val lien = reponse.objet("link")!!
        montrer(lien.texte("url")!!, lien.texte("code")!!)
        val limite = System.currentTimeMillis() + attenteMs
        while (System.currentTimeMillis() < limite) {
            Thread.sleep(pauseMs)
            val etat = http("$base/user/link_status", emptyMap(), entetes = mapOf("Acoustid-App-Key" to app, "Acoustid-User-Key" to cle))
            when (runCatching { etat.json.objet("key")?.texte("state") }.getOrNull()) {
                "approved" -> { ecrirePrive(fichierUtilisateur, cle); return true }
                "pending", null -> {}
                else -> return false
            }
        }
        return false
    }

    private fun lire(fichier: File) = fichier.takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }

    companion object { const val ADRESSE = "https://api.acoustid.org/v2" }
}
