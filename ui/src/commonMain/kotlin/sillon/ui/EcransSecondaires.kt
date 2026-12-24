package sillon.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sillon.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Ligne qui bascule d'un appui n'importe où. */
@Composable
private fun Interrupteur(titre: String, detail: String?, actif: Boolean, permis: Boolean = true, changer: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(actif, permis, Role.Switch, onValueChange = changer).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(titre, style = MaterialTheme.typography.bodyLarge)
            detail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        }
        Switch(actif, null, enabled = permis)
    }
}

private fun videos(n: Int) = if (n < 2) "$n vidéo" else "$n vidéos"

@Composable
internal fun EcranPlaylists(vue: Vue, m: PaddingValues, cadre: Modifier) {
    var aConfirmer by remember { mutableStateOf<Playlist?>(null) }
    aConfirmer?.let { p ->
        AlertDialog(
            onDismissRequest = { aConfirmer = null },
            title = { Text("Vider « ${p.titre} » ?") },
            text = { Text("Chaque récolte retirera de cette playlist (${videos(p.taille)}) les morceaux bien enregistrés. L'historique permet de les remettre.") },
            confirmButton = { TextButton({ vue.activer(p, true); aConfirmer = null }) { Text("Activer") } },
            dismissButton = { TextButton({ aConfirmer = null }) { Text("Annuler") } },
        )
    }
    val actives = vue.sources.map { it.id }.toSet()
    LazyColumn(cadre, contentPadding = marges(m)) {
        val liste = vue.playlists
        if (liste != null && liste.isEmpty()) item { Text("Ce compte n'a aucune playlist.") }
        items(liste.orEmpty(), { it.id }) { p ->
            Interrupteur(p.titre, videos(p.taille), p.id in actives) { if (it) aConfirmer = p else vue.activer(p, false) }
        }
    }
}

@Composable
internal fun EcranHistorique(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val format = remember { DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault()) }
    LazyColumn(cadre, contentPadding = marges(m)) {
        val liste = vue.retraits
        if (liste != null && liste.isEmpty()) item { Text("Rien n'a encore été retiré.") }
        items(liste.orEmpty(), { it.entree }) { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.titre, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${format.format(r.date)}, « ${r.playlist.titre} »",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (r.etat == EtatRetrait.REMIS) Text("Remis", Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else TextButton({ vue.remettre(r) }, enabled = vue.occupation == null) { Text("Remettre") }
            }
        }
    }
}

@Composable
internal fun EcranReglages(vue: Vue, m: PaddingValues, cadre: Modifier) {
    var saisie by remember { mutableStateOf<String?>(null) }
    saisie?.let { cle ->
        AlertDialog(
            onDismissRequest = { saisie = null },
            title = { Text("Clé d'application AcoustID") },
            text = { OutlinedTextField(cle, { saisie = it }, singleLine = true, label = { Text("Clé") }) },
            confirmButton = { TextButton({ vue.choisirCle(cle); saisie = null }, enabled = cle.isNotBlank()) { Text("Enregistrer") } },
            dismissButton = { TextButton({ saisie = null }) { Text("Annuler") } },
        )
    }
    val libre = vue.occupation == null
    val r = vue.reglages
    LazyColumn(cadre, contentPadding = marges(m)) {
        item {
            Titre("Récolte")
            Reglage("Dossier de musique", vue.bibliotheque?.path ?: "Aucun", "Changer", libre, vue::choisirDossier)
            Interrupteur("Convertir en MP3", "Sinon, le son reste dans son format d'origine, sans perte.", r.mp3) { vue.regler(r.copy(mp3 = it)) }
            Interrupteur("Paroles à part", "Ajoute un fichier .lrc à côté du morceau, en plus des paroles dans le morceau.", r.lrc) { vue.regler(r.copy(lrc = it)) }
            if (vue.plateforme.programmerQuotidienne != null) Interrupteur(
                "Récolter chaque jour", "Quand l'appareil est en Wi-Fi et en charge. Les vidéos qui demandent ton avis attendront.", r.quotidienne,
            ) { vue.regler(r.copy(quotidienne = it)) }
        }
        item {
            Titre("Comptes")
            Reglage(
                "Google", if (vue.connecte) "Connecté" else if (vue.client) "Non connecté" else "Identifiants absents",
                if (!vue.client) "Importer" else if (vue.connecte) "Reconnecter" else "Se connecter", libre,
                if (vue.client) vue::connecter else vue::importerClient,
            )
            if (vue.client) TextButton(vue::importerClient, enabled = libre, contentPadding = PaddingValues(0.dp)) { Text("Changer les identifiants Google") }
            Reglage(
                "AcoustID", when {
                    !vue.cleAcoustId -> "Reconnaît les morceaux au son. Il faut une clé d'application gratuite."
                    vue.acoustIdRelie -> "Relié à ton compte"
                    else -> "Clé enregistrée. L'accord de ton compte sera exigé dès le 1er janvier 2027."
                },
                if (!vue.cleAcoustId) "Ajouter" else if (vue.acoustIdRelie) "Relier à nouveau" else "Relier", libre,
            ) { if (vue.cleAcoustId) vue.relierAcoustId() else saisie = "" }
            if (vue.cleAcoustId) TextButton({ saisie = "" }, contentPadding = PaddingValues(0.dp)) { Text("Changer la clé AcoustID") }
        }
    }
}

@Composable
private fun Titre(texte: String) = Text(texte, Modifier.padding(top = 8.dp, bottom = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)

@Composable
private fun Reglage(titre: String, detail: String, bouton: String, permis: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(titre, style = MaterialTheme.typography.bodyLarge)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(action, enabled = permis) { Text(bouton) }
    }
}
