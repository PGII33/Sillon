package sillon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import sillon.*

/**
 * Paroles du morceau en cours. Calées, elles suivent la voix : la ligne chantée ressort et reste vers le haut de l'écran, toucher une ligne y saute.
 * Faire défiler soi-même suspend le suivi, un bouton le reprend.
 */
@Composable
internal fun EcranParoles(vue: Vue, m: PaddingValues) {
    val e by vue.lecteur.etat.collectAsState()
    val x = e.courant
    val lues by produceState<Pair<Morceau, Paroles?>?>(null, x?.fichier) { value = null; value = x?.let { it to vue.paroles(it) } }
    if (x == null || lues != null && lues!!.second == null) return Grille(m, Colonnes.UNE) {
        item { if (x == null) Vide(Icones.Paroles, "Rien en lecture", "Les paroles du morceau en cours apparaîtront ici.") else Vide(Icones.Paroles, "Pas de paroles", if (x.conseil != null) "Aucune n'a été trouvée pour « ${x.titre} »." else "« ${x.titre} » n'en a pas dans ses étiquettes. Un scan peut en trouver.") }
    }
    val paroles = lues?.takeIf { it.first.fichier == x.fichier }?.second ?: return Grille(m, Colonnes.UNE) { item { LinearProgressIndicator(Modifier.fillMaxWidth()) } }
    key(x.fichier) { if (paroles.calees) Calees(vue, paroles, m) else Simples(paroles, m) }
}

@Composable
private fun Simples(p: Paroles, m: PaddingValues) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(marge, m.calculateTopPadding() + 8.dp, marge, m.calculateBottomPadding() + 24.dp)) {
    itemsIndexed(p.lignes) { _, l -> Text(l.texte, Modifier.widthIn(max = 760.dp).padding(vertical = 4.dp), style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun Calees(vue: Vue, p: Paroles, m: PaddingValues) {
    val liste = rememberLazyListState()
    var suivre by remember { mutableStateOf(true) }
    // Un compte : quand la ligne change en plein défilement, le suivant commence avant que le précédent n'ait fini.
    var nosDefilements by remember { mutableIntStateOf(0) }
    // Le lecteur ne donne sa position que quelques fois par seconde : entre deux, on avance avec l'horloge.
    val ligne by produceState(-1) {
        vue.lecteur.etat.collectLatest { e ->
            val recu = System.nanoTime()
            do {
                value = p.ligneA(e.position + if (e.joue) (System.nanoTime() - recu) / 1_000_000 else 0)
                delay(50)
            } while (e.joue)
        }
    }
    LaunchedEffect(ligne, suivre) {
        if (!suivre) return@LaunchedEffect
        nosDefilements++
        try { liste.animateScrollToItem(maxOf(0, ligne), if (ligne <= 0) 0 else -liste.layoutInfo.viewportSize.height / 4) } finally { nosDefilements-- }
    }
    // Molette comme doigt : tout défilement qui ne vient pas de nous est celui de l'utilisateur.
    LaunchedEffect(Unit) { snapshotFlow { liste.isScrollInProgress && nosDefilements == 0 }.collect { if (it) suivre = false } }

    Box(Modifier.fillMaxSize().padding(top = m.calculateTopPadding(), bottom = m.calculateBottomPadding())) {
        LazyColumn(Modifier.fillMaxSize(), liste, contentPadding = PaddingValues(start = marge - 8.dp, end = marge - 8.dp, top = 8.dp, bottom = 320.dp)) {
            itemsIndexed(p.lignes) { i, l ->
                Text(
                    l.texte.ifEmpty { "♪" },
                    Modifier.widthIn(max = 760.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Aller à cette ligne") { vue.lecteur.aller(l.debut!!); suivre = true }
                        .semantics { selected = i == ligne }.padding(horizontal = 8.dp, vertical = 10.dp),
                    // Même taille et même graisse pour toutes : le texte ne bouge pas quand la ligne change.
                    color = if (i == ligne) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge,
                )
            }
        }
        Ascenseur(liste, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp).padding(end = 2.dp))
        if (!suivre) Button({ suivre = true }, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) { Text("Suivre la lecture") }
    }
}
