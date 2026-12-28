package sillon.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sillon.ThemeVoulu

private val Onglet.icone: ImageVector get() = when (this) {
    Onglet.Recolte -> Icones.Recolte
    Onglet.Conseils -> Icones.Conseils
    Onglet.Ecouter -> Icones.Note
    Onglet.Verifier -> Icones.Verifier
    Onglet.Bibliotheque -> Icones.Bibliotheque
}

/** [police] : Roboto. Android l'a déjà, le bureau la fournit. [sombre] : ce que dit le système. */
@Composable
fun App(vue: Vue, police: FontFamily = FontFamily.Default, sombre: Boolean = isSystemInDarkTheme()) = Theme(police, when (vue.reglages.theme) { ThemeVoulu.SYSTEME -> sombre; ThemeVoulu.CLAIR -> false; ThemeVoulu.SOMBRE -> true }) {
    val bulle = remember { SnackbarHostState() }
    vue.message?.let { texte ->
        LaunchedEffect(texte) { bulle.showSnackbar(texte, duration = SnackbarDuration.Long); if (vue.message == texte) vue.message = null }
    }
    vue.erreur?.let { texte ->
        LaunchedEffect(texte) { bulle.showSnackbar(texte, "Fermer", duration = SnackbarDuration.Indefinite); vue.erreur = null }
    }

    val recolte by vue.atelier.suivi.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val devant = LocalWindowInfo.current.isWindowFocused
    // La récolte quotidienne ou la commande ont pu travailler pendant que la fenêtre était derrière,
    // et une récolte peut découvrir que la connexion a expiré.
    LaunchedEffect(devant, recolte.enCours, recolte.sorts.size) { vue.relire(); vue.relireRecoltes() }
    LaunchedEffect(devant, acces, vue.bibliotheque, recolte.enCours) { if (acces) { vue.relireBibliotheque(); vue.relireCatalogue() } }
    if (vue.confirmerTout) ToutAccepter(vue)
    recolte.question?.let { Demande(it, vue.atelier::repondre) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints {
            val format = Format.pour(maxWidth)
            CompositionLocalProvider(LocalFormat provides format) {
                if (!format.large) Ecrans(vue, bulle) else Column {
                    // L'écran de lecture à deux volets a déjà ses commandes.
                    val lecture = !(format.tableau && (vue.ecran == Ecran.Lecture || vue.ecran == Ecran.Paroles)) && vue.lecteur.etat.collectAsState().value.courant != null
                    Row(Modifier.weight(1f).then(if (lecture) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)) {
                        if (format.menu) Menu(vue) else BarreLaterale(vue)
                        Ecrans(vue, bulle)
                    }
                    if (lecture) BarreDeLecture(vue)
                }
            }
        }
    }
}

@Composable
private fun titre(vue: Vue, ecran: Ecran?) = when (ecran) { null -> vue.onglet.titre; Ecran.Examen -> titreExamen(vue); Ecran.Groupe -> titreGroupe(vue); else -> ecran.titre }

@Composable
private fun ActionsDEcran(vue: Vue, ecran: Ecran?, large: Boolean) {
    if (ecran == Ecran.Examen) BoutonToutAccepter(vue)
    if (ecran != null) return
    if (vue.onglet == Onglet.Recolte && vue.connecte) {
        BoutonIcone(Icones.Playlists, "Playlists à vider", action = vue::ouvrirPlaylists)
        BoutonIcone(Icones.Historique, "Historique des retraits", action = vue::ouvrirHistorique)
    }
    if (vue.onglet == Onglet.Conseils) BoutonIcone(Icones.Actualiser, "Actualiser") { vue.chercherConseils(force = true) }
    if (!large) BoutonIcone(Icones.Reglages, "Réglages") { vue.ouvrir(Ecran.Reglages) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Ecrans(vue: Vue, bulle: SnackbarHostState) {
    val format = LocalFormat.current
    val large = format.large
    val zone = if (large) WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End) else WindowInsets.safeDrawing
    val ecran = vue.ecran
    Scaffold(
        topBar = {
            val haut = zone.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            // Sur grand écran, le titre et les actions suivent les bords du contenu.
            if (large) Row(Modifier.windowInsetsPadding(haut).fillMaxWidth().height(72.dp).padding(start = format.marge, end = format.marge - 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ecran != null) Box(Modifier.offset(x = (-12).dp)) { BoutonIcone(Icones.Retour, "Retour", action = vue::retour) }
                Text(titre(vue, ecran), Modifier.weight(1f).semantics { heading() }, style = if (ecran == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ActionsDEcran(vue, ecran, true)
            } else TopAppBar(
                title = { Text(titre(vue, ecran), style = if (ecran == null) MaterialTheme.typography.headlineMedium else LocalTextStyle.current, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (ecran != null) BoutonIcone(Icones.Retour, "Retour", action = vue::retour) },
                actions = { ActionsDEcran(vue, ecran, false) },
                windowInsets = haut,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background, scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            // La vérification a sa propre barre d'actions.
            if (ecran != Ecran.Examen) Column {
                Activite(vue, if (large) Modifier.windowInsetsPadding(zone.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) else Modifier)
                if (!large) {
                    if (ecran != Ecran.Lecture) MiniLecteur(vue, Modifier)
                    BarreDuBas(vue)
                }
            }
        },
        snackbarHost = { SnackbarHost(bulle) },
        contentWindowInsets = zone,
        containerColor = MaterialTheme.colorScheme.background,
    ) { marges ->
        AnimatedContent(
            vue.onglet to ecran,
            transitionSpec = { fadeIn(tween(200, 60)) togetherWith fadeOut(tween(90)) using null },
            // Passer de la suite aux paroles ne change qu'un volet.
            contentKey = { (onglet, ouvert) -> onglet to if (format.tableau && ouvert == Ecran.Paroles) Ecran.Lecture else ouvert },
        ) { (onglet, ouvert) ->
            Box(Modifier.fillMaxSize()) {
                when (ouvert) {
                    Ecran.Reglages -> EcranReglages(vue, marges)
                    Ecran.Playlists -> EcranPlaylists(vue, marges)
                    Ecran.Historique -> EcranHistorique(vue, marges)
                    Ecran.Examen -> EcranExamen(vue, marges)
                    Ecran.Reparations -> EcranReparations(vue, marges)
                    Ecran.Doublons -> EcranDoublons(vue, marges)
                    Ecran.Rangements -> EcranRangements(vue, marges)
                    Ecran.Retouches -> EcranRetouches(vue, marges)
                    Ecran.Exclusions -> EcranExclusions(vue, marges)
                    Ecran.Lecture, Ecran.Paroles -> if (format.tableau) DeuxVolets(vue, marges, ouvert == Ecran.Paroles) else if (ouvert == Ecran.Lecture) EcranLecture(vue, marges) else EcranParoles(vue, marges)
                    Ecran.Album -> EcranAlbum(vue, marges)
                    Ecran.Artiste -> EcranArtiste(vue, marges)
                    Ecran.Groupe -> EcranGroupe(vue, marges)
                    null -> when (onglet) {
                        Onglet.Recolte -> EcranRecolte(vue, marges)
                        Onglet.Conseils -> EcranConseils(vue, marges)
                        Onglet.Ecouter -> EcranEcouter(vue, marges)
                        Onglet.Verifier -> EcranVerifier(vue, marges)
                        Onglet.Bibliotheque -> EcranBibliotheque(vue, marges)
                    }
                }
            }
        }
    }
}

/** Morceaux qui attendent un avis, sur l'onglet concerné. */
@Composable
private fun enAttente(vue: Vue, o: Onglet): Int { val s by vue.etabli.suivi.collectAsState(); return if (o == Onglet.Verifier) vue.aVerifier(s).size else 0 }

@Composable
private fun Compteur(n: Int) = Badge(Modifier.semantics { contentDescription = "$n en attente" }) { Text(if (n > 999) "999+" else "$n") }

@Composable
private fun IconeOnglet(vue: Vue, o: Onglet) {
    val n = enAttente(vue, o)
    if (n == 0) Icon(o.icone, null) else BadgedBox({ Compteur(n) }) { Icon(o.icone, null) }
}

@Composable
private fun BarreDuBas(vue: Vue) = NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
    Onglet.entries.forEach { o ->
        NavigationBarItem(o == vue.onglet, { vue.aller(o) }, { IconeOnglet(vue, o) }, label = { Text(o.titre, maxLines = 1, overflow = TextOverflow.Ellipsis) })
    }
}

@Composable
private fun BarreLaterale(vue: Vue) = NavigationRail(Modifier.fillMaxHeight().width(Format.RAIL), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
    val reglages = vue.ecran == Ecran.Reglages
    // Une fenêtre basse n'a pas la place de tous les noms : les entrées défilent, les réglages restent.
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        Onglet.entries.forEach { o -> NavigationRailItem(o == vue.onglet && !reglages, { vue.aller(o) }, { IconeOnglet(vue, o) }, label = { Text(o.titre, maxLines = 1, softWrap = false) }) }
    }
    NavigationRailItem(reglages, { vue.ouvrir(Ecran.Reglages) }, { Icon(Icones.Reglages, null) }, Modifier.padding(vertical = 8.dp), label = { Text("Réglages") })
}

/** La barre latérale, avec la place d'écrire. */
@Composable
private fun Menu(vue: Vue) = Surface(Modifier.fillMaxHeight().width(Format.MENU), color = MaterialTheme.colorScheme.surfaceContainer) {
    val reglages = vue.ecran == Ecran.Reglages
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)).padding(12.dp)) {
        Text("Sillon", Modifier.padding(start = 12.dp, top = 8.dp, bottom = 20.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
            Onglet.entries.forEach { o -> EntreeDeMenu(o.icone, o.titre, o == vue.onglet && !reglages, enAttente(vue, o)) { vue.aller(o) } }
        }
        EntreeDeMenu(Icones.Reglages, "Réglages", reglages, 0) { vue.ouvrir(Ecran.Reglages) }
    }
}

@Composable
private fun EntreeDeMenu(icone: ImageVector, nom: String, actif: Boolean, compte: Int, aller: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(if (actif) c.secondaryContainer else Color.Transparent).selectable(actif, role = Role.Tab, onClick = aller).padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val encre = if (actif) c.onSecondaryContainer else c.onSurfaceVariant
        Icon(icone, null, tint = encre)
        Text(nom, Modifier.weight(1f), color = encre, style = MaterialTheme.typography.titleSmall)
        if (compte > 0) Compteur(compte)
    }
}

/** Ce qui tourne, visible depuis tous les écrans, juste au-dessus de la navigation. */
@Composable
private fun Activite(vue: Vue, modifier: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    val r by vue.atelier.suivi.collectAsState()
    val c by vue.conseiller.suivi.collectAsState()
    Column(modifier) {
        s.travail?.let { travail ->
            val total = s.total?.takeIf { it > 0 }
            Tache(if (total == null) travail else "$travail : ${s.fait} sur $total", total?.let { s.fait.toFloat() / it }, "Arrêter", vue.etabli::arreter)
        }
        if (c.enCours.isNotEmpty()) Tache(c.etape ?: "Téléchargement : ${c.fait} sur ${c.total}", if (c.etape == null && c.total > 0) c.fait.toFloat() / c.total else null, "Arrêter", vue.conseiller::arreter)
        vue.occupation?.let { Tache(it, null, "Annuler", vue::abandonner) }
        // Sur l'onglet Récolte, le bloc de tête la montre déjà.
        if (r.enCours && (vue.onglet != Onglet.Recolte || vue.ecran != null)) {
            val total = r.total?.takeIf { it > 0 && r.etape == null }
            Tache("Récolte : " + (r.etape?.replaceFirstChar { it.lowercase() } ?: "${r.sorts.size} sur ${r.total}"), total?.let { r.sorts.size.toFloat() / it }, "Arrêter", vue.atelier::arreter)
        }
        vue.plateforme.misesAJour?.let { m ->
            val maj by m.suivi.collectAsState()
            // Une mise à jour ferme l'appli : elle ne se propose que si rien n'est en cours.
            if (maj.prete && vue.majPlusTard != maj.nouvelle && !r.enCours && s.travail == null && c.enCours.isEmpty() && vue.occupation == null && vue.ecran != Ecran.Reglages) Bandeau(maj.erreur ?: "Sillon ${maj.nouvelle} est prêt") {
                TextButton({ vue.majPlusTard = maj.nouvelle }) { Text("Plus tard") }
                TextButton(vue::installerMaj) { Text("Installer") }
            }
        }
    }
}

@Composable
private fun Bandeau(texte: String, avance: (@Composable () -> Unit)? = null, boutons: @Composable RowScope.() -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column {
        avance?.invoke()
        Row(Modifier.padding(start = marge, end = marge - 8.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(texte, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            boutons()
        }
    }
}

@Composable
private fun Tache(texte: String, avance: Float?, bouton: String, action: () -> Unit) =
    Bandeau(texte, { if (avance == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ avance }, Modifier.fillMaxWidth(), drawStopIndicator = {}) }) { TextButton(action) { Text(bouton) } }
