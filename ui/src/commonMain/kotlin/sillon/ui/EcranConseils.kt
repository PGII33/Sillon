package sillon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import sillon.*
import java.io.File

@Composable
internal fun EcranConseils(vue: Vue, m: PaddingValues) {
    val s by vue.conseiller.suivi.collectAsState()
    LaunchedEffect(vue.connecte, vue.bibliotheque) { vue.chercherConseils() }
    val nombres = mapOf(
        Rayon.Aimees to s.aimeesProposees.size, Rayon.Albums to s.albumsProposes.size,
        Rayon.PlusTard to s.ranges(Choix.PLUS_TARD).size, Rayon.Ignores to s.ranges(Choix.IGNORE).size,
    )
    Grille(m) {
        bande("recherche") { ChampRecherche(vue.demande, "Une musique à télécharger", { vue.chercherMusique() }, vue::ecrireDemande) }
        s.trouvailles?.let { t -> avis(s); return@Grille trouvailles(vue, s, t) }
        bande("rayons") {
            LazyRow(Modifier.padding(top = 8.dp).deborder(marge), contentPadding = PaddingValues(horizontal = marge), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Rayon.entries) { r ->
                    val n = nombres.getValue(r)
                    FilterChip(r == vue.rayon, { vue.rayon = r }, { Text(if (n > 0) "${r.titre} ($n)" else r.titre) })
                }
            }
        }
        avis(s)
        when (vue.rayon) {
            Rayon.Aimees -> aimees(vue, s)
            Rayon.Albums -> albums(vue, s)
            Rayon.PlusTard -> ranges(vue, s, Choix.PLUS_TARD)
            Rayon.Ignores -> ranges(vue, s, Choix.IGNORE)
        }
    }
}

private fun LazyGridScope.trouvailles(vue: Vue, s: SuiviConseils, t: Trouvailles) {
    fun lignes(liste: List<PisteDAlbum>) = items(liste, { it.conseil.cle }) { p -> LigneConseil(vue, s, p.conseil, p.present) { Telecharger(vue, p.conseil) } }
    bande("air") { Spacer(Modifier.height(8.dp)) }
    lignes(t.morceaux)
    if (t.videos.isNotEmpty()) bande("youtube") { Titre("Sur YouTube") }
    lignes(t.videos)
    patience(t.enCours, if (t.morceaux.isEmpty()) "Recherche de « ${t.texte} »" else "Recherche sur YouTube")
    t.erreurs.forEach(::panne)
    if (!t.enCours && t.erreurs.isEmpty() && t.morceaux.isEmpty() && t.videos.isEmpty()) bande("vide") { Vide(Icones.Scanner, "Rien trouvé", "Essaie avec le titre et l'artiste.") }
}

private fun LazyGridScope.patience(oui: Boolean, quoi: String) {
    if (oui) bande("patience") { Column(Modifier.padding(vertical = 12.dp)) { Discret(quoi, Modifier.padding(bottom = 8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth()) } }
}
private fun LazyGridScope.avis(s: SuiviConseils) {
    if (s.avis.isNotEmpty()) bande("avis") { Column(Modifier.padding(vertical = 8.dp)) { s.avis.forEach { Discret("$it.") } } }
}
private fun LazyGridScope.panne(erreur: String?) {
    erreur?.let { bande("panne $it") { Text("$it.", Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
}

private fun LazyGridScope.aimees(vue: Vue, s: SuiviConseils) {
    if (!vue.connecte) return bande("vide") {
        Vide(Icones.Conseils, "Google n'est pas connecté", "Les musiques que tu as likées sur YouTube apparaîtront ici.") {
            Button({ if (vue.client) vue.connecter() else vue.importerClient() }, enabled = vue.occupation == null) { Text(if (vue.client) "Se connecter" else "Importer les identifiants") }
        }
    }
    patience(s.chercheAimees, "Lecture de tes likes")
    panne(s.erreurAimees)
    if (s.aimees != null && s.aimeesProposees.isEmpty()) bande("vide") { Vide(Icones.Fait, "Rien de nouveau", "Toutes les musiques que tu as likées sont déjà là, ou ont eu ta réponse.") }
    items(s.aimeesProposees, { it.cle }) { c ->
        LigneConseil(vue, s, c) {
            BoutonIcone(Icones.Ignorer, "Ignorer") { vue.decider(c, Choix.IGNORE) }
            BoutonIcone(Icones.PlusTard, "Voir plus tard") { vue.decider(c, Choix.PLUS_TARD) }
            Telecharger(vue, c)
        }
    }
}

private fun LazyGridScope.albums(vue: Vue, s: SuiviConseils) {
    patience(s.chercheAlbums, "Recherche des albums de ta bibliothèque")
    panne(s.erreurAlbums)
    if (!s.chercheAlbums && s.albums != null && s.albumsProposes.isEmpty()) bande("vide") { Vide(Icones.Fait, "Aucun album à compléter", "Les albums dont tu n'as que quelques morceaux apparaîtront ici.") }
    items(s.albumsProposes, { it.conseil.cle }) { a -> LigneAlbum(vue, s, a.conseil) }
}

private fun LazyGridScope.ranges(vue: Vue, s: SuiviConseils, choix: Choix) {
    val liste = s.ranges(choix)
    if (liste.isEmpty()) bande("vide") {
        if (choix == Choix.PLUS_TARD) Vide(Icones.PlusTard, "Rien pour plus tard", "Ce que tu mets de côté attend ici.")
        else Vide(Icones.Ignorer, "Rien d'ignoré", "Ce que tu ignores n'est plus proposé. Tu peux changer d'avis ici.")
    }
    items(liste, { it.cle }) { c ->
        if (c.entier) LigneAlbum(vue, s, c) else LigneConseil(vue, s, c) {
            BoutonIcone(Icones.Remettre, "Proposer à nouveau") { vue.decider(c, null) }
            if (choix == Choix.PLUS_TARD) BoutonIcone(Icones.Ignorer, "Ignorer") { vue.decider(c, Choix.IGNORE) }
            Telecharger(vue, c)
        }
    }
}

@Composable
private fun Telecharger(vue: Vue, c: Conseil) = BoutonIcone(Icones.Recolte, "Télécharger", MaterialTheme.colorScheme.primary) { vue.obtenir(listOf(c)) }

/** Écouter sans télécharger : sur la pochette quand la ligne en a une, sinon un bouton comme les autres. */
@Composable
private fun Essai(vue: Vue, s: SuiviConseils, c: Conseil, surPochette: Boolean) {
    val lecture by vue.lecteur.etat.collectAsState()
    val prepare = s.essai == c.cle
    val joue = lecture.joue && lecture.courant?.conseil?.cle == c.cle
    val nom = if (prepare) "Renoncer à écouter" else if (joue) "Pause" else "Écouter"
    Box(contentAlignment = Alignment.Center) {
        if (surPochette) {
            Pochette(vue, null, 48.dp, adresse = c.image)
            // Un voile, pour que l'icône se lise sur n'importe quelle image.
            Box(Modifier.size(32.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape))
        }
        val teinte = if (surPochette) Color.White else MaterialTheme.colorScheme.primary
        if (prepare) CircularProgressIndicator(Modifier.size(24.dp), color = teinte, strokeWidth = 3.dp)
        BoutonIcone(if (joue) Icones.Pause else Icones.Lire, nom, if (prepare) Color.Transparent else teinte) { vue.essayer(c) }
    }
}

/** [present] : déjà dans la bibliothèque. [actions] : tant que rien n'est demandé ni acquis. Toucher la ligne ouvre la vidéo, ou lance le morceau une fois là. */
@Composable
private fun LigneConseil(vue: Vue, s: SuiviConseils, c: Conseil, present: File? = null, actions: @Composable RowScope.() -> Unit) {
    val acquis = present ?: s.acquis[c.cle]
    Ligne(
        c.titre, "${c.artiste}, ${duree(c.duree)}", ouvrir = acquis?.let { { vue.ecouterFichiers(listOf(it), it) } } ?: c.video?.let { { vue.voirSurYoutube(it) } },
        debut = { if (acquis == null) Essai(vue, s, c, surPochette = true) else Pochette(vue, null, 48.dp, adresse = c.image) }, erreur = s.echecs[c.cle], fin = { if (present != null) DejaLa() else Sort(s, c, acquis, actions) },
    )
}

@Composable
private fun DejaLa() = Icon(Icones.Fait, "Déjà dans la bibliothèque", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.outline)

@Composable
internal fun Sort(s: SuiviConseils, c: Conseil, acquis: File?, actions: @Composable RowScope.() -> Unit) = when {
    c.cle in s.enCours -> Box(Modifier.size(48.dp).semantics { contentDescription = "Téléchargement" }, Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
    acquis != null -> Etiquette("Ajouté", Modifier.padding(end = 8.dp), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
    else -> Row(content = actions)
}

@Composable
private fun LigneAlbum(vue: Vue, s: SuiviConseils, c: Conseil) {
    val trouve = s.albums.orEmpty().find { it.conseil.cle == c.cle }
    val presents = trouve?.pistes?.count { it.present != null || it.conseil.cle in s.acquis }
    Ligne(
        c.titre, c.artiste + (trouve?.let { ", $presents sur ${it.pistes.size}" } ?: ""), ouvrir = { vue.ouvrirAlbum(c) },
        debut = { Pochette(vue, null, 48.dp, adresse = c.image) }, fin = { Icon(Icones.Suite, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.outline) },
    )
}

@Composable
internal fun EcranAlbum(vue: Vue, m: PaddingValues) {
    val s by vue.conseiller.suivi.collectAsState()
    val trouve = s.albums.orEmpty().find { it.conseil.cle == vue.album }
    val decision = s.decisions[vue.album]
    val conseil = trouve?.conseil ?: decision?.conseil
    Grille(m, colonnes = false) {
        if (conseil == null) return@Grille item { Vide(Icones.Fait, "Album complet", "Il ne manque plus aucun de ses morceaux.") }
        val album = conseil.album!!
        val manquantes = trouve?.manquantes.orEmpty().filter { it.cle !in s.acquis }
        val aDemander = manquantes.filter { it.cle !in s.enCours }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Pochette(vue, null, if (LocalLarge.current) 160.dp else 120.dp, adresse = album.pochette ?: album.vignette)
                Column(Modifier.weight(1f)) {
                    Text(album.titre, style = MaterialTheme.typography.titleLarge)
                    Discret(listOfNotNull(album.artiste, album.annee?.toString()).joinToString())
                    trouve?.let { Discret("${it.pistes.size - manquantes.size} sur ${morceaux(it.pistes.size)}") }
                }
            }
        }
        item {
            FlowRow(Modifier.padding(top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (manquantes.isNotEmpty()) Button({ vue.obtenir(aDemander) }, enabled = aDemander.isNotEmpty()) { Text(if (trouve!!.pistes.size == manquantes.size) "Télécharger l'album" else "Compléter l'album (${manquantes.size})") }
                if (decision?.choix != Choix.PLUS_TARD) BoutonSecondaire({ vue.decider(conseil, Choix.PLUS_TARD); vue.retour() }) { Text("Plus tard") }
                if (decision?.choix != Choix.IGNORE) BoutonSecondaire({ vue.decider(conseil, Choix.IGNORE); vue.retour() }) { Text("Ignorer") }
                if (decision != null) BoutonSecondaire({ vue.decider(conseil, null); vue.retour() }) { Text("Proposer à nouveau") }
            }
        }
        avis(s)
        if (trouve == null) patience(s.chercheAlbums, "Recherche des morceaux")
        val pistes = trouve?.pistes.orEmpty()
        val presents = pistes.mapNotNull { it.present ?: s.acquis[it.conseil.cle] }
        items(pistes.size, { it }) { i ->
            val p = pistes[i]
            val fichier = p.present ?: s.acquis[p.conseil.cle]
            Ligne(
                p.conseil.titre, duree(p.conseil.duree), ouvrir = fichier?.let { { vue.ecouterFichiers(presents, it) } },
                debut = { Box(Modifier.size(32.dp), Alignment.Center) { Discret("${p.conseil.piste ?: ""}") } }, erreur = s.echecs[p.conseil.cle],
                fin = {
                    if (p.present != null) DejaLa()
                    else Sort(s, p.conseil, fichier) { Essai(vue, s, p.conseil, surPochette = false); Telecharger(vue, p.conseil) }
                },
            )
        }
    }
}
