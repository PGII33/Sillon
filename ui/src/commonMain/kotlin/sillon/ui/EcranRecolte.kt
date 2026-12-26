package sillon.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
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
import java.time.LocalDate

private class Arrivee(val jour: LocalDate, val morceau: Resultat.Acquis)
private const val EN_TETE = 10

@Composable
internal fun EcranRecolte(vue: Vue, m: PaddingValues) {
    val suivi by vue.atelier.suivi.collectAsState()
    val biblio by vue.etabli.suivi.collectAsState()
    val acces by vue.plateforme.accesFichiers.collectAsState()
    val recoltes = vue.recoltes ?: return
    val pret = vue.connecte && acces && vue.bibliotheque != null && vue.sources.isNotEmpty()
    if (!pret && !suivi.enCours && recoltes.none { it.sorts.isNotEmpty() }) return Grille(m, colonnes = false) { item { Preparatifs(vue, acces) } }

    val derniere = recoltes.firstOrNull { !it.choisie }
    val telecharge by vue.conseiller.suivi.collectAsState()
    val arrivees = remember(recoltes) {
        recoltes.flatMap { p -> p.sorts.mapNotNull { s -> (s.resultat as? Resultat.Acquis)?.let { Arrivee(p.debut.jour(), it) } } }
            .distinctBy { it.morceau.fichier }.take(300)
    }
    // Complété depuis par une validation : le signaler encore serait faux.
    val completes = remember(biblio.retouches) { biblio.retouches.filter { it.champs.isNotEmpty() }.map { it.vers }.toSet() }
    fun aCompleter(a: Arrivee) = a.morceau.aCompleter && a.morceau.fichier !in completes
    val echecs = derniere?.sorts.orEmpty().filter { it.resultat is Resultat.Echec }
    val enAttente = derniere?.sorts.orEmpty().filter { it.resultat == Resultat.Ecarte }

    fun ecouter(a: Arrivee) = vue.ecouterFichiers(arrivees.map { it.morceau.fichier }, a.morceau.fichier)

    Grille(m) {
        bande("bilan") {
            when {
                suivi.enCours -> EnCours(vue, suivi)
                !pret -> Bloque(vue, acces)
                else -> Bilan(vue, derniere, arrivees.count { it.jour == derniere?.debut?.jour() }, echecs.size, vue.aVerifier(biblio).size, suivi, libre = telecharge.enCours.isEmpty())
            }
        }
        if (suivi.avis.isNotEmpty()) bande("avis") { Column(Modifier.padding(top = 12.dp)) { suivi.avis.forEach { Discret("$it.") } } }

        if (arrivees.isNotEmpty()) {
            bande("nouveaux") { Titre("Nouveaux") }
            bande("pochettes") {
                LazyRow(Modifier.deborder(marge), contentPadding = PaddingValues(horizontal = marge), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(arrivees.take(EN_TETE), { it.morceau.fichier.path }) { a -> Vignette(vue, a, aCompleter(a)) { ecouter(a) } }
                }
            }
        }
        if (enAttente.isNotEmpty()) {
            bande("attente") { Titre("Attendent ton avis") }
            items(enAttente, { "a" + it.titre }) { Ligne(it.titre, "Lance une récolte pour répondre", debut = { IconeLigne(Icones.Question, MaterialTheme.colorScheme.tertiary) }) }
        }
        if (echecs.isNotEmpty()) {
            bande("echecs") {
                Titre("En échec") {
                    if (pret && !suivi.enCours) TextButton({ vue.plateforme.recolter(true) }) { Text("Tout réessayer") }
                }
            }
            items(echecs.size, { "e$it" }) { i ->
                Ligne(echecs[i].titre, (echecs[i].resultat as Resultat.Echec).raison, lignesDetail = 2, debut = { IconeLigne(Icones.Alerte, MaterialTheme.colorScheme.error) })
            }
        }
        val premier = arrivees.firstOrNull()?.jour
        arrivees.drop(EN_TETE).groupBy { it.jour }.forEach { (jour, liste) ->
            bande(jour.toString()) { Titre(if (jour == premier) "Aussi arrivés" else jour.enMots()) }
            items(liste, { it.morceau.fichier.path }) { a ->
                val nom = vue.nom(a.morceau.fichier)
                Ligne(nom.titre, nom.dossier, ouvrir = { ecouter(a) }, debut = { Pochette(vue, a.morceau.fichier, 48.dp) }, fin = { if (aCompleter(a)) Etiquette("À compléter") })
            }
        }
    }
}

@Composable
private fun Vignette(vue: Vue, a: Arrivee, aCompleter: Boolean, ecouter: () -> Unit) {
    val taille = if (LocalLarge.current) 160.dp else 136.dp
    val nom = vue.nom(a.morceau.fichier)
    Column(Modifier.width(taille).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Écouter", role = Role.Button, onClick = ecouter)) {
        Box {
            Pochette(vue, a.morceau.fichier, taille)
            if (aCompleter) Etiquette("À compléter", Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Text(nom.titre, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Discret(nom.dossier ?: "", lignes = 1)
    }
}

// ---- Bloc de tête

@Composable
private fun Bilan(vue: Vue, derniere: Passage?, arrives: Int, echecs: Int, aVerifier: Int, suivi: Suivi, libre: Boolean) = Bloc {
    val erreur = suivi.erreur ?: derniere?.erreur
    Text(
        when {
            derniere == null -> "Prêt à récolter"
            arrives > 0 -> if (arrives == 1) "1 morceau arrivé" else "$arrives morceaux arrivés"
            erreur != null -> "La récolte a échoué"
            else -> "Rien de nouveau"
        },
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(
        if (derniere == null) vue.sources.joinToString { it.titre }
        else derniere.debut.enMots() + if (echecs > 0) ", $echecs en échec" else "",
        Modifier.padding(top = 2.dp),
    )
    erreur?.let { Text("$it.", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    derniere?.retraits?.takeIf { it.manques > 0 }?.let {
        Discret("${compter(it.manques, "retrait remis", "retraits remis")} à la prochaine récolte : ${it.raison}.", Modifier.padding(top = 8.dp))
    }
    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ vue.plateforme.recolter(false) }, enabled = libre) { Text("Récolter") }
        if (aVerifier > 0) BoutonSecondaire({ vue.aller(Onglet.Verifier) }) { Text("Vérifier ($aVerifier)") }
    }
}

@Composable
private fun EnCours(vue: Vue, s: Suivi) = Bloc {
    val total = s.total?.takeIf { it > 0 && s.etape == null }
    Text(s.etape ?: "${s.sorts.size} sur ${s.total}", style = MaterialTheme.typography.headlineSmall)
    Text("Récolte en cours", Modifier.padding(top = 2.dp, bottom = 16.dp))
    if (total == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator({ s.sorts.size.toFloat() / total }, Modifier.fillMaxWidth())
    BoutonSecondaire(vue.atelier::arreter, Modifier.padding(top = 12.dp)) { Text("Arrêter") }
}

/** Sillon a déjà servi, mais il manque quelque chose pour continuer. */
@Composable
private fun Bloque(vue: Vue, acces: Boolean) = Bloc(fond = MaterialTheme.colorScheme.errorContainer, encre = MaterialTheme.colorScheme.onErrorContainer) {
    val (titre, detail, bouton) = when {
        !vue.client -> Triple("Identifiants Google absents", "Importe le fichier JSON téléchargé sur Google Cloud.", "Choisir le fichier" to vue::importerClient)
        !vue.connecte -> Triple("Google est déconnecté", "Reconnecte-toi pour reprendre les récoltes.", "Reconnecter" to vue::connecter)
        !acces -> Triple("Sillon n'a plus accès à tes fichiers", "Il en a besoin pour ranger les morceaux.", "Autoriser" to vue.plateforme::demanderAcces)
        vue.bibliotheque == null -> Triple("Aucun dossier de musique", "Choisis où ranger les morceaux.", "Choisir" to vue::choisirDossier)
        else -> Triple("Aucune playlist à vider", "Active celles que Sillon doit récolter.", "Choisir" to vue::ouvrirPlaylists)
    }
    Text(titre, style = MaterialTheme.typography.headlineSmall)
    Text(detail, Modifier.padding(top = 2.dp, bottom = 12.dp))
    Button({ bouton.second() }, enabled = vue.occupation == null) { Text(bouton.first) }
}

/** Ce qu'il reste à faire avant la première récolte, dans l'ordre. */
@Composable
private fun Preparatifs(vue: Vue, acces: Boolean) {
    class Etape(val faite: Boolean, val fait: String, val titre: String, val aide: String, val bouton: String, val action: () -> Unit)
    val etapes = listOf(
        if (vue.client) Etape(vue.connecte, "Compte Google connecté", "Connecte ton compte Google", "Pour lire tes playlists et en retirer les morceaux acquis.", "Se connecter") { vue.connecter() }
        else Etape(false, "", "Importe tes identifiants Google", "Le fichier JSON téléchargé sur Google Cloud, client « Application de bureau ».", "Choisir le fichier") { vue.importerClient() },
        if (acces) Etape(vue.bibliotheque != null, "Dossier de musique : ${vue.bibliotheque}", "Choisis ton dossier de musique", "Les morceaux y seront rangés par artiste et album.", "Choisir") { vue.choisirDossier() }
        else Etape(false, "", "Autorise l'accès à tes fichiers", "Pour ranger les morceaux dans le dossier de ton choix.", "Autoriser") { vue.plateforme.demanderAcces() },
        Etape(vue.sources.isNotEmpty(), "Playlists choisies", "Choisis les playlists à vider", "Seules celles que tu actives seront touchées.", "Choisir") { vue.ouvrirPlaylists() },
    )
    val prochaine = etapes.indexOfFirst { !it.faite }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Avant la première récolte", Modifier.padding(top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
        etapes.forEachIndexed { i, e ->
            if (i == prochaine) Bloc {
                Text(e.titre, style = MaterialTheme.typography.titleLarge)
                Text(e.aide, Modifier.padding(top = 4.dp, bottom = 12.dp))
                Button(e.action, enabled = vue.occupation == null) { Text(e.bouton) }
            } else Row(Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                val couleur = if (e.faite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                Icon(if (e.faite) Icones.Fait else Icones.Etape, if (e.faite) "Fait" else "À faire", tint = couleur)
                Text(if (e.faite) e.fait else e.titre, Modifier.padding(start = 12.dp), color = if (e.faite) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** La récolte attend la réponse : c'est le seul cas où Sillon interrompt. */
@Composable
internal fun Demande(q: Question, repondre: (Reponse, Boolean) -> Unit) {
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
        confirmButton = { TextButton({ repondre(Reponse.TELECHARGER, pourToutes) }) { Text("Télécharger") } },
        dismissButton = {
            if (q is Question.Ressemble) TextButton({ repondre(Reponse.RETIRER, pourToutes) }) { Text("Retirer de la playlist") }
            TextButton({ repondre(Reponse.LAISSER, pourToutes) }) { Text("Laisser") }
        },
    )
}
