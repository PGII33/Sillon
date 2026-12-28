package sillon.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sillon.*
import java.io.File

private fun Proposition.apres(champ: Champ) = changements.find { it.champ == champ }?.apres
private fun Vue.image(p: Proposition): File? = p.changements.find { it.champ == Champ.POCHETTE }?.let { espace.pochetteProposee(it) }

/** Ce qui attend un avis, par ordre d'effort : réparer, compléter d'un geste, puis regarder un par un. */
@Composable
internal fun EcranVerifier(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val libre = s.travail == null
    val liste = vue.aVerifier(s)
    val (sures, douteuses) = liste.partition { it.prete }
    Grille(m) {
        if (!s.lue && acces && vue.bibliotheque != null) return@Grille
        if (liste.isEmpty() && s.aReparer.isEmpty()) {
            bande {
                Vide(Icones.Fait, "Rien à vérifier", "Un scan cherche les métadonnées manquantes de ta bibliothèque. Il ne modifie aucun fichier.") {
                    AccesOu(vue, acces) { Button(vue::scanner, enabled = libre) { Text("Scanner") } }
                }
            }
            return@Grille
        }
        if (s.aReparer.isNotEmpty()) bande("reparer") {
            Ligne("${s.aReparer.size} ${if (s.aReparer.size == 1) "extension" else "extensions"} à réparer", "À faire avant de compléter ces morceaux", ouvrir = { vue.ouvrir(Ecran.Reparations) },
                debut = { IconeLigne(Icones.Reparer, MaterialTheme.colorScheme.tertiary) }, fin = { Icon(Icones.Suite, null, tint = MaterialTheme.colorScheme.outline) })
        }
        if (sures.isNotEmpty()) bande("sures") {
            Bloc(Modifier.padding(top = 4.dp)) {
                Text(if (sures.size == 1) "1 morceau reconnu" else "${sures.size} morceaux reconnus", style = MaterialTheme.typography.headlineSmall)
                Text(if (sures.size == 1) "Seuls ses champs vides seront remplis." else "Seuls leurs champs vides seront remplis.", Modifier.padding(top = 2.dp, bottom = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(vue::appliquerSures, enabled = libre) { Text("Tout compléter") }
                    if (douteuses.isEmpty()) BoutonSecondaire({ vue.examiner(sures.first()) }) { Text("Vérifier un par un") }
                }
            }
        }
        items(s.remarques, span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Discret(it, Modifier.padding(vertical = 4.dp)) }
        if (douteuses.isNotEmpty()) {
            bande("douteuses") { Titre("À regarder (${douteuses.size})") { BoutonToutAccepter(vue); TextButton({ vue.examiner(douteuses.first()) }) { Text("Commencer") } } }
            items(douteuses, { it.fichier.path }) { LigneProposition(vue, it) }
        }
        if (sures.isNotEmpty()) {
            bande("reconnus") { Titre("Reconnus (${sures.size})") }
            items(sures, { it.fichier.path }) { LigneProposition(vue, it) }
        }
    }
}

@Composable
internal fun BoutonToutAccepter(vue: Vue) {
    val s by vue.etabli.suivi.collectAsState()
    if (vue.aVerifier(s).any { it.applicable }) TextButton({ vue.confirmerTout = true }, enabled = s.travail == null) { Text("Tout accepter") }
}

/** Oui à tout, pour tous les morceaux en attente. */
@Composable
internal fun ToutAccepter(vue: Vue) {
    val s by vue.etabli.suivi.collectAsState()
    val liste = vue.aVerifier(s).filter { it.applicable }
    val corriges = liste.count { p -> p.changements.any { it.correction } }
    AlertDialog(
        onDismissRequest = { vue.confirmerTout = false },
        title = { Text("Tout accepter ?") },
        text = {
            Text(
                "Toutes les informations proposées seront écrites dans ${morceaux(liste.size)}, même les douteuses." +
                    (if (corriges > 0) " ${if (corriges == 1) "1 morceau verra" else "$corriges morceaux verront"} des informations déjà présentes remplacées." else "") +
                    " Annulable pendant 90 jours dans Bibliothèque, Modifications faites.",
            )
        },
        confirmButton = { TextButton(vue::toutAccepter, enabled = liste.isNotEmpty()) { Text("Tout accepter") } },
        dismissButton = { TextButton({ vue.confirmerTout = false }) { Text("Annuler") } },
    )
}

/** [suite] une fois que Sillon peut lire la bibliothèque, sinon ce qui le débloque. */
@Composable
internal fun AccesOu(vue: Vue, acces: Boolean, suite: @Composable () -> Unit) =
    if (!acces) Button(vue.plateforme::demanderAcces) { Text("Autoriser l'accès aux fichiers") }
    else if (vue.bibliotheque == null) Button(vue::choisirDossier) { Text("Choisir le dossier de musique") }
    else suite()

@Composable
private fun LigneProposition(vue: Vue, p: Proposition) {
    val image = remember(p) { vue.image(p) }
    Ligne(
        vue.nom(p.fichier).titre, p.changements.joinToString { it.champ.nom.lowercase() }.replaceFirstChar { it.uppercase() },
        ouvrir = { vue.examiner(p) }, debut = { Pochette(vue, p.fichier, 48.dp, image = image) },
        fin = { if (p.cible != null) Etiquette("À réparer") else if (p.changements.any { it.correction }) Etiquette("Correction") },
    )
}

@Composable
internal fun titreExamen(vue: Vue): String {
    val s by vue.etabli.suivi.collectAsState()
    val liste = vue.aVerifier(s)
    val rang = liste.indexOfFirst { it.fichier == vue.examinee }
    return if (rang < 0) "Vérification" else "${rang + 1} sur ${liste.size}"
}

/** Un morceau à la fois. Répondre passe au suivant. */
@Composable
internal fun EcranExamen(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    val liste = vue.aVerifier(s)
    val examinee = liste.find { it.fichier == vue.examinee }
    // Le dernier vient d'être tranché, ou un travail l'a fait disparaître.
    if (examinee == null) { LaunchedEffect(Unit) { if (vue.ecran == Ecran.Examen) vue.retour() }; return }
    AnimatedContent(
        examinee, contentKey = { it.fichier },
        transitionSpec = {
            (fadeIn(tween(220, 40)) + slideInHorizontally(tween(260)) { it / 12 }) togetherWith fadeOut(tween(90))
        },
    ) { p -> Examen(vue, p, liste, s.travail == null || vue.ecritEnFond, m) }
}

@Composable
private fun Examen(vue: Vue, p: Proposition, liste: List<Proposition>, libre: Boolean, m: PaddingValues) {
    var choisis by remember { mutableStateOf(p.changements.filter(p::coche).toSet()) }
    val rang = liste.indexOfFirst { it.fichier == p.fichier }
    val actif = vue.examinee == p.fichier
    fun montrer(i: Int) { if (i in liste.indices) vue.examinee = liste[i].fichier else if (i >= 0) vue.retour() }
    fun suivant() { if (actif) montrer(rang + 1) }
    val applicable = p.cible == null && libre && choisis.isNotEmpty()
    // Le suivant se cherche avant de trancher : le morceau tranché quitte aussitôt la liste.
    fun trancher(c: List<Changement>) { if (actif) { suivant(); vue.trancher(p, c) } }
    fun appliquer() { if (applicable) trancher(p.changements.filter { it in choisis }) }
    fun ecarter() { if (libre) trancher(emptyList()) }

    val clavier = remember { FocusRequester() }
    LaunchedEffect(Unit) { clavier.requestFocus() }
    val large = LocalFormat.current.large
    Column(
        Modifier.fillMaxSize().focusRequester(clavier).focusable().onKeyEvent {
            // Une touche tenue enfoncée ne doit pas valider toute la liste : on agit quand elle est relâchée.
            if (it.type != KeyEventType.KeyUp || !actif) return@onKeyEvent false
            when (it.key) {
                Key.Enter, Key.NumPadEnter -> appliquer()
                Key.DirectionRight -> suivant()
                Key.DirectionLeft -> montrer(rang - 1)
                Key.Delete -> ecarter()
                Key.Escape -> vue.retour()
                else -> return@onKeyEvent false
            }
            true
        }.padding(top = m.calculateTopPadding()),
    ) {
        val entete = @Composable { modifier: Modifier -> Apercu(vue, p, choisis, modifier) }
        val champs = @Composable { modifier: Modifier, avecEntete: Boolean ->
            LazyColumn(modifier, contentPadding = PaddingValues(start = if (large) 32.dp else marge, end = marge, top = 8.dp, bottom = 8.dp)) {
                if (avecEntete) item { entete(Modifier.fillMaxWidth().padding(bottom = 12.dp)) }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Discret(
                            if (p.cible != null) "Faux .${p.fichier.extension} : répare d'abord son extension."
                            else if (p.sure) "Morceau reconnu" else "Correspondance douteuse : vérifie que c'est le bon morceau.",
                            Modifier.weight(1f),
                        )
                        val tout = choisis.size == p.changements.size
                        TextButton({ choisis = if (tout) emptySet() else p.changements.toSet() }) { Text(if (tout) "Tout décocher" else "Tout cocher") }
                    }
                }
                items(p.changements, { it.champ }) { c -> LigneChangement(vue, c, c in choisis) { choisis = if (it) choisis + c else choisis - c } }
            }
        }
        if (large) Row(Modifier.weight(1f)) {
            entete(Modifier.padding(start = marge, top = 8.dp).width(if (LocalFormat.current.tableau) 272.dp else 200.dp)); champs(Modifier.weight(1f), false)
        } else champs(Modifier.weight(1f), true)

        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            val bas = Modifier.fillMaxWidth().padding(bottom = m.calculateBottomPadding()).padding(horizontal = marge, vertical = 12.dp)
            val principal = @Composable { modifier: Modifier ->
                if (p.cible != null) Button({ vue.retour(); vue.ouvrir(Ecran.Reparations) }, modifier) { Text("Voir les réparations") }
                else Button(::appliquer, modifier, enabled = applicable) { Text("Appliquer") }
            }
            if (large) Row(bas, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Discret(if (LocalFormat.current.tableau) "Entrée : appliquer   → : plus tard   ← : précédent   Suppr : ne rien changer" else "", Modifier.weight(1f))
                TextButton(::ecarter, enabled = libre) { Text("Ne rien changer") }
                BoutonSecondaire(::suivant) { Text("Plus tard") }
                principal(Modifier)
            } else Column(bas) {
                principal(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(::ecarter, Modifier.weight(1f), enabled = libre) { Text("Ne rien changer") }
                    BoutonSecondaire(::suivant, Modifier.weight(1f)) { Text("Plus tard") }
                }
            }
        }
    }
}

/** Le morceau tel qu'il sera avec ce qui est coché : il change à chaque case. */
@Composable
private fun Apercu(vue: Vue, p: Proposition, choisis: Set<Changement>, modifier: Modifier) {
    val large = LocalFormat.current.large
    fun valeur(champ: Champ) = p.changements.find { it.champ == champ }?.let { if (it in choisis) it.apres else it.avant }
    val image = remember(p) { vue.image(p) }
    val proposee = choisis.any { it.champ == Champ.POCHETTE }
    Column(modifier, horizontalAlignment = if (large) Alignment.Start else Alignment.CenterHorizontally) {
        Pochette(vue, p.fichier, if (LocalFormat.current.tableau) 272.dp else 200.dp, image = image.takeIf { proposee }, decrite = if (proposee) "Pochette proposée" else "Pochette actuelle")
        val aligne = if (large) TextAlign.Start else TextAlign.Center
        Text(valeur(Champ.TITRE) ?: vue.nom(p.fichier).titre, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, textAlign = aligne, maxLines = 3, overflow = TextOverflow.Ellipsis)
        listOfNotNull(valeur(Champ.ARTISTE), valeur(Champ.ALBUM), valeur(Champ.ANNEE)).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(", "), textAlign = aligne, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(vue.chemin(p.fichier), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, textAlign = aligne, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** L'avant et l'après sur la même ligne quand la place le permet, l'un sous l'autre sinon. */
@Composable
private fun LigneChangement(vue: Vue, c: Changement, coche: Boolean, changer: (Boolean) -> Unit) {
    val large = LocalFormat.current.tableau
    val valeur = if (c.champ == Champ.PAROLES) c.apres.replace(Regex("""\[[\d:.]+]\s*"""), "").trim() else c.apres
    // La pochette proposée se montre même décochée : il faut la voir pour choisir.
    val apres = @Composable { modifier: Modifier ->
        if (c.champ == Champ.POCHETTE) Box(modifier.padding(top = if (large) 0.dp else 4.dp)) { Pochette(vue, null, 72.dp, image = vue.espace.pochetteProposee(c), decrite = "Pochette proposée") }
        else Text(valeur, modifier, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
    }
    val avant = @Composable { modifier: Modifier ->
        Text(
            c.avant ?: "Vide", modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textDecoration = if (c.avant != null && coche) TextDecoration.LineThrough else null,
        )
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(coche, role = Role.Checkbox, onValueChange = changer).heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(coche, null, Modifier.padding(start = 4.dp, end = 16.dp))
        val nom = @Composable { modifier: Modifier -> Text(c.champ.nom, modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (large) {
            nom(Modifier.width(124.dp))
            avant(Modifier.weight(1f).padding(end = 16.dp))
            apres(Modifier.weight(1f))
        } else Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { nom(Modifier); if (c.correction) Etiquette("Correction") }
            if (c.avant != null) avant(Modifier)
            apres(Modifier)
        }
    }
}
