package sillon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sillon.*

private val Classement?.titre: String get() = when (this) { null -> "Morceaux"; Classement.ARTISTE -> "Artistes"; Classement.ALBUM -> "Albums"; Classement.GENRE -> "Genres" }

@Composable
internal fun EcranEcouter(vue: Vue, m: PaddingValues) {
    val s by vue.catalogue.suivi.collectAsState()
    val lecture by vue.lecteur.etat.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val par = vue.classement
    val liste = remember(s.morceaux, vue.recherche) { s.morceaux.chercher(vue.recherche) }
    val groupes = remember(s.morceaux, vue.recherche, par) { par?.let { s.morceaux.grouper(it).chercherGroupes(vue.recherche) } }
    Grille(m) {
        if (!acces || vue.bibliotheque == null) return@Grille bande { Vide(Icones.Note, "Aucune musique à écouter", "Tes morceaux apparaîtront ici.") { AccesOu(vue, acces) {} } }
        if (!s.lu) return@Grille
        if (s.morceaux.isEmpty()) return@Grille bande { Vide(Icones.Note, "Aucun morceau", "Récolte une playlist, ou choisis un autre dossier de musique dans les réglages.") }
        bande("recherche") {
            ChampRecherche(vue.recherche, when (par) { null -> "Titre, artiste ou album"; Classement.ARTISTE -> "Artiste"; Classement.ALBUM -> "Album ou artiste"; Classement.GENRE -> "Genre" }) { vue.recherche = it }
        }
        bande("classements") {
            LazyRow(Modifier.padding(top = 8.dp).deborder(marge), contentPadding = PaddingValues(horizontal = marge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(null) + Classement.entries) { c -> FilterChip(c == par, { if (c != par) { vue.classement = c; vue.recherche = "" } }, { Text(c.titre) }) }
            }
        }
        val etiquettes = if (s.aLire > 0) ", lecture des étiquettes" else ""
        if (par != null && groupes != null) {
            val n = groupes.size
            bande("combien") { Discret(when (par) { Classement.ARTISTE -> compter(n, "artiste"); Classement.ALBUM -> compter(n, "album"); Classement.GENRE -> compter(n, "genre") } + etiquettes, Modifier.padding(top = 12.dp, bottom = 4.dp)) }
            items(groupes, { "$par ${it.cle}" }) { g ->
                Ligne(
                    g.nom, listOfNotNull(g.artiste, morceaux(g.morceaux.size)).joinToString(), ouvrir = { vue.ouvrirGroupe(par, g) }, debut = { Pochette(vue, g.morceaux.first().fichier, 48.dp) },
                    fin = { Icon(Icones.Suite, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.outline) },
                )
            }
            return@Grille
        }
        bande("tout") {
            Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Discret(morceaux(liste.size) + etiquettes, Modifier.weight(1f))
                if (liste.isNotEmpty()) Button({ vue.ecouter(liste.shuffled(), 0) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) { Aleatoire() }
                else Button({ vue.aller(Onglet.Conseils); vue.chercherMusique(vue.recherche) }) { Text("Chercher à télécharger") }
            }
        }
        itemsIndexed(liste, { _, it -> it.fichier.path }) { i, x -> LigneMorceau(vue, x, x.fichier == lecture.courant?.fichier) { vue.ecouter(liste, i) } }
    }
}

@Composable
internal fun ChampRecherche(texte: String, invite: String, valider: (() -> Unit)? = null, ecrire: (String) -> Unit) = OutlinedTextField(
    texte, ecrire, Modifier.fillMaxWidth(), placeholder = { Text(invite, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, shape = CircleShape,
    leadingIcon = { Icon(Icones.Scanner, null) }, trailingIcon = if (texte.isEmpty()) null else { { BoutonIcone(Icones.Fermer, "Effacer") { ecrire("") } } },
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = LocalSoftwareKeyboardController.current.let { clavier -> KeyboardActions(onSearch = { clavier?.hide(); valider?.invoke() }) },
)

private fun List<Groupe>.chercherGroupes(texte: String) = trouver(texte) { it.texte }

@Composable
private fun RowScope.Aleatoire() { Icon(Icones.Melanger, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Aléatoire") }

@Composable
internal fun titreGroupe(vue: Vue) = when (vue.groupe?.first) { Classement.ALBUM -> "Album"; Classement.GENRE -> "Genre"; else -> "Artiste" }

/** Un artiste, un album ou un genre. */
@Composable
internal fun EcranGroupe(vue: Vue, m: PaddingValues) {
    val s by vue.catalogue.suivi.collectAsState()
    val lecture by vue.lecteur.etat.collectAsState()
    val groupe = remember(s.morceaux, vue.groupe) { vue.groupe?.let { (par, cle) -> s.morceaux.grouper(par).find { it.cle == cle } } }
    Grille(m) {
        if (groupe == null) return@Grille bande { Vide(Icones.Note, "Plus rien ici", "Ces morceaux ont quitté la bibliothèque, ou changé d'étiquettes.") }
        val liste = groupe.morceaux
        bande("tete") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Pochette(vue, liste.first().fichier, if (LocalLarge.current) 160.dp else 120.dp)
                Column(Modifier.weight(1f)) {
                    Text(groupe.nom, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    groupe.artiste?.let { Discret(it, lignes = 2) }
                    Discret("${morceaux(liste.size)}, ${dureeEnMots(liste.sumOf { it.duree })}")
                }
            }
        }
        bande("actions") {
            FlowRow(Modifier.padding(top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vue.ecouter(liste, 0) }) { Text("Écouter") }
                BoutonSecondaire({ vue.ecouter(liste.shuffled(), 0) }) { Aleatoire() }
            }
        }
        itemsIndexed(liste, { _, it -> it.fichier.path }) { i, x -> LigneMorceau(vue, x, x.fichier == lecture.courant?.fichier) { vue.ecouter(liste, i) } }
    }
}

private fun dureeEnMots(secondes: Int) = ((secondes + 30) / 60).let { m -> if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}" }

/** Celle du morceau, ou celle du web s'il n'est là que pour un essai. */
@Composable
private fun Pochette(vue: Vue, x: Morceau, taille: androidx.compose.ui.unit.Dp) =
    Pochette(vue, x.fichier, taille, adresse = x.conseil?.let { c -> if (taille > 64.dp) c.album?.pochette ?: c.image else c.image })

@Composable
private fun LigneMorceau(vue: Vue, x: Morceau, courant: Boolean, ouvrir: () -> Unit) = Ligne(
    x.titre, listOfNotNull(x.artiste, x.album).joinToString(), ouvrir = ouvrir, debut = { Pochette(vue, x, 48.dp) },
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
                Pochette(vue, x, 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(x.titre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Discret(x.artiste, lignes = 1)
                }
                Box(contentAlignment = Alignment.Center) {
                    if (e.charge && e.joue) CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 3.dp)
                    BoutonIcone(if (e.joue) Icones.Pause else Icones.Lire, if (e.joue) "Pause" else "Lire", action = vue::basculer)
                }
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
            if (LocalLarge.current) Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) { Pochette(vue, x, 240.dp); Commandes(vue, e, x) }
            else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) { Pochette(vue, x, 280.dp); Commandes(vue, e, x) }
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
        Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
            FilledIconButton(vue::basculer, Modifier.size(64.dp)) { Icon(if (e.joue) Icones.Pause else Icones.Lire, if (e.joue) "Pause" else "Lire", Modifier.size(32.dp)) }
            // Autour du bouton : on peut toujours mettre en pause.
            if (e.charge && e.joue) CircularProgressIndicator(Modifier.size(76.dp), strokeWidth = 3.dp)
        }
        BoutonIcone(Icones.Suivant, "Suivant", action = vue.lecteur::suivant)
    }
    val paroles by produceState<Paroles?>(null, x.fichier) { value = null; value = vue.paroles(x) }
    if (paroles != null) Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.Center) {
        BoutonSecondaire({ vue.ouvrir(Ecran.Paroles) }) { Icon(Icones.Paroles, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Paroles") }
    }
    x.conseil?.let { c ->
        val s by vue.conseiller.suivi.collectAsState()
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Sort(s, c, s.acquis[c.cle]) { Button({ vue.obtenir(listOf(c)) }) { Text("Télécharger") } }
        }
        s.echecs[c.cle]?.let { Text(it, Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
}
