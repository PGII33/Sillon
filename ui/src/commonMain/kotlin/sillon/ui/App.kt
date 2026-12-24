package sillon.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private enum class Onglet(val titre: String) { Recolte("Récolte"), Bibliotheque("Bibliothèque"), Reglages("Réglages") }

/** [couleurs] : celles du système quand il en propose. */
@Composable
fun App(vue: Vue, couleurs: ColorScheme? = null) {
    var onglet by rememberSaveable { mutableStateOf(Onglet.Recolte) }
    val bulle = remember { SnackbarHostState() }
    vue.message?.let { texte ->
        LaunchedEffect(texte) { bulle.showSnackbar(texte, duration = SnackbarDuration.Long); if (vue.message == texte) vue.message = null }
    }
    vue.erreur?.let { texte ->
        LaunchedEffect(texte) { bulle.showSnackbar(texte, "Fermer", duration = SnackbarDuration.Indefinite); vue.erreur = null }
    }
    MaterialTheme(couleurs ?: if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Scaffold(
            topBar = {
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    val ecran = vue.ecran
                    if (ecran == null) PrimaryTabRow(onglet.ordinal) {
                        Onglet.entries.forEach { Tab(it == onglet, { onglet = it }, text = { Text(it.titre, maxLines = 1, overflow = TextOverflow.Ellipsis) }) }
                    } else Row(Modifier.fillMaxWidth().height(56.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ vue.ecran = null }) { Text("Retour") }
                        Text(if (ecran == Ecran.Playlists) "Playlists à vider" else "Historique", style = MaterialTheme.typography.titleLarge)
                    }
                    vue.occupation?.let {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(it, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                            TextButton(vue::abandonner) { Text("Annuler") }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(bulle) },
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { marges ->
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                val cadre = Modifier.widthIn(max = 720.dp).fillMaxSize()
                when (vue.ecran) {
                    Ecran.Playlists -> EcranPlaylists(vue, marges, cadre)
                    Ecran.Historique -> EcranHistorique(vue, marges, cadre)
                    null -> when (onglet) {
                        Onglet.Recolte -> EcranRecolte(vue, marges, cadre)
                        Onglet.Bibliotheque -> Box(cadre.padding(marges).padding(24.dp), Alignment.Center) {
                            Text("Le scan de la bibliothèque arrivera dans une prochaine version.")
                        }
                        Onglet.Reglages -> EcranReglages(vue, marges, cadre)
                    }
                }
            }
        }
    }
}
