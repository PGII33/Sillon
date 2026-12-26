package sillon.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import sillon.*

@Composable
internal fun EcranBibliotheque(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val pret = acces && vue.bibliotheque != null
    Grille(m, colonnes = false) {
        if (!s.lue && pret) return@Grille
        item {
            Bloc {
                Text(if (s.connus == 0) "Aucun morceau scanné" else morceaux(s.connus), style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (s.connus == 0) "Le scan cherche titre, artiste, album, année, pochette et paroles. Il ne modifie aucun fichier."
                    else if (s.nonReconnus > 0) compter(s.nonReconnus, "non reconnu", "non reconnus") else "Tous reconnus",
                    Modifier.padding(top = 2.dp, bottom = 12.dp),
                )
                AccesOu(vue, acces) { Button(vue::scanner, enabled = s.travail == null) { Text("Scanner") } }
            }
        }
        remarques(s)
        if (pret) item {
            Column(Modifier.padding(top = 12.dp)) {
                if (vue.aVerifier(s).isNotEmpty()) Rubrique(Icones.Verifier, "À vérifier", morceaux(vue.aVerifier(s).size)) { vue.aller(Onglet.Verifier) }
                if (s.aReparer.isNotEmpty()) Rubrique(Icones.Reparer, "Extensions à réparer", morceaux(s.aReparer.size)) { vue.ouvrir(Ecran.Reparations) }
                if (s.connus > 0) Rubrique(Icones.Ranger, "Rangement", "Artiste/Album/01 Titre") { vue.ouvrir(Ecran.Rangements) }
                if (s.doublons.isNotEmpty() || s.doublonsIgnores.isNotEmpty())
                    Rubrique(Icones.Doublons, "Doublons", if (s.doublons.isEmpty()) compter(s.doublonsIgnores.size, "ignoré") else "${morceaux(s.doublons.size)} en plusieurs exemplaires") { vue.ouvrir(Ecran.Doublons) }
                if (s.retouches.isNotEmpty()) Rubrique(Icones.Annuler, "Modifications faites", "${s.retouches.size}, annulables pendant 90 jours") { vue.ouvrir(Ecran.Retouches) }
                Rubrique(Icones.Ignorer, "Dossiers ignorés", vue.exclusions.joinToString().ifEmpty { "Aucun" }) { vue.ouvrirExclusions() }
            }
        }
    }
}

@Composable
private fun Rubrique(icone: ImageVector, titre: String, detail: String, ouvrir: () -> Unit) =
    Ligne(titre, detail, ouvrir = ouvrir, debut = { IconeLigne(icone, MaterialTheme.colorScheme.primary) }, fin = { Icon(Icones.Suite, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.outline) })

/** Ce que le dernier travail n'a pas pu faire. */
internal fun LazyGridScope.remarques(s: SuiviBibliotheque) =
    items(s.remarques, span = { GridItemSpan(maxLineSpan) }) { Discret(it, Modifier.padding(vertical = 4.dp)) }

@Composable
internal fun EcranReparations(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    val libre = s.travail == null
    Grille(m) {
        if (s.aReparer.isEmpty()) bande { Vide(Icones.Fait, "Rien à réparer", "Chaque extension correspond au vrai format du fichier.") }
        else bande {
            Bloc {
                Text("Ces fichiers n'ont pas le format annoncé par leur nom. Seule l'extension change, pas le son.")
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.avecVideo.size < s.aReparer.size) Button({ vue.reparer() }, enabled = libre) { Text("Tout réparer") }
                    if (s.avecVideo.isNotEmpty()) BoutonSecondaire({ vue.reparer(abandonnerVideo = true) }, enabled = libre) { Text("Ne garder que le son") }
                }
                if (s.avecVideo.isNotEmpty())
                    Discret(if (s.avecVideo.size == 1) "1 fichier contient une vidéo, qui serait perdue." else "${s.avecVideo.size} fichiers contiennent une vidéo, qui serait perdue.", Modifier.padding(top = 4.dp))
            }
        }
        remarques(s)
        items(s.aReparer, { it.fichier.path }) { p ->
            Ligne(
                p.fichier.name, vue.nom(p.fichier).dossier, debut = { Pochette(vue, p.fichier, 48.dp) },
                fin = {
                    Etiquette(".${p.cible}" + if (p.fichier in s.avecVideo) " avec vidéo" else "", fond = MaterialTheme.colorScheme.secondaryContainer, encre = MaterialTheme.colorScheme.onSecondaryContainer)
                },
            )
        }
    }
}

@Composable
internal fun EcranDoublons(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    var aSupprimer by remember { mutableStateOf<java.io.File?>(null) }
    aSupprimer?.let { f ->
        AlertDialog(
            onDismissRequest = { aSupprimer = null },
            title = { Text("Supprimer cet exemplaire ?") },
            text = { Text("${vue.chemin(f)} sera effacé, un autre reste. Annulable pendant 90 jours dans Modifications faites.") },
            confirmButton = { TextButton({ vue.supprimerDoublon(f); aSupprimer = null }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Supprimer") } },
            dismissButton = { TextButton({ aSupprimer = null }) { Text("Garder") } },
        )
    }
    Grille(m, colonnes = false) {
        if (s.doublons.isEmpty()) item { Vide(Icones.Fait, "Aucun doublon", if (s.doublonsIgnores.isEmpty()) "Aucun morceau scanné n'est présent deux fois." else "Seuls restent ceux que tu ignores.") }
        else item { Discret("Même titre, même artiste, même durée. Touche un morceau pour l'écouter.") }
        remarques(s)
        items(s.doublons, { it.first().fichier.path }) { groupe ->
            Column(Modifier.padding(top = 16.dp)) {
                groupe.forEach { p -> Exemplaire(vue, groupe, p) { TextButton({ aSupprimer = p.fichier }, enabled = s.travail == null) { Text("Supprimer") } } }
                TextButton({ vue.ignorerDoublon(groupe, true) }) { Text(if (groupe.size == 2) "Garder les deux" else "Tous les garder") }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
        }
        if (s.doublonsIgnores.isNotEmpty()) item("ignores") { Titre("Ignorés (${s.doublonsIgnores.size})") }
        items(s.doublonsIgnores, { "i" + it.first().fichier.path }) { groupe ->
            Column(Modifier.padding(top = 8.dp)) {
                groupe.forEach { p -> Exemplaire(vue, groupe, p) }
                TextButton({ vue.ignorerDoublon(groupe, false) }) { Text("Signaler à nouveau") }
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun Exemplaire(vue: Vue, groupe: List<Proposition>, p: Proposition, action: (@Composable () -> Unit)? = null) = Ligne(
    vue.chemin(p.fichier), "${duree(p.duree)}, ${"%.1f".format(java.util.Locale.FRANCE, p.taille / 1_000_000.0)} Mo", ouvrir = { vue.ecouterFichiers(groupe.map { it.fichier }, p.fichier) },
    debut = { Pochette(vue, p.fichier, 48.dp) }, fin = action,
)

@Composable
internal fun EcranRangements(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    val libre = s.travail == null
    val liste = s.rangements
    Grille(m, colonnes = false) {
        item {
            Bloc {
                Text(
                    if (liste == null) "Artiste/Album/01 Titre" else if (liste.isEmpty()) "Tout est rangé" else "${morceaux(liste.size)} à ranger",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text("Seuls les morceaux aux étiquettes fiables sont proposés.", Modifier.padding(top = 2.dp, bottom = 12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!liste.isNullOrEmpty()) Button({ vue.ranger(liste) }, enabled = libre) { Text("Tout ranger") }
                    if (liste == null) Button(vue::chercherRangements, enabled = libre) { Text("Chercher les morceaux à ranger") }
                    else BoutonSecondaire(vue::chercherRangements, enabled = libre) { Text("Chercher à nouveau") }
                }
            }
        }
        remarques(s)
        items(liste.orEmpty(), { it.fichier.path }) { r ->
            Ligne(
                vue.chemin(r.vers), "Avant : ${vue.chemin(r.fichier)}", lignesDetail = 2, debut = { Pochette(vue, r.fichier, 48.dp) },
                fin = { TextButton({ vue.ranger(listOf(r)) }, enabled = libre) { Text("Ranger") } },
            )
        }
    }
}

@Composable
internal fun EcranRetouches(vue: Vue, m: PaddingValues) {
    val s by vue.etabli.suivi.collectAsState()
    val libre = s.travail == null
    var confirmer by remember { mutableStateOf(false) }
    if (confirmer) AlertDialog(
        onDismissRequest = { confirmer = false },
        title = { Text("Tout annuler ?") },
        text = { Text("Les fichiers redeviendront exactement ce qu'ils étaient avant ces ${s.retouches.size} modifications.") },
        confirmButton = { TextButton({ vue.annulerRetouches(s.retouches); confirmer = false }) { Text("Tout annuler") } },
        dismissButton = { TextButton({ confirmer = false }) { Text("Garder") } },
    )
    Grille(m, colonnes = false) {
        if (s.retouches.isEmpty()) item { Vide(Icones.Annuler, "Aucune modification", "Ce que Sillon écrit dans tes fichiers s'annule ici pendant 90 jours.") }
        remarques(s)
        s.retouches.groupBy { it.date.jour() }.entries.forEachIndexed { i, (jour, liste) ->
            item { Titre(jour.enMots()) { if (i == 0) TextButton({ confirmer = true }, enabled = libre) { Text("Tout annuler") } } }
            items(liste, { it.id }) { r ->
                Ligne(
                    vue.nom(r.vers).titre, r.champs.joinToString { it.nom.lowercase() }.replaceFirstChar { it.uppercase() }.ifEmpty { (if (r.suppression) "Supprimé : " else "Avant : ") + vue.chemin(r.fichier) },
                    lignesDetail = 2, debut = { Pochette(vue, r.vers, 48.dp) }, fin = { TextButton({ vue.annulerRetouches(listOf(r)) }, enabled = libre) { Text(if (r.suppression) "Restaurer" else "Annuler") } },
                )
            }
        }
    }
}

@Composable
internal fun EcranExclusions(vue: Vue, m: PaddingValues) = Grille(m, colonnes = false) {
    item { Discret("Ni scannés, ni modifiés, ni rangés.", Modifier.padding(bottom = 8.dp)) }
    items((vue.dossiers + vue.exclusions).distinct().sorted(), { it }) { d ->
        Row(
            Modifier.fillMaxWidth().toggleable(d in vue.exclusions, role = Role.Checkbox) { vue.exclure(d, it) }.heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(d in vue.exclusions, null, Modifier.padding(horizontal = 4.dp))
            Text(d, Modifier.padding(start = 12.dp))
        }
    }
    item { Row { TextButton(vue::exclureAutre) { Text("Ignorer un sous-dossier") } } }
}
