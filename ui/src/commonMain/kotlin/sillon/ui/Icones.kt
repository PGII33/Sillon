package sillon.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Une seule famille : tracé de 2 sur une grille de 24, bouts ronds. */
internal object Icones {
    private const val ROND = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0 -18z"
    private const val DOSSIER = "M3 7a2 2 0 0 1 2 -2h4l2 2.5h8a2 2 0 0 1 2 2v7.5a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2z"

    val Recolte = icone("M12 4v11M7 10.5l5 5l5 -5M4 20h16")
    val Verifier = icone("M4 6h10M4 12h6M4 18h6M13.5 15.5l3 3l4.5 -6")
    val Bibliotheque = icone("M5 4v16M10 4v16M15 4.5l4 15")
    val Reglages = icone("M4 7h9M18.5 7h1.5M4 17h1.5M11 17h9M15.75 4.25a2.75 2.75 0 1 0 0 5.5a2.75 2.75 0 1 0 0 -5.5zM8.25 14.25a2.75 2.75 0 1 0 0 5.5a2.75 2.75 0 1 0 0 -5.5z")
    val Retour = icone("M19 12h-14M11 6l-6 6l6 6")
    val Suite = icone("M9 6l6 6l-6 6")
    val Playlists = icone("M4 6h13M4 11h7M4 16h5M19 17v-7.5l2 1M16.5 14.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5z")
    val Historique = icone("M4 8.5a8.5 8.5 0 1 1 -0.4 5M4 4v4.5h4.5M12 8v4.5l3 2")
    val Alerte = icone("${ROND}M12 7.5v5.5M12 16.4v0.1")
    val Question = icone("${ROND}M9.6 9.6a2.5 2.5 0 1 1 3.6 2.2c-0.8 0.4 -1.2 0.9 -1.2 1.7M12 16.6v0.1")
    val Fait = icone("${ROND}M8 12.4l2.8 2.8l5.2 -5.7")
    val Etape = icone(ROND)
    val Note = icone("M9 17.5v-11.5l10 -2v11.5M6.5 15a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5zM16.5 13a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0 -5z")
    val Dossier = icone(DOSSIER)
    val Ranger = icone("${DOSSIER}M12 10.5v5M9.7 13.3l2.3 2.3l2.3 -2.3")
    val Doublons = icone("M9 9h11v11h-11zM5 15h-1v-11h11v1")
    val Ignorer = icone("${ROND}M5.8 5.8l12.4 12.4")
    val Reparer = icone("M6 3h8l4 4v14h-12zM14 3v4h4M9 14.5l2.2 2.2l3.8 -4.2")
    val Annuler = icone("M8 5l-4 4l4 4M4 9h10a5 5 0 0 1 0 10h-5")
    val Scanner = icone("M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0 -13zM15.3 15.3l5.2 5.2")

    val Conseils = icone("M12 3.5l1.9 5.1l5.1 1.9l-5.1 1.9l-1.9 5.1l-1.9 -5.1l-5.1 -1.9l5.1 -1.9zM19 16v5M16.5 18.5h5")
    val Actualiser = icone("M19.5 12a7.5 7.5 0 1 1 -2.2 -5.3l2.2 2.3M19.5 4.5v4.5h-4.5")
    val PlusTard = icone("M7 4h10v16l-5 -4l-5 4z")
    val Remettre = icone("M12 5v14M5 12h14")
    val Lire = icone("M8 5.5v13l10.5 -6.5z")
    val Pause = icone("M8.5 5.5v13M15.5 5.5v13")
    val Suivant = icone("M6 6v12l9 -6zM18.5 6v12")
    val Precedent = icone("M18 6v12l-9 -6zM5.5 6v12")
    val Melanger = icone("M4 7h2.5c5 0 5.5 10 10.5 10h3M4 17h2.5c1.6 0 2.8 -1 3.7 -2.4M13.3 9.4c0.9 -1.4 2.1 -2.4 3.7 -2.4h3M17.5 4.5l2.5 2.5l-2.5 2.5M17.5 14.5l2.5 2.5l-2.5 2.5")
    val Paroles = icone("M4 5h16v11h-9l-4 4v-4h-3zM8 9h8M8 12.5h5")
    val Theme = icone("${ROND}M12 3v18M15.5 5v14")
    val Trier = icone("M4 7h16M7 12h10M10 17h4")
    val File = icone("M4 6h16M4 11h16M4 16h9M17 14.5v6l4 -3z")
    val Artiste = icone("M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0 -8zM4.5 20c0.8 -3.6 3.8 -5 7.5 -5s6.7 1.4 7.5 5")
    val Fermer = icone("M6 6l12 12M18 6l-12 12")
    val EnLecture = icone("M5 14v5M10 8v11M15 11v8M20 5v14")

    private fun icone(trace: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(trace), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
}
