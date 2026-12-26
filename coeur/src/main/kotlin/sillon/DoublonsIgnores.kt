package sillon

import kotlinx.serialization.json.*
import java.io.File
import kotlin.math.abs

/**
 * Doublons que l'utilisateur garde exprès. Retenus par ce qu'est le morceau, pas par ses fichiers, qui peuvent changer de place.
 * Un exemplaire de plus que ceux qu'il a vus est de nouveau signalé.
 */
class DoublonsIgnores(donnees: File) {
    private data class Ignore(val identite: String, val duree: Int, val copies: Int) {
        fun concerne(groupe: List<Proposition>) = groupe.first().identite == identite && abs(groupe.first().duree - duree) <= 3
    }

    private val lignes = LignesSures(File(donnees, "doublons.jsonl"))
    private val tous = ArrayList<Ignore>()

    init { lignes.lire { o -> Ignore(o.texte("identite")!!, o.texte("duree")!!.toInt(), o.texte("copies")!!.toInt()) }.forEach(::retenir) }

    @Synchronized operator fun contains(groupe: List<Proposition>) = tous.any { it.concerne(groupe) && groupe.size <= it.copies }

    /** [ignorer] faux : le doublon est de nouveau signalé. */
    @Synchronized fun noter(groupe: List<Proposition>, ignorer: Boolean) {
        val p = groupe.first()
        val ignore = Ignore(p.identite ?: return, p.duree, if (ignorer) groupe.size else 0)
        lignes.ajouter(listOf(buildJsonObject { put("identite", ignore.identite); put("duree", ignore.duree); put("copies", ignore.copies) }))
        retenir(ignore)
    }

    private fun retenir(i: Ignore) {
        tous.removeAll { it.identite == i.identite && abs(it.duree - i.duree) <= 3 }
        if (i.copies > 0) tous += i
    }
}
