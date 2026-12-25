package sillon

import kotlinx.serialization.json.*
import java.io.File

enum class Etat { RANGEMENT, ACQUIS, ECHEC, ECHEC_DEFINITIF }

/**
 * Où en est une vidéo. [fichier] : sa place dans la bibliothèque ; [raison] : celle de l'échec.
 * [aCompleter] : morceau rangé sans métadonnées sûres.
 */
data class Avancement(
    val video: String, val etat: Etat, val fichier: String? = null, val raison: String? = null, val aCompleter: Boolean = false,
)

/** Mémoire des récoltes : le dernier avancement noté pour chaque vidéo. */
class Journal(fichier: File) {
    private val lignes = LignesSures(fichier)
    private val etats = lignes.lire {
        Avancement(it.texte("video")!!, Etat.valueOf(it.texte("etat")!!), it.texte("fichier"), it.texte("raison"), it.texte("aCompleter") == "true")
    }.associateByTo(HashMap()) { it.video }

    @Synchronized operator fun get(video: String): Avancement? = etats[video]

    /** Un morceau acquis a été renommé : sans cela, la récolte le croirait effacé et le reprendrait. */
    @Synchronized fun deplacer(ancien: String, nouveau: String) =
        etats.values.filter { it.fichier == ancien }.forEach { noter(it.copy(fichier = nouveau)) }

    @Synchronized fun noter(a: Avancement) {
        lignes.ajouter(listOf(buildJsonObject {
            put("video", a.video); put("etat", a.etat.name)
            a.fichier?.let { put("fichier", it) }
            a.raison?.let { put("raison", it) }
            if (a.aCompleter) put("aCompleter", true)
        }))
        etats[a.video] = a
    }
}
