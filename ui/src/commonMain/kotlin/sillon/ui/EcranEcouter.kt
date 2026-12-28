package sillon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import sillon.*

private val Classement?.titre: String get() = when (this) { null -> "Morceaux"; Classement.ARTISTE -> "Artistes"; Classement.ALBUM -> "Albums"; Classement.GENRE -> "Genres" }

@Composable
internal fun EcranEcouter(vue: Vue, m: PaddingValues) {
    val s by vue.catalogue.suivi.collectAsState()
    val lecture by vue.lecteur.etat.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val format = LocalFormat.current
    val par = vue.classement
    val liste = remember(s.morceaux, vue.recherche) { s.morceaux.chercher(vue.recherche) }
    val groupes = remember(s.morceaux, vue.recherche, par) { par?.let { s.morceaux.grouper(it).chercherGroupes(vue.recherche) } }
    Grille(m, if (par != null) Colonnes.POCHETTES else Colonnes.TABLEAU) {
        if (!acces || vue.bibliotheque == null) return@Grille bande { Vide(Icones.Note, "Aucune musique à écouter", "Tes morceaux apparaîtront ici.") { AccesOu(vue, acces) {} } }
        if (!s.lu) return@Grille
        if (s.morceaux.isEmpty()) return@Grille bande { Vide(Icones.Note, "Aucun morceau", "Récolte une playlist, ou choisis un autre dossier de musique dans les réglages.") }
        bande("tete") {
            Tete({ ChampRecherche(vue, vue.recherche, when (par) { null -> "Titre, artiste ou album"; Classement.ARTISTE -> "Artiste"; Classement.ALBUM -> "Album ou artiste"; Classement.GENRE -> "Genre" }, it) { t -> vue.recherche = t } }) { place ->
                Puces(listOf(null) + Classement.entries, par, { it.titre }, place) { if (it != par) { vue.classement = it; vue.recherche = "" } }
            }
        }
        val etiquettes = if (s.aLire > 0) ", lecture des étiquettes" else ""
        if (par != null && groupes != null) {
            val n = groupes.size
            bande("combien") { Discret(when (par) { Classement.ARTISTE -> compter(n, "artiste"); Classement.ALBUM -> compter(n, "album"); Classement.GENRE -> compter(n, "genre") } + etiquettes, Modifier.padding(top = 12.dp, bottom = if (format.large) 12.dp else 4.dp)) }
            items(groupes, { "$par ${it.cle}" }) { g ->
                val ouvrir = { vue.ouvrirGroupe(par, g) }
                if (format.large) Vignette(g.nom, g.artiste ?: morceaux(g.morceaux.size), format.vignette, ouvrir) { Pochette(vue, g.morceaux.first().fichier, it) }
                else Ligne(
                    g.nom, listOfNotNull(g.artiste, morceaux(g.morceaux.size)).joinToString(), ouvrir = ouvrir, debut = { Pochette(vue, g.morceaux.first().fichier, 48.dp) },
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
        lignesDeMorceaux(vue, liste, lecture.courant, format)
    }
}

/** Un tableau quand la place le permet. Toucher un morceau joue la liste à partir de lui. */
private fun LazyGridScope.lignesDeMorceaux(vue: Vue, liste: List<Morceau>, courant: Morceau?, format: Format, album: Boolean = true) {
    if (format.tableau && liste.isNotEmpty()) bande("colonnes") {
        NomsDeColonnes { Discret("Titre", Modifier.padding(start = 60.dp).weight(5f)); Discret("Artiste", Modifier.weight(4f)); if (album) Discret("Album", Modifier.weight(4f)); Discret("Durée", Modifier.width(56.dp)) }
    }
    itemsIndexed(liste, { _, x -> x.fichier.path }) { i, x ->
        val joue = x.fichier == courant?.fichier
        val ouvrir = { vue.ecouter(liste, i) }
        if (!format.tableau) LigneMorceau(vue, x, joue, ouvrir)
        else LigneDeTableau(ouvrir) {
            Row(Modifier.weight(5f), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Pochette(vue, x, 44.dp)
                Text(x.titre, color = if (joue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Discret(x.artiste, Modifier.weight(4f), lignes = 1)
            if (album) Discret(x.album ?: "", Modifier.weight(4f), lignes = 1)
            Box(Modifier.width(56.dp)) { if (joue) Icon(Icones.EnLecture, "En lecture", tint = MaterialTheme.colorScheme.primary) else if (x.duree > 0) Discret(duree(x.duree)) }
        }
    }
}

/** Ctrl+F y mène. Tant qu'il a la main, les raccourcis d'une seule touche écrivent dedans. */
@Composable
internal fun ChampRecherche(vue: Vue, texte: String, invite: String, modifier: Modifier = Modifier, valider: (() -> Unit)? = null, ecrire: (String) -> Unit) {
    val main = remember { FocusRequester() }
    LaunchedEffect(vue.viserRecherche) { if (vue.viserRecherche) { main.requestFocus(); vue.viserRecherche = false } }
    DisposableEffect(Unit) { onDispose { vue.ecrit = false } }
    OutlinedTextField(
        texte, ecrire, modifier.focusRequester(main).onFocusChanged { vue.ecrit = it.isFocused }, placeholder = { Text(invite, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(Icones.Scanner, null) }, trailingIcon = if (texte.isEmpty()) null else { { BoutonIcone(Icones.Fermer, "Effacer") { ecrire("") } } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = LocalSoftwareKeyboardController.current.let { clavier -> KeyboardActions(onSearch = { clavier?.hide(); valider?.invoke() }) },
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
    )
}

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
    val format = LocalFormat.current
    val par = vue.groupe?.first
    val groupe = remember(s.morceaux, vue.groupe) { vue.groupe?.let { (par, cle) -> s.morceaux.grouper(par).find { it.cle == cle } } }
    Grille(m, Colonnes.TABLEAU) {
        if (groupe == null) return@Grille bande { Vide(Icones.Note, "Plus rien ici", "Ces morceaux ont quitté la bibliothèque, ou changé d'étiquettes.") }
        val liste = groupe.morceaux
        bande("tete") {
            TeteDePage(groupe.nom, listOfNotNull(groupe.artiste, "${morceaux(liste.size)}, ${dureeEnMots(liste.sumOf { it.duree })}"), { Pochette(vue, liste.first().fichier, it) }) {
                Button({ vue.ecouter(liste, 0) }) { Text("Écouter") }
                BoutonSecondaire({ vue.ecouter(liste.shuffled(), 0) }) { Aleatoire() }
                if (par == Classement.ARTISTE) BoutonSecondaire({ vue.ouvrirArtiste(groupe.nom) }) { Text("Voir ce qui manque") }
            }
        }
        lignesDeMorceaux(vue, liste, lecture.courant, format, album = par != Classement.ALBUM)
    }
}

private fun dureeEnMots(secondes: Int) = ((secondes + 30) / 60).let { m -> if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}" }

/** Celle du morceau, ou celle du web s'il n'est là que pour un essai. */
@Composable
private fun Pochette(vue: Vue, x: Morceau, taille: Dp) =
    Pochette(vue, x.fichier, taille, adresse = x.conseil?.let { c -> if (taille > 64.dp) c.album?.pochette ?: c.image else c.image })

@Composable
private fun LigneMorceau(vue: Vue, x: Morceau, courant: Boolean, ouvrir: () -> Unit) = Ligne(
    x.titre, listOfNotNull(x.artiste, x.album).joinToString(), ouvrir = ouvrir, debut = { Pochette(vue, x, 48.dp) },
    fin = {
        if (courant) Icon(Icones.EnLecture, "En lecture", Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.primary)
        else if (x.duree > 0) Discret(duree(x.duree), Modifier.padding(end = 8.dp))
    },
)

// ---- Lecture

@Composable
private fun BoutonLecture(vue: Vue, e: EtatLecteur, taille: Dp) = Box(Modifier.size(taille + 12.dp), contentAlignment = Alignment.Center) {
    FilledIconButton(vue::basculer, Modifier.size(taille)) { Icon(if (e.joue) Icones.Pause else Icones.Lire, if (e.joue) "Pause" else "Lire", Modifier.size(taille / 2)) }
    // Autour du bouton : on peut toujours mettre en pause.
    if (e.charge && e.joue) CircularProgressIndicator(Modifier.size(taille + 12.dp), strokeWidth = 3.dp)
}

/** Où en est le morceau. Le faire glisser y va. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Curseur(vue: Vue, e: EtatLecteur, enLigne: Boolean, modifier: Modifier = Modifier) {
    // Pendant qu'on fait glisser, la lecture ne ramène pas le curseur.
    var vise by remember(e.courant?.fichier) { mutableStateOf<Float?>(null) }
    val position = duree(((vise?.let { it * e.duree }?.toLong() ?: e.position) / 1000).toInt())
    val total = duree((e.duree / 1000).toInt())
    val etat = remember { SliderState(avance(e)) }
    val montree = vise ?: avance(e)
    SideEffect { etat.value = montree }
    val barre = @Composable { place: Modifier ->
        Slider(
            etat, { vise = it }, place.height(28.dp).semantics { contentDescription = "Position" }, enabled = e.duree > 0,
            onValueChangeFinished = { vise?.let { vue.lecteur.aller((it * e.duree).toLong()) }; vise = null },
            thumb = { Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) },
            track = { SliderDefaults.Track(it, Modifier.height(4.dp), drawStopIndicator = null, thumbTrackGapSize = 0.dp) },
        )
    }
    if (enLigne) Row(modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Discret(position); barre(Modifier.weight(1f)); Discret(total) }
    else Column(modifier) { barre(Modifier.fillMaxWidth()); Row { Discret(position, Modifier.weight(1f)); Discret(total) } }
}

/** Ce qui joue, visible depuis tous les écrans d'un téléphone. */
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

/** Sur grand écran : ce qui joue, ses commandes et sa position, sous toute la fenêtre. */
@Composable
internal fun BarreDeLecture(vue: Vue) {
    val e by vue.lecteur.etat.collectAsState()
    e.erreur?.let { texte -> LaunchedEffect(texte) { vue.message = texte } }
    val x = e.courant ?: return
    val s by vue.conseiller.suivi.collectAsState()
    val etroit = !LocalFormat.current.tableau
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).height(84.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Ouvrir le lecteur", role = Role.Button) { vue.ouvrir(Ecran.Lecture) }.padding(4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Pochette(vue, x, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(x.titre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Discret(x.artiste, lignes = 1)
                }
            }
            Column(Modifier.weight(if (etroit) 1.2f else 1.5f).widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BoutonIcone(Icones.Precedent, "Précédent", action = vue.lecteur::precedent)
                    BoutonLecture(vue, e, 38.dp)
                    BoutonIcone(Icones.Suivant, "Suivant", action = vue.lecteur::suivant)
                }
                Curseur(vue, e, enLigne = true)
            }
            Row(if (etroit) Modifier else Modifier.weight(1f), Arrangement.End, Alignment.CenterVertically) {
                x.conseil?.let { c -> Sort(s, c, s.acquis[c.cle]) { BoutonIcone(Icones.Recolte, "Télécharger", MaterialTheme.colorScheme.primary) { vue.obtenir(listOf(c)) } } }
                BoutonIcone(Icones.Paroles, "Paroles") { vue.ouvrir(Ecran.Paroles) }
                if (!etroit) BoutonIcone(Icones.File, "À suivre") { vue.ouvrir(Ecran.Lecture) }
                BoutonIcone(Icones.Fermer, "Fermer le lecteur", action = vue.lecteur::fermer)
            }
        }
    }
}

private fun avance(e: EtatLecteur) = if (e.duree <= 0) 0f else (e.position.toFloat() / e.duree).coerceIn(0f, 1f)

private fun LazyGridScope.suite(vue: Vue, e: EtatLecteur) {
    val suite = e.file.drop(e.index + 1)
    // Un même morceau peut figurer deux fois dans la file.
    items(suite.size, { "f${e.index + 1 + it}" }) { i -> LigneMorceau(vue, suite[i], false) { vue.lecteur.choisir(e.index + 1 + i) } }
}

@Composable
internal fun EcranLecture(vue: Vue, m: PaddingValues) {
    val e by vue.lecteur.etat.collectAsState()
    val x = e.courant
    Grille(m, Colonnes.UNE) {
        if (x == null) return@Grille item { Vide(Icones.Note, "Rien en lecture", "Choisis un morceau dans l'onglet Écouter.") }
        item("tete") {
            if (LocalFormat.current.large) Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) { Pochette(vue, x, 240.dp); Commandes(vue, e, x) }
            else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) { Pochette(vue, x, 280.dp); Commandes(vue, e, x) }
        }
        if (e.index < e.file.lastIndex) item("suite") { Titre("À suivre") }
        suite(vue, e)
    }
}

/** Sur grand écran : le morceau et ses commandes d'un côté, la suite ou les paroles de l'autre. */
@Composable
internal fun DeuxVolets(vue: Vue, m: PaddingValues, paroles: Boolean) {
    val e by vue.lecteur.etat.collectAsState()
    val x = e.courant ?: return Grille(m, Colonnes.UNE) { item { Vide(Icones.Note, "Rien en lecture", "Choisis un morceau dans l'onglet Écouter.") } }
    val format = LocalFormat.current
    val ecart = 48.dp
    val gauche = ((format.contenu - format.marge * 2 - ecart) * 0.42f).coerceAtMost(440.dp)
    Row(Modifier.fillMaxSize().padding(top = m.calculateTopPadding(), bottom = m.calculateBottomPadding()).padding(start = format.marge)) {
        BoxWithConstraints(Modifier.width(gauche).fillMaxHeight()) {
            // Dans une fenêtre basse, la pochette cède la place aux commandes.
            val pochette = minOf(maxWidth, (maxHeight - 260.dp).coerceAtLeast(96.dp))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) { Pochette(vue, x, pochette); Commandes(vue, e, x, lienParoles = false) }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Puces(listOf(false, true), paroles, { if (it) "Paroles" else "À suivre" }, Modifier.padding(start = ecart, bottom = 8.dp)) { vue.remplacer(if (it) Ecran.Paroles else Ecran.Lecture) }
            // Ce volet a ses propres bords : à gauche l'écart entre les deux, à droite la marge de la fenêtre.
            val volet = Format(format.contenu - format.marge - gauche, large = true, menu = false)
            CompositionLocalProvider(LocalFormat provides volet) {
                Box(Modifier.padding(start = ecart - volet.marge)) {
                    if (paroles) EcranParoles(vue, PaddingValues())
                    else Grille(PaddingValues(), Colonnes.UNE) { if (e.index < e.file.lastIndex) suite(vue, e) else item { Vide(Icones.File, "Rien à suivre", "Ce morceau est le dernier.") } }
                }
            }
        }
    }
}

@Composable
private fun Commandes(vue: Vue, e: EtatLecteur, x: Morceau, lienParoles: Boolean = true) = Column(Modifier.fillMaxWidth()) {
    Text(x.titre, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Discret(listOfNotNull(x.artiste, x.album).joinToString(), lignes = 2)
    Curseur(vue, e, enLigne = false, Modifier.fillMaxWidth().padding(top = 12.dp))
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        BoutonIcone(Icones.Precedent, "Précédent", action = vue.lecteur::precedent)
        BoutonLecture(vue, e, 64.dp)
        BoutonIcone(Icones.Suivant, "Suivant", action = vue.lecteur::suivant)
    }
    if (lienParoles) {
        val paroles by produceState<Paroles?>(null, x.fichier) { value = null; value = vue.paroles(x) }
        if (paroles != null) Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.Center) {
            BoutonSecondaire({ vue.ouvrir(Ecran.Paroles) }) { Icon(Icones.Paroles, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Paroles") }
        }
    }
    x.conseil?.let { c ->
        val s by vue.conseiller.suivi.collectAsState()
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Sort(s, c, s.acquis[c.cle]) { Button({ vue.obtenir(listOf(c)) }) { Text("Télécharger") } }
        }
        s.echecs[c.cle]?.let { Text(it, Modifier.fillMaxWidth().padding(top = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
}
