package sillon

import kotlinx.serialization.json.*
import java.io.File
import java.io.FileOutputStream

/**
 * Fichier d'objets JSON, un par ligne, auquel on ne fait qu'ajouter.
 * Chaque ligne est poussée sur le disque avant de continuer, pour survivre à une coupure.
 */
internal class LignesSures(private val fichier: File) {
    init {
        fichier.absoluteFile.parentFile.mkdirs()
        // Une coupure peut laisser une ligne sans fin : la suivante doit commencer proprement.
        if (fichier.length() > 0 && fichier.readBytes().last() != '\n'.code.toByte()) fichier.appendText("\n")
    }

    /** Les lignes abîmées sont ignorées. */
    fun <T : Any> lire(convertir: (JsonObject) -> T): List<T> =
        if (!fichier.exists()) emptyList()
        else fichier.readLines().mapNotNull { runCatching { convertir(Json.parseToJsonElement(it).jsonObject) }.getOrNull() }

    fun ajouter(objets: List<JsonObject>) {
        if (objets.isEmpty()) return
        FileOutputStream(fichier, true).use { f ->
            f.write(objets.joinToString("") { "$it\n" }.toByteArray())
            f.fd.sync()
        }
    }
}
