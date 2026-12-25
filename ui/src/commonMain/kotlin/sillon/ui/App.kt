package sillon.ui

import androidx.compose.foundation.background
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
                Column(Modifier.background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    val ecran = vue.ecran
                    if (ecran == null) PrimaryTabRow(onglet.ordinal) {
                        Onglet.entries.forEach { Tab(it == onglet, { onglet = it }, text = { Text(it.titre, maxLines = 1, overflow = TextOverflow.Ellipsis) }) }
                    } else Row(Modifier.fillMaxWidth().height(56.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(vue::retour) { Text("Retour") }
                        Text(ecran.titre, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                    }
                    val s by vue.etabli.suivi.collectAsState()
                    s.travail?.let { travail ->
                        val total = s.total
                        if (total == null || total == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LinearProgressIndicator({ s.fait.toFloat() / total }, Modifier.fillMaxWidth())
                        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (total == null) travail else "$travail : ${s.fait} sur $total", Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                            TextButton(vue.etabli::arreter) { Text("Arrêter") }
                        }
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
                    Ecran.Propositions -> EcranPropositions(vue, marges, cadre)
                    Ecran.Reparations -> EcranReparations(vue, marges, cadre)
                    Ecran.Doublons -> EcranDoublons(vue, marges, cadre)
                    Ecran.Rangements -> EcranRangements(vue, marges, cadre)
                    Ecran.Retouches -> EcranRetouches(vue, marges, cadre)
                    Ecran.Exclusions -> EcranExclusions(vue, marges, cadre)
                    null -> when (onglet) {
                        Onglet.Recolte -> EcranRecolte(vue, marges, cadre)
                        Onglet.Bibliotheque -> EcranBibliotheque(vue, marges, cadre)
                        Onglet.Reglages -> EcranReglages(vue, marges, cadre)
                    }
                }
            }
        }
    }
}
