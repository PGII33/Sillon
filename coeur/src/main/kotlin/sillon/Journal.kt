package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.FileOutputStream

enum class Etat { RANGEMENT, ACQUIS, ECHEC, ECHEC_DEFINITIF }

/** Où en est une vidéo. [fichier] : sa place dans la bibliothèque ; [raison] : celle de l'échec. */
data class Avancement(val video: String, val etat: Etat, val fichier: String? = null, val raison: String? = null)

/**
 * Mémoire des récoltes : une ligne JSON par changement, la dernière l'emporte.
 * Chaque ligne est poussée sur le disque avant de continuer, pour reprendre après une coupure.
 */
class Journal(private val fichier: File) {
    private val etats = LinkedHashMap<String, Avancement>()

    init {
        fichier.absoluteFile.parentFile.mkdirs()
        if (fichier.exists()) {
            fichier.forEachLine { ligne -> lire(ligne)?.let { etats[it.video] = it } }
            // Une coupure peut laisser une ligne sans fin : la suivante doit commencer proprement.
            if (fichier.length() > 0 && fichier.readBytes().last() != '\n'.code.toByte()) fichier.appendText("\n")
        }
    }

    @Synchronized operator fun get(video: String): Avancement? = etats[video]

    @Synchronized fun noter(a: Avancement) {
        val ligne = buildJsonObject {
            put("video", a.video); put("etat", a.etat.name)
            a.fichier?.let { put("fichier", it) }
            a.raison?.let { put("raison", it) }
        }
        FileOutputStream(fichier, true).use { it.write("$ligne\n".toByteArray()); it.fd.sync() }
        etats[a.video] = a
    }

    private fun lire(ligne: String): Avancement? = runCatching {
        val o = Json.parseToJsonElement(ligne).jsonObject
        Avancement(o.texte("video")!!, Etat.valueOf(o.texte("etat")!!), o.texte("fichier"), o.texte("raison"))
    }.getOrNull()
}
