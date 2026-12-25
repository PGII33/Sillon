package sillon.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sillon.*
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun morceaux(n: Int) = if (n < 2) "$n morceau" else "$n morceaux"
private fun Vue.chemin(f: File) = (bibliotheque?.let { f.relativeToOrSelf(it) } ?: f).path

@Composable
private fun Discret(texte: String, modifier: Modifier = Modifier, lignes: Int = Int.MAX_VALUE) =
    Text(texte, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = lignes, overflow = TextOverflow.Ellipsis)

@Composable
internal fun EcranBibliotheque(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    LaunchedEffect(acces, vue.bibliotheque) { if (acces) vue.relireBibliotheque() }
    val libre = s.travail == null

    LazyColumn(cadre, contentPadding = marges(m)) {
        item {
            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (s.connus == 0) "Complète les métadonnées de ta musique" else "${morceaux(s.connus)} dans la bibliothèque", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (s.connus == 0) "Le scan cherche titre, artiste, album, année, pochette et paroles. Il ne modifie aucun fichier : tu valides ensuite."
                    else if (s.nonReconnus > 0) "${s.nonReconnus} non reconnus. Un nouveau scan ne lit que les fichiers ajoutés ou modifiés."
                    else "Un nouveau scan ne lit que les fichiers ajoutés ou modifiés.",
                )
                if (!acces) Button(vue.plateforme::demanderAcces) { Text("Autoriser l'accès aux fichiers") }
                else if (vue.bibliotheque == null) Button(vue::choisirDossier) { Text("Choisir le dossier de musique") }
                else Button(vue::scanner, enabled = libre) { Text("Scanner") }
            }
        }
        if (acces && vue.bibliotheque != null) item {
            if (s.aReparer.isNotEmpty()) Entree("Extensions à réparer", "${morceaux(s.aReparer.size)}, à faire avant de compléter leurs métadonnées") { vue.ecran = Ecran.Reparations }
            if (s.propositions.isNotEmpty()) Entree("Métadonnées proposées", listOf(s.pretes.size to "sûres", s.propositions.size - s.pretes.size to "à vérifier").filter { it.first > 0 }.joinToString { "${it.first} ${it.second}" }) { vue.ecran = Ecran.Propositions }
            if (s.doublons.isNotEmpty()) Entree("Doublons", if (s.doublons.size == 1) "1 morceau en plusieurs exemplaires" else "${s.doublons.size} morceaux en plusieurs exemplaires") { vue.ecran = Ecran.Doublons }
            if (s.connus > 0) Entree("Rangement", "Renommer et déplacer en Artiste/Album/01 Titre") { vue.ecran = Ecran.Rangements }
            if (s.retouches.isNotEmpty()) Entree("Modifications faites", "${s.retouches.size}, annulables pendant 90 jours") { vue.ecran = Ecran.Retouches }
            Entree("Dossiers ignorés", vue.exclusions.joinToString().ifEmpty { "Aucun" }) { vue.ouvrirExclusions() }
        }
        remarques(s)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.remarques(s: SuiviBibliotheque) {
    items(s.remarques) { Discret(it, Modifier.padding(vertical = 4.dp)) }
}

@Composable
private fun Entree(titre: String, detail: String, ouvrir: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = ouvrir).padding(vertical = 12.dp)) {
        Text(titre, style = MaterialTheme.typography.titleMedium)
        Discret(detail)
    }
}

@Composable
internal fun EcranPropositions(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    val rang = s.propositions.indexOfFirst { it.fichier == vue.examinee }
    if (rang >= 0) return key(vue.examinee) { Examen(vue, s, rang, m, cadre) }
    LazyColumn(cadre, contentPadding = marges(m)) {
        if (s.propositions.isEmpty()) item { Text("Il ne reste rien à vérifier.") }
        if (s.pretes.isNotEmpty()) item {
            Button(vue::appliquerSures, enabled = s.travail == null) { Text("Compléter les ${s.pretes.size} sûres") }
            Discret("Seuls les champs vides sont remplis. Les corrections attendent ton avis.", Modifier.padding(top = 4.dp, bottom = 12.dp))
        }
        remarques(s)
        items(s.propositions, { it.fichier.path }) { p ->
            Entree(vue.chemin(p.fichier), (if (p.prete) "Sûre : " else if (p.sure && p.cible != null) "À réparer d'abord : " else "À vérifier : ") + p.changements.joinToString { it.champ.nom.lowercase() }) { vue.examinee = p.fichier }
        }
    }
}

/** L'avant et l'après d'un morceau, puis le suivant. */
@Composable
private fun Examen(vue: Vue, s: SuiviBibliotheque, rang: Int, m: PaddingValues, cadre: Modifier) {
    val p = s.propositions[rang]
    var choisis by remember { mutableStateOf(p.changements.filter(p::coche).toSet()) }
    val libre = s.travail == null
    fun suivant() { vue.examinee = s.propositions.getOrNull(rang + 1)?.fichier }
    LazyColumn(cadre, contentPadding = marges(m)) {
        item {
            Discret("${rang + 1} sur ${s.propositions.size}")
            Text(vue.chemin(p.fichier), style = MaterialTheme.typography.titleMedium)
            Text(
                if (p.sure) "Morceau reconnu. Les corrections de champs déjà remplis ne sont jamais cochées d'avance."
                else "Correspondance douteuse : vérifie que c'est le bon morceau.",
                Modifier.padding(vertical = 8.dp),
            )
            TextButton(
                { choisis = if (choisis.size == p.changements.size) emptySet() else p.changements.toSet() }, contentPadding = PaddingValues(0.dp),
            ) { Text(if (choisis.size == p.changements.size) "Tout décocher" else "Tout cocher") }
        }
        items(p.changements, { it.champ }) { c ->
            Row(
                Modifier.fillMaxWidth().toggleable(c in choisis, role = Role.Checkbox) { choisis = if (it) choisis + c else choisis - c }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(c in choisis, null)
                Column(Modifier.padding(start = 16.dp).weight(1f)) {
                    Discret(c.champ.nom)
                    c.avant?.let { Discret("Avant : $it", lignes = 2) }
                    if (c.champ == Champ.POCHETTE) Pochette(vue, c) else Text(c.apres, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item {
            if (p.cible != null) {
                Text("Ce fichier n'est pas un vrai .${p.fichier.extension} : il faut d'abord réparer son extension.", Modifier.padding(vertical = 8.dp))
                Button({ vue.examinee = null; vue.ecran = Ecran.Reparations }) { Text("Voir les réparations") }
            }
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.cible == null) Button({ vue.trancher(p, p.changements.filter { it in choisis }); suivant() }, enabled = libre && choisis.isNotEmpty()) { Text("Appliquer") }
                OutlinedButton(::suivant) { Text("Plus tard") }
                TextButton({ vue.trancher(p, emptyList()); suivant() }, enabled = libre) { Text("Ne rien changer") }
            }
        }
    }
}

@Composable
private fun Pochette(vue: Vue, c: Changement) {
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(c) { image = withContext(Dispatchers.IO) { runCatching { vue.plateforme.decoder(vue.espace.propositions().pochette(c).readBytes()) }.getOrNull() } }
    image?.let { Image(it, "Pochette proposée", Modifier.padding(top = 4.dp).size(120.dp)) } ?: Text("Image trouvée")
}

@Composable
internal fun EcranReparations(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    LazyColumn(cadre, contentPadding = marges(m)) {
        if (s.aReparer.isEmpty()) item { Text("Toutes les extensions sont justes.") }
        else item {
            Text("Ces fichiers contiennent un autre format que celui de leur nom. Les réparer change leur extension, sans toucher au son.")
            if (s.avecVideo.size < s.aReparer.size)
                Button({ vue.reparer() }, Modifier.padding(vertical = 12.dp), enabled = s.travail == null) { Text("Tout réparer") }
            if (s.avecVideo.isNotEmpty()) {
                Text(if (s.avecVideo.size == 1) "1 fichier contient une vidéo, qui serait perdue." else "${s.avecVideo.size} fichiers contiennent une vidéo, qui serait perdue.", Modifier.padding(top = 12.dp))
                OutlinedButton({ vue.reparer(abandonnerVideo = true) }, Modifier.padding(bottom = 12.dp), enabled = s.travail == null) { Text("Ne garder que le son") }
            }
        }
        remarques(s)
        items(s.aReparer, { it.fichier.path }) { p ->
            Column(Modifier.padding(vertical = 8.dp)) { Text(vue.chemin(p.fichier)); Discret("Vrai format : .${p.cible}" + if (p.fichier in s.avecVideo) ", avec vidéo" else "") }
        }
    }
}

@Composable
internal fun EcranDoublons(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    LazyColumn(cadre, contentPadding = marges(m)) {
        item { Text(if (s.doublons.isEmpty()) "Aucun doublon connu." else "Même titre, même artiste, même durée. Sillon n'efface rien : à toi de choisir.") }
        items(s.doublons) { groupe ->
            Column(Modifier.padding(top = 16.dp)) {
                groupe.forEach { p ->
                    Text(vue.chemin(p.fichier))
                    Discret("${p.duree / 60}:${"%02d".format(p.duree % 60)}, ${p.taille / 1024} Ko", Modifier.padding(bottom = 4.dp))
                }
            }
        }
    }
}

@Composable
internal fun EcranRangements(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    val libre = s.travail == null
    val liste = s.rangements
    LazyColumn(cadre, contentPadding = marges(m)) {
        item {
            Text("Seuls les morceaux aux étiquettes fiables sont proposés : complète d'abord leurs métadonnées.")
            FlowRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!liste.isNullOrEmpty()) Button({ vue.ranger(liste) }, enabled = libre) { Text("Tout ranger (${liste.size})") }
                if (liste.isNullOrEmpty()) Button(vue::chercherRangements, enabled = libre) { Text("Chercher les morceaux à ranger") }
                else OutlinedButton(vue::chercherRangements, enabled = libre) { Text("Chercher à nouveau") }
            }
            if (liste != null && liste.isEmpty() && libre) Text("Rien à ranger.")
        }
        remarques(s)
        items(liste.orEmpty(), { it.fichier.path }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Discret(vue.chemin(r.fichier)); Text(vue.chemin(r.vers)) }
                TextButton({ vue.ranger(listOf(r)) }, enabled = libre) { Text("Ranger") }
            }
        }
    }
}

@Composable
internal fun EcranRetouches(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val s by vue.etabli.suivi.collectAsState()
    val format = remember { DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault()) }
    val libre = s.travail == null
    var confirmer by remember { mutableStateOf(false) }
    if (confirmer) AlertDialog(
        onDismissRequest = { confirmer = false },
        title = { Text("Tout annuler ?") },
        text = { Text("Les fichiers redeviendront exactement ce qu'ils étaient avant ces ${s.retouches.size} modifications.") },
        confirmButton = { TextButton({ vue.annulerRetouches(s.retouches); confirmer = false }) { Text("Tout annuler") } },
        dismissButton = { TextButton({ confirmer = false }) { Text("Garder") } },
    )
    LazyColumn(cadre, contentPadding = marges(m)) {
        item {
            if (s.retouches.isEmpty()) Text("Aucune modification à annuler.")
            else OutlinedButton({ confirmer = true }, Modifier.padding(bottom = 12.dp), enabled = libre) { Text("Tout annuler") }
        }
        remarques(s)
        items(s.retouches, { it.id }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(vue.chemin(r.vers))
                    Discret("${format.format(r.date)}, " + r.champs.joinToString { it.nom.lowercase() }.ifEmpty { "avant : ${vue.chemin(r.fichier)}" })
                }
                TextButton({ vue.annulerRetouches(listOf(r)) }, enabled = libre) { Text("Annuler") }
            }
        }
    }
}

@Composable
internal fun EcranExclusions(vue: Vue, m: PaddingValues, cadre: Modifier) {
    LazyColumn(cadre, contentPadding = marges(m)) {
        item { Text("Les dossiers ignorés ne sont ni scannés, ni modifiés, ni rangés.", Modifier.padding(bottom = 8.dp)) }
        items((vue.dossiers + vue.exclusions).distinct().sorted(), { it }) { d ->
            Row(
                Modifier.fillMaxWidth().toggleable(d in vue.exclusions, role = Role.Checkbox) { vue.exclure(d, it) }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(d in vue.exclusions, null)
                Text(d, Modifier.padding(start = 16.dp))
            }
        }
        item { TextButton(vue::exclureAutre, contentPadding = PaddingValues(0.dp)) { Text("Ignorer un sous-dossier") } }
    }
}
