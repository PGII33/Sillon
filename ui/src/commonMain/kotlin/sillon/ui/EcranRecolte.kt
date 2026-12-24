package sillon.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sillon.*

internal fun marges(m: PaddingValues) =
    PaddingValues(start = 16.dp, end = 16.dp, top = m.calculateTopPadding() + 16.dp, bottom = m.calculateBottomPadding() + 16.dp)

@Composable
internal fun EcranRecolte(vue: Vue, m: PaddingValues, cadre: Modifier) {
    val suivi by vue.atelier.suivi.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    // La récolte peut découvrir que la connexion a expiré.
    LaunchedEffect(suivi.enCours) { vue.relire() }
    val pret = vue.connecte && acces && vue.bibliotheque != null && vue.sources.isNotEmpty()

    suivi.question?.let { Demande(it, vue.atelier::repondre) }

    LazyColumn(cadre, contentPadding = marges(m)) {
        suivi.erreur?.let { erreur ->
            item {
                Card(Modifier.fillMaxWidth().padding(bottom = 16.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer)) {
                    Text("$erreur.", Modifier.padding(16.dp))
                }
            }
        }
        item { if (pret || suivi.enCours) Commandes(vue, suivi) else Preparatifs(vue, acces) }
        items(suivi.avis) { Text("$it.", Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        items(suivi.sorts.filter { it.resultat !is Resultat.DejaAcquis }) { Ligne(it, vue) }
    }
}

/** Ce qu'il reste à faire avant la première récolte, dans l'ordre. */
@Composable
private fun Preparatifs(vue: Vue, acces: Boolean) {
    val etapes = listOf(
        Triple(
            vue.connecte,
            if (vue.client) "Connecte ton compte Google" else "Importe tes identifiants Google",
            if (vue.client) "Pour lire tes playlists et en retirer les morceaux acquis." to ("Se connecter" to vue::connecter)
            else "Le fichier JSON téléchargé sur Google Cloud, client « Application de bureau »." to ("Choisir le fichier" to vue::importerClient),
        ),
        Triple(
            acces && vue.bibliotheque != null, if (acces) "Choisis ton dossier de musique" else "Autorise l'accès à tes fichiers",
            if (acces) "Les morceaux y seront rangés par artiste et album." to ("Choisir" to vue::choisirDossier)
            else "Pour ranger les morceaux dans le dossier de ton choix." to ("Autoriser" to vue.plateforme::demanderAcces),
        ),
        Triple(
            vue.sources.isNotEmpty(), "Choisis les playlists à vider",
            "Seules celles que tu actives seront touchées." to ("Choisir" to vue::ouvrirPlaylists),
        ),
    )
    val prochaine = etapes.indexOfFirst { !it.first }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Avant la première récolte", style = MaterialTheme.typography.headlineSmall)
        etapes.forEachIndexed { i, (faite, titre, suite) ->
            Column {
                val couleur = if (i == prochaine) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant
                Text("${i + 1}. " + if (faite) FAITES[i] else titre, color = couleur, style = MaterialTheme.typography.titleMedium)
                if (i == prochaine) {
                    val (aide, bouton) = suite
                    Text(aide, Modifier.padding(top = 4.dp, bottom = 8.dp))
                    Button(bouton.second, enabled = vue.occupation == null) { Text(bouton.first) }
                }
            }
        }
        if (vue.bibliotheque != null && acces && prochaine != 1) Text("Dossier : ${vue.bibliotheque}", style = MaterialTheme.typography.bodyMedium)
    }
}

private val FAITES = listOf("Compte Google connecté", "Dossier de musique choisi", "Playlists choisies")

@Composable
private fun Commandes(vue: Vue, s: Suivi) {
    Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (s.enCours) {
            val total = s.total
            Text(s.etape ?: "${s.sorts.size} sur $total", style = MaterialTheme.typography.headlineSmall)
            if (total == null || total == 0 || s.etape != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator({ s.sorts.size.toFloat() / total }, Modifier.fillMaxWidth())
            OutlinedButton(vue.atelier::arreter) { Text("Arrêter") }
        } else {
            Text(s.bilan?.let(::resume) ?: vue.sources.joinToString { it.titre }, style = MaterialTheme.typography.headlineSmall)
            s.bilan?.retraits?.let {
                if (it.faits > 0) Text(if (it.faits == 1) "1 vidéo retirée de sa playlist." else "${it.faits} vidéos retirées de leur playlist.")
                if (it.manques > 0) Text("${it.manques} retraits remis à la prochaine récolte : ${it.raison}.")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vue.plateforme.recolter(false) }) { Text("Récolter") }
                if (s.bilan?.resultats?.values?.any { it is Resultat.Echec && it.definitif } == true)
                    OutlinedButton({ vue.plateforme.recolter(true) }) { Text("Tout réessayer") }
            }
        }
        Row {
            TextButton(vue::ouvrirPlaylists, enabled = !s.enCours) { Text("Playlists") }
            TextButton(vue::ouvrirHistorique) { Text("Historique") }
        }
    }
}

private fun resume(b: Bilan): String {
    val r = b.resultats.values
    val parts = listOf(
        r.count { it is Resultat.Acquis } to "acquis", r.count { it is Resultat.DejaAcquis } to "déjà là",
        r.count { it == Resultat.Ecarte } to "de côté", r.count { it is Resultat.Echec } to "en échec",
    ).filter { it.first > 0 }
    return if (parts.isEmpty()) "Rien à récolter" else parts.joinToString { "${it.first} ${it.second}" }
}

@Composable
private fun Ligne(sort: Sort, vue: Vue) {
    val couleurs = MaterialTheme.colorScheme
    val (texte, couleur) = when (val r = sort.resultat) {
        is Resultat.Acquis -> (vue.bibliotheque?.let { r.fichier.relativeToOrSelf(it) } ?: r.fichier).path.let {
            if (r.aCompleter) "À compléter : $it" to couleurs.tertiary else it to couleurs.onSurfaceVariant
        }
        is Resultat.DejaAcquis -> "Déjà là" to couleurs.onSurfaceVariant
        Resultat.Ecarte -> "Laissé de côté pour cette fois" to couleurs.onSurfaceVariant
        is Resultat.Echec -> r.raison to couleurs.error
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(sort.titre, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(texte, color = couleur, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Demande(q: Question, repondre: (Boolean, Boolean) -> Unit) {
    var pourToutes by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (q is Question.TropLongue) "Vidéo longue" else "Déjà dans la bibliothèque ?") },
        text = {
            Column {
                Text(
                    when (q) {
                        is Question.TropLongue -> "« ${q.video.titre} » dure ${q.video.duree / 60} minutes."
                        is Question.Ressemble -> "« ${q.video.titre} » ressemble à ${q.existant.name}."
                    },
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(pourToutes, role = Role.Checkbox) { pourToutes = it }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(pourToutes, null)
                    Text("Même réponse pour les suivantes", Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = { TextButton({ repondre(true, pourToutes) }) { Text("Télécharger") } },
        dismissButton = { TextButton({ repondre(false, pourToutes) }) { Text("Laisser") } },
    )
}
