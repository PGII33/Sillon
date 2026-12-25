package sillon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sillon.*

@Composable
internal fun EcranEcouter(vue: Vue, m: PaddingValues) {
    val s by vue.catalogue.suivi.collectAsState()
    val lecture by vue.lecteur.etat.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val liste = remember(s.morceaux, vue.recherche) { s.morceaux.chercher(vue.recherche) }
    Grille(m) {
        if (!acces || vue.bibliotheque == null) return@Grille bande { Vide(Icones.Note, "Aucune musique à écouter", "Tes morceaux apparaîtront ici.") { AccesOu(vue, acces) {} } }
        if (!s.lu) return@Grille
        if (s.morceaux.isEmpty()) return@Grille bande { Vide(Icones.Note, "Aucun morceau", "Récolte une playlist, ou choisis un autre dossier de musique dans les réglages.") }
        bande("recherche") {
            OutlinedTextField(
                vue.recherche, { vue.recherche = it }, Modifier.fillMaxWidth(), placeholder = { Text("Titre, artiste ou album") }, singleLine = true, shape = CircleShape,
                leadingIcon = { Icon(Icones.Scanner, null) }, trailingIcon = if (vue.recherche.isEmpty()) null else { { BoutonIcone(Icones.Fermer, "Effacer") { vue.recherche = "" } } },
            )
        }
        bande("tout") {
            Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Discret(morceaux(liste.size) + if (s.aLire > 0) ", lecture des étiquettes" else "", Modifier.weight(1f))
                if (liste.isNotEmpty()) Button({ vue.ecouter(liste.shuffled(), 0) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(Icones.Melanger, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Aléatoire")
                }
            }
        }
        itemsIndexed(liste, { _, it -> it.fichier.path }) { i, x -> LigneMorceau(vue, x, x.fichier == lecture.courant?.fichier) { vue.ecouter(liste, i) } }
    }
}

@Composable
private fun LigneMorceau(vue: Vue, x: Morceau, courant: Boolean, ouvrir: () -> Unit) = Ligne(
    x.titre, listOfNotNull(x.artiste, x.album).joinToString(), ouvrir = ouvrir, debut = { Pochette(vue, x.fichier, 48.dp) },
    fin = {
        if (courant) Icon(Icones.EnLecture, "En lecture", Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.primary)
        else if (x.duree > 0) Discret(duree(x.duree), Modifier.padding(end = 8.dp))
    },
)

/** Ce qui joue, visible depuis tous les écrans. */
@Composable
internal fun MiniLecteur(vue: Vue, modifier: Modifier) {
    val e by vue.lecteur.etat.collectAsState()
    e.erreur?.let { texte -> LaunchedEffect(texte) { vue.message = texte } }
    val x = e.courant ?: return
    Surface(modifier.fillMaxWidth().clickable(onClickLabel = "Ouvrir le lecteur", role = Role.Button) { vue.ouvrir(Ecran.Lecture) }, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            LinearProgressIndicator({ avance(e) }, Modifier.fillMaxWidth().height(2.dp), gapSize = 0.dp, drawStopIndicator = {})
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pochette(vue, x.fichier, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(x.titre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Discret(x.artiste, lignes = 1)
                }
                BoutonIcone(if (e.joue) Icones.Pause else Icones.Lire, if (e.joue) "Pause" else "Lire", action = vue.lecteur::basculer)
                if (e.joue) BoutonIcone(Icones.Suivant, "Suivant", action = vue.lecteur::suivant) else BoutonIcone(Icones.Fermer, "Fermer le lecteur", action = vue.lecteur::fermer)
            }
        }
    }
}

private fun avance(e: EtatLecteur) = if (e.duree <= 0) 0f else (e.position.toFloat() / e.duree).coerceIn(0f, 1f)

@Composable
internal fun EcranLecture(vue: Vue, m: PaddingValues) {
    val e by vue.lecteur.etat.collectAsState()
    val x = e.courant
    Grille(m, colonnes = false) {
        if (x == null) return@Grille item { Vide(Icones.Note, "Rien en lecture", "Choisis un morceau dans l'onglet Écouter.") }
        item("tete") {
            if (LocalLarge.current) Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) { Pochette(vue, x.fichier, 240.dp); Commandes(vue, e, x) }
            else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) { Pochette(vue, x.fichier, 280.dp); Commandes(vue, e, x) }
        }
        val suite = e.file.drop(e.index + 1)
        if (suite.isNotEmpty()) item("suite") { Titre("À suivre") }
        // Un même morceau peut figurer deux fois dans la file.
        items(suite.size, { "f${e.index + 1 + it}" }) { i -> LigneMorceau(vue, suite[i], false) { vue.lecteur.choisir(e.index + 1 + i) } }
    }
}

@Composable
private fun Commandes(vue: Vue, e: EtatLecteur, x: Morceau) = Column(Modifier.fillMaxWidth()) {
    Text(x.titre, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Discret(listOfNotNull(x.artiste, x.album).joinToString(), lignes = 2)
    // Pendant qu'on fait glisser, la lecture ne ramène pas le curseur.
    var vise by remember(x.fichier) { mutableStateOf<Float?>(null) }
    Slider(
        vise ?: avance(e), { vise = it }, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = e.duree > 0,
        onValueChangeFinished = { vise?.let { vue.lecteur.aller((it * e.duree).toLong()) }; vise = null },
    )
    Row {
        Discret(duree(((vise?.let { it * e.duree }?.toLong() ?: e.position) / 1000).toInt()), Modifier.weight(1f))
        Discret(duree((e.duree / 1000).toInt()))
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        BoutonIcone(Icones.Precedent, "Précédent", action = vue.lecteur::precedent)
        FilledIconButton(vue.lecteur::basculer, Modifier.size(64.dp)) { Icon(if (e.joue) Icones.Pause else Icones.Lire, if (e.joue) "Pause" else "Lire", Modifier.size(32.dp)) }
        BoutonIcone(Icones.Suivant, "Suivant", action = vue.lecteur::suivant)
    }
}
