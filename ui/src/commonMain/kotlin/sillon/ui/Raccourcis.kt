package sillon.ui

import androidx.compose.ui.input.key.*

/** Touches qui valent partout dans la fenêtre. Rend faux si la touche ne nous concerne pas. */
fun Vue.raccourci(e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown) return false
    if (e.isCtrlPressed) {
        when (e.key) {
            Key.F -> { if (ecran != null || onglet != Onglet.Conseils && onglet != Onglet.Ecouter) aller(Onglet.Ecouter); viserRecherche = true }
            Key.DirectionRight -> lecteur.suivant()
            Key.DirectionLeft -> lecteur.precedent()
            Key.Comma -> ouvrir(Ecran.Reglages)
            else -> aller(Onglet.entries.getOrNull(listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five).indexOf(e.key)) ?: return false)
        }
        return true
    }
    // Dans un champ, ces touches écrivent.
    if (ecrit) return false
    when (e.key) {
        Key.Spacebar -> if (lecteur.etat.value.courant != null) basculer() else return false
        Key.Escape -> if (ecran != null) retour() else return false
        else -> return false
    }
    return true
}
