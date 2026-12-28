package sillon.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

/**
 * La place disponible. [contenu] : largeur de l'écran sans la navigation. [large] : la navigation est sur le côté et la lecture en bas, sur toute la largeur.
 * [menu] : la navigation a la place d'écrire ses noms à côté des icônes.
 */
internal data class Format(val contenu: Dp, val large: Boolean, val menu: Boolean) {
    /** Assez de place pour des tableaux et deux volets. */
    val tableau: Boolean get() = large && contenu >= 760.dp
    /** Centre le contenu sur les très grands écrans : titres, listes et pochettes partagent les mêmes bords. */
    val marge: Dp get() = if (!large) 16.dp else ((contenu - LARGEUR_MAX) / 2).coerceAtLeast(if (tableau) 32.dp else 24.dp)
    private val utile get() = contenu - marge * 2
    /** Pochettes par rangée sur grand écran, et leur côté. */
    val colonnes: Int get() = ((utile + ECART) / (POCHETTE_MIN + ECART)).toInt().coerceAtLeast(2)
    val vignette: Dp get() = if (large) (utile - ECART * (colonnes - 1)) / colonnes else 136.dp

    companion object {
        val LARGEUR_MAX = 1280.dp
        val ECART = 20.dp
        private val POCHETTE_MIN = 156.dp
        /** Barre latérale avec ses noms, ou réduite. */
        val MENU = 224.dp
        val RAIL = 80.dp
        fun pour(largeur: Dp): Format = when {
            largeur < 600.dp -> Format(largeur, large = false, menu = false)
            largeur < 1100.dp -> Format(largeur - RAIL, large = true, menu = false)
            else -> Format(largeur - MENU, large = true, menu = true)
        }
    }
}

internal val LocalFormat = staticCompositionLocalOf { Format(390.dp, large = false, menu = false) }
internal val marge: Dp @Composable get() = LocalFormat.current.marge

/** Barre de défilement, pour la souris. Rien au doigt. */
@Composable internal expect fun Ascenseur(etat: LazyGridState, modifier: Modifier)
@Composable internal expect fun Ascenseur(etat: LazyListState, modifier: Modifier)
