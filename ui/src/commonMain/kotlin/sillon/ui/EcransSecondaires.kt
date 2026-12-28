package sillon.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import sillon.*

/** Ligne qui bascule d'un appui n'importe où. */
@Composable
private fun Interrupteur(titre: String, detail: String?, actif: Boolean, permis: Boolean = true, changer: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(actif, permis, Role.Switch, onValueChange = changer).heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(titre, style = MaterialTheme.typography.titleMedium)
            detail?.let { Discret(it) }
        }
        Switch(actif, null, enabled = permis)
    }
}

private fun videos(n: Int) = compter(n, "vidéo")

@Composable
internal fun EcranPlaylists(vue: Vue, m: PaddingValues) {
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
    Grille(m, Colonnes.UNE) {
        val liste = vue.playlists
        if (liste != null && liste.isEmpty()) item { Vide(Icones.Playlists, "Aucune playlist", "Crée-en une sur YouTube, puis reviens ici.") }
        else item { Discret("Seules les playlists activées seront vidées.", Modifier.padding(bottom = 8.dp)) }
        items(liste.orEmpty(), { it.id }) { p ->
            Interrupteur(p.titre, videos(p.taille), p.id in actives) { if (it) aConfirmer = p else vue.activer(p, false) }
        }
    }
}

@Composable
internal fun EcranHistorique(vue: Vue, m: PaddingValues) {
    Grille(m, Colonnes.UNE) {
        val liste = vue.retraits ?: return@Grille
        if (liste.isEmpty()) item { Vide(Icones.Historique, "Rien n'a encore été retiré", "Chaque vidéo retirée d'une playlist se retrouve ici, avec de quoi l'y remettre.") }
        liste.groupBy { it.date.jour() }.forEach { (jour, retraits) ->
            item { Titre(jour.enMots()) }
            items(retraits, { it.entree }) { r ->
                Ligne(r.titre, r.playlist.titre, fin = {
                    if (r.etat == EtatRetrait.REMIS) Discret("Remis", Modifier.padding(horizontal = 12.dp))
                    else TextButton({ vue.remettre(r) }, enabled = vue.occupation == null) { Text("Remettre") }
                })
            }
        }
    }
}

@Composable
internal fun EcranReglages(vue: Vue, m: PaddingValues) {
    var saisie by remember { mutableStateOf<String?>(null) }
    DisposableEffect(saisie != null) { vue.ecrit = saisie != null; onDispose { vue.ecrit = false } }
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
    Grille(m, Colonnes.UNE) {
        item { Titre("Récolte") }
        item { Reglage("Dossier de musique", vue.bibliotheque?.path ?: "Aucun", "Changer", libre, vue::choisirDossier) }
        item { Interrupteur("Convertir en MP3", "Sinon, le son reste dans son format d'origine, sans perte.", r.mp3) { vue.regler(r.copy(mp3 = it)) } }
        item { Interrupteur("Paroles à part", "Ajoute un fichier .lrc à côté du morceau, en plus des paroles dans le morceau.", r.lrc) { vue.regler(r.copy(lrc = it)) } }
        if (vue.plateforme.programmerQuotidienne != null) item {
            Interrupteur("Récolter chaque jour", "Quand l'appareil est en Wi-Fi et en charge. Les vidéos qui demandent ton avis attendront.", r.quotidienne) { vue.regler(r.copy(quotidienne = it)) }
        }
        item { Titre("Comptes") }
        item {
            Reglage(
                "Google", if (vue.connecte) "Connecté" else if (vue.client) "Non connecté" else "Identifiants absents",
                if (!vue.client) "Importer" else if (vue.connecte) "Reconnecter" else "Se connecter", libre,
                if (vue.client) vue::connecter else vue::importerClient,
            )
        }
        if (vue.client) item { Reglage("Identifiants Google", "Fichier JSON du projet Google Cloud", "Changer", libre, vue::importerClient) }
        item {
            Reglage(
                "AcoustID", when {
                    !vue.cleAcoustId -> "Reconnaît les morceaux au son. Il faut une clé d'application gratuite."
                    vue.acoustIdRelie -> "Relié à ton compte"
                    else -> "Clé enregistrée. L'accord de ton compte sera exigé dès le 1er janvier 2027."
                },
                if (!vue.cleAcoustId) "Ajouter" else if (vue.acoustIdRelie) "Relier à nouveau" else "Relier", libre,
            ) { if (vue.cleAcoustId) vue.relierAcoustId() else saisie = "" }
        }
        if (vue.cleAcoustId) item { Reglage("Clé AcoustID", "Enregistrée", "Changer", libre) { saisie = "" } }
        item { Titre("Application") }
        item { Ligne("Thème", if (r.theme == ThemeVoulu.SYSTEME) "Comme le système" else null, fin = { Tri(ThemeVoulu.entries, r.theme, { it.nom }, Icones.Theme, "Choisir le thème") { vue.regler(r.copy(theme = it)) } }) }
        val maj = vue.plateforme.misesAJour
        if (maj == null) item { Ligne("Version", "${Version.ACTUELLE}") }
        else {
            item { MiseAJour(vue, maj) }
            item { Interrupteur("Mises à jour automatiques", "Prépare les nouvelles versions dès qu'elles sortent.", r.majSeule) { vue.regler(r.copy(majSeule = it)) } }
        }
    }
}

@Composable
private fun MiseAJour(vue: Vue, m: MisesAJour) {
    val s by m.suivi.collectAsState()
    // Relire ces états ici rend le bouton dès que le travail finit.
    val recolte by vue.atelier.suivi.collectAsState(); val etabli by vue.etabli.suivi.collectAsState(); val conseils by vue.conseiller.suivi.collectAsState()
    val calme = !recolte.enCours && etabli.travail == null && conseils.enCours.isEmpty() && vue.calme
    val detail = when {
        s.prepare -> "Préparation de la ${s.nouvelle}" + (s.avance?.let { ", ${(it * 100).toInt()} %" } ?: "")
        s.cherche -> "Recherche"
        s.prete -> if (calme) "La ${s.nouvelle} est prête" else "La ${s.nouvelle} est prête, elle attend la fin du travail en cours"
        s.nouvelle != null -> "La ${s.nouvelle} est sortie"
        s.verifiee -> "À jour"
        else -> null
    }
    Ligne("Sillon ${m.actuelle}", detail, erreur = s.erreur, lignesDetail = 2, fin = {
        if (s.cherche || s.prepare) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 3.dp)
        else if (s.prete) Button(vue::installerMaj, enabled = calme) { Text("Installer") }
        else BoutonSecondaire(vue::chercherMaj) { Text(if (s.nouvelle != null) "Télécharger" else "Vérifier") }
    })
}

@Composable
private fun Reglage(titre: String, detail: String, bouton: String, permis: Boolean, action: () -> Unit) =
    Ligne(titre, detail, lignesDetail = 3, fin = { BoutonSecondaire(action, enabled = permis) { Text(bouton) } })
