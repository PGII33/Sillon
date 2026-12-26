package sillon

import kotlinx.coroutines.flow.StateFlow

/** [position] et [duree] en millisecondes. [file] : ce qui est joué puis suivra. */
data class EtatLecteur(
    val file: List<Morceau> = emptyList(), val index: Int = 0, val joue: Boolean = false, val position: Long = 0, val duree: Long = 0,
    /** Pourquoi le dernier morceau n'a pas pu être lu. */
    val erreur: String? = null,
    /** Le son arrive du réseau, et il en manque pour jouer. */
    val charge: Boolean = false,
) {
    val courant: Morceau? get() = file.getOrNull(index)
}

/** Ce que l'interface attend du lecteur, propre à chaque système. Il continue écran éteint ou fenêtre derrière. */
interface Lecteur {
    val etat: StateFlow<EtatLecteur>
    fun jouer(file: List<Morceau>, depart: Int = 0)
    fun basculer()
    fun suivant()
    /** Revient au début du morceau, ou au précédent s'il vient de commencer. */
    fun precedent()
    fun aller(position: Long)
    /** Saute à un morceau de la file. */
    fun choisir(index: Int)
    /** Arrête et vide la file. */
    fun fermer()

    companion object {
        /** Au-delà, [precedent] revient au début du morceau. */
        const val DEBUT_MS = 3_000L
    }
}
