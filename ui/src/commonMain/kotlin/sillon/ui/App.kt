package sillon.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import sillon.PlaylistSource
import sillon.resumer

private enum class Onglet(val titre: String) { Recolte("Récolte"), Bibliotheque("Bibliothèque"), Reglages("Réglages") }

@Composable
fun App(sources: List<PlaylistSource>) {
    var onglet by remember { mutableStateOf(Onglet.Recolte) }
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Scaffold(
            topBar = {
                PrimaryTabRow(onglet.ordinal, Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                    Onglet.entries.forEach { Tab(it == onglet, { onglet = it }, text = { Text(it.titre) }) }
                }
            },
        ) { marges ->
            Box(Modifier.padding(marges).fillMaxSize().padding(24.dp), Alignment.Center) {
                Text(
                    if (onglet == Onglet.Recolte) resumer(sources) else "Bientôt disponible",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}
