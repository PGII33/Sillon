package sillon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sillon.*
import java.io.File

@Composable
internal fun EcranConseils(vue: Vue, m: PaddingValues) {
    val s by vue.conseiller.suivi.collectAsState()
    val catalogue by vue.catalogue.suivi.collectAsState()
    val format = LocalFormat.current
    LaunchedEffect(vue.connecte, vue.bibliotheque) { vue.chercherConseils() }
    val artistes = remember(catalogue.morceaux) { catalogue.morceaux.grouper(Classement.ARTISTE).filter { it.nom != ARTISTE_INCONNU } }
    val nombres = mapOf(
        Rayon.Aimees to s.aimeesProposees.size, Rayon.Albums to s.albumsProposes.size, Rayon.Artistes to artistes.size,
        Rayon.PlusTard to s.ranges(Choix.PLUS_TARD).size, Rayon.Ignores to s.ranges(Choix.IGNORE).size,
    )
    val t = s.trouvailles
    Preparer(vue, s, when {
        t != null -> (t.morceaux + t.videos).filter { it.present == null }.map { it.conseil }
        vue.rayon == Rayon.Aimees -> s.aimeesProposees
        vue.rayon == Rayon.PlusTard -> s.ranges(Choix.PLUS_TARD).filter { !it.entier }
        else -> emptyList()
    })
    val murs = s.trouvailles == null && (vue.rayon == Rayon.Albums || vue.rayon == Rayon.Artistes)
    Grille(m, if (murs) Colonnes.POCHETTES else if (s.trouvailles == null && vue.rayon != Rayon.Aimees) Colonnes.LIGNES else Colonnes.TABLEAU) {
        val champ = @Composable { place: Modifier -> ChampRecherche(vue, vue.demande, "Musique ou album à télécharger", place, { vue.chercherMusique() }, vue::ecrireDemande) }
        s.trouvailles?.let { t -> bande("tete") { Tete(champ) {} }; avis(s); return@Grille trouvailles(vue, s, t, format) }
        bande("tete") { Tete(champ) { place -> Puces(Rayon.entries, vue.rayon, { r -> nombres.getValue(r).let { n -> if (n > 0) "${r.titre} ($n)" else r.titre } }, place) { vue.rayon = it } } }
        avis(s)
        when (vue.rayon) {
            Rayon.Aimees -> aimees(vue, s, format)
            Rayon.Albums -> albums(vue, s, format)
            Rayon.Artistes -> artistes(vue, artistes, format)
            Rayon.PlusTard -> ranges(vue, s, Choix.PLUS_TARD)
            Rayon.Ignores -> ranges(vue, s, Choix.IGNORE)
        }
    }
}

/** L'essai des premiers de la liste sera prêt avant qu'on le demande. */
@Composable
private fun Preparer(vue: Vue, s: SuiviConseils, liste: List<Conseil>) {
    val premiers = liste.filter { it.cle !in s.acquis && it.cle !in s.enCours }.take(3)
    LaunchedEffect(premiers.map { it.cle }) { vue.preparerEssais(premiers) }
}

private fun LazyGridScope.trouvailles(vue: Vue, s: SuiviConseils, t: Trouvailles, format: Format) {
    fun lignes(liste: List<PisteDAlbum>) = items(liste, { it.conseil.cle }) { p -> LigneConseil(vue, s, p.conseil, p.present) { Telecharger(vue, p.conseil) } }
    if (t.albums.isNotEmpty()) {
        bande("albums") { Titre("Albums") }
        bande("pochettes") { Vignettes(t.albums, rangees = if (format.tableau) 1 else 2) { a, taille -> VignetteAlbum(vue, s, a, taille, artiste = true) } }
    }
    if (t.morceaux.isNotEmpty()) bande("morceaux") { Titre("Morceaux") }
    lignes(t.morceaux)
    if (t.videos.isNotEmpty()) bande("youtube") { Titre("Sur YouTube") }
    lignes(t.videos)
    patience(t.enCours, if (t.morceaux.isEmpty()) "Recherche de « ${t.texte} »" else "Recherche sur YouTube")
    t.erreurs.forEach(::panne)
    if (!t.enCours && t.erreurs.isEmpty() && t.morceaux.isEmpty() && t.videos.isEmpty() && t.albums.isEmpty()) bande("vide") { Vide(Icones.Scanner, "Rien trouvé", "Essaie avec le titre et l'artiste.") }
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

private fun LazyGridScope.aimees(vue: Vue, s: SuiviConseils, format: Format) {
    if (!vue.connecte) return bande("vide") {
        Vide(Icones.Conseils, "Google n'est pas connecté", "Les musiques que tu as likées sur YouTube apparaîtront ici.") {
            Button({ if (vue.client) vue.connecter() else vue.importerClient() }, enabled = vue.occupation == null) { Text(if (vue.client) "Se connecter" else "Importer les identifiants") }
        }
    }
    patience(s.chercheAimees, "Lecture de tes likes")
    panne(s.erreurAimees)
    if (s.aimees != null && s.aimeesProposees.isEmpty()) bande("vide") { Vide(Icones.Fait, "Rien de nouveau", "Toutes les musiques que tu as likées sont déjà là, ou ont eu ta réponse.") }
    else if (format.large) bande("air") { Spacer(Modifier.height(8.dp)) }
    items(s.aimeesProposees, { it.cle }) { c ->
        LigneConseil(vue, s, c) {
            BoutonIcone(Icones.Ignorer, "Ignorer") { vue.decider(c, Choix.IGNORE) }
            BoutonIcone(Icones.PlusTard, "Voir plus tard") { vue.decider(c, Choix.PLUS_TARD) }
            Telecharger(vue, c)
        }
    }
}

private fun LazyGridScope.albums(vue: Vue, s: SuiviConseils, format: Format) {
    patience(s.chercheAlbums, "Recherche des albums de ta bibliothèque")
    panne(s.erreurAlbums)
    if (!s.chercheAlbums && s.albums != null && s.albumsProposes.isEmpty()) bande("vide") { Vide(Icones.Fait, "Aucun album à compléter", "Les albums dont tu n'as que quelques morceaux apparaîtront ici.") }
    if (s.albumsProposes.isEmpty()) return
    bande("tri") {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Discret("${morceaux(s.albumsProposes.sumOf { it.manquantes.size })} à trouver", Modifier.weight(1f))
            Tri(TriDAlbums.entries, vue.tri, { it.nom }) { vue.tri = it }
        }
    }
    items(s.albumsProposes.trier(vue.tri), { it.conseil.cle }) { a -> if (format.large) VignetteAlbum(vue, s, a.conseil, format.vignette, artiste = true) else LigneAlbum(vue, s, a.conseil) }
}

/** Ceux de la bibliothèque. En ouvrir un cherche tout ce qu'il a sorti. */
private fun LazyGridScope.artistes(vue: Vue, artistes: List<Groupe>, format: Format) {
    if (artistes.isEmpty()) return bande("vide") { Vide(Icones.Artiste, "Aucun artiste", "Ceux de ta bibliothèque apparaîtront ici, avec les albums, EP et singles qui te manquent.") }
    bande("tri") {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Discret("Ce qui te manque, artiste par artiste", Modifier.weight(1f))
            Tri(listOf(false, true), vue.artistesParNom, { if (it) "Par nom" else "Les plus présents" }) { vue.artistesParNom = it }
        }
    }
    items(if (vue.artistesParNom) artistes else artistes.sortedByDescending { it.morceaux.size }, { it.cle }) { a ->
        val ouvrir = { vue.ouvrirArtiste(a.nom) }
        if (format.large) Vignette(a.nom, morceaux(a.morceaux.size), format.vignette, ouvrir) { Pochette(vue, a.morceaux.first().fichier, it) }
        else Ligne(a.nom, morceaux(a.morceaux.size), ouvrir = ouvrir, debut = { Pochette(vue, a.morceaux.first().fichier, 48.dp) }, fin = { Icon(Icones.Suite, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.outline) })
    }
}

/** Tout ce qu'un artiste a sorti, et ce qu'il en manque. */
@Composable
internal fun EcranArtiste(vue: Vue, m: PaddingValues) {
    val s by vue.conseiller.suivi.collectAsState()
    val format = LocalFormat.current
    val a = s.artiste ?: return
    var manques by remember(a.nom) { mutableStateOf(true) }
    var confirmer by remember { mutableStateOf(false) }
    val aDemander = a.manquantes.filter { it.cle !in s.acquis && it.cle !in s.enCours }
    if (confirmer) AlertDialog(
        onDismissRequest = { confirmer = false },
        title = { Text("Tout télécharger ?") },
        text = { Text("${morceaux(aDemander.size)} de ${a.nom}, versions live et remix compris. Chaque album, EP ou single peut aussi se télécharger à part.") },
        confirmButton = { TextButton({ vue.obtenir(aDemander); confirmer = false }) { Text("Télécharger") } },
        dismissButton = { TextButton({ confirmer = false }) { Text("Annuler") } },
    )
    fun complet(x: AlbumConseille) = x.pistes.all { it.present != null || it.conseil.cle in s.acquis }
    Grille(m, Colonnes.POCHETTES) {
        bande("tete") {
            TeteDePage(a.nom, listOf(if (a.sorties.isEmpty()) "" else "${compter(a.sorties.size, "sortie")}, ${morceaux(a.manquantes.count { it.cle !in s.acquis })} à trouver"), null) {
                Button({ confirmer = true }, enabled = aDemander.isNotEmpty() && !a.enCours) { Text("Tout télécharger" + if (aDemander.isEmpty()) "" else " (${aDemander.size})") }
                FilterChip(manques, { manques = !manques }, { Text("Seulement ce qui manque") }, Modifier.align(Alignment.CenterVertically))
            }
        }
        avis(s)
        patience(a.enCours, "Recherche des albums, EP et singles")
        panne(a.erreur)
        val montrees = a.sorties.filter { !manques || !complet(it) }
        if (!a.enCours && a.erreur == null && montrees.isEmpty()) bande("vide") { Vide(Icones.Fait, "Rien ne manque", "Tu as tout ce que Deezer connaît de ${a.nom}.") }
        for (type in TypeDeSortie.entries) {
            val liste = montrees.filter { it.album.type == type }.sortedByDescending { it.album.annee ?: 0 }
            if (liste.isEmpty()) continue
            bande(type.name) { Titre("${type.nom}${if (type == TypeDeSortie.EP) "" else "s"} (${liste.size})") }
            items(liste, { it.conseil.cle }) { x -> if (format.large) VignetteAlbum(vue, s, x.conseil, format.vignette, artiste = false) else LigneAlbum(vue, s, x.conseil, artiste = false) }
        }
    }
}

private fun LazyGridScope.ranges(vue: Vue, s: SuiviConseils, choix: Choix) {
    val liste = s.ranges(choix)
    if (liste.isEmpty()) bande("vide") {
        if (choix == Choix.PLUS_TARD) Vide(Icones.PlusTard, "Rien pour plus tard", "Ce que tu mets de côté attend ici.")
        else Vide(Icones.Ignorer, "Rien d'ignoré", "Ce que tu ignores n'est plus proposé. Tu peux changer d'avis ici.")
    } else bande("air") { Spacer(Modifier.height(8.dp)) }
    items(liste, { it.cle }) { c ->
        if (c.entier) LigneAlbum(vue, s, c) else LigneConseil(vue, s, c, enTableau = false) {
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
private fun LigneConseil(vue: Vue, s: SuiviConseils, c: Conseil, present: File? = null, enTableau: Boolean = LocalFormat.current.tableau, actions: @Composable RowScope.() -> Unit) {
    val acquis = present ?: s.acquis[c.cle]
    val ouvrir: (() -> Unit)? = acquis?.let { { vue.ecouterFichiers(listOf(it), it) } } ?: c.video?.let { { vue.voirSurYoutube(it) } }
    val image = @Composable { if (acquis == null) Essai(vue, s, c, surPochette = true) else Pochette(vue, null, 48.dp, adresse = c.image) }
    val fin = @Composable { if (present != null) DejaLa() else Sort(s, c, acquis, actions) }
    if (!enTableau) return Ligne(c.titre, "${c.artiste}, ${duree(c.duree)}", ouvrir = ouvrir, debut = image, erreur = s.echecs[c.cle], fin = fin)
    LigneDeTableau(ouvrir) {
        image()
        Column(Modifier.weight(5f)) {
            Text(c.titre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            s.echecs[c.cle]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        Discret(c.artiste, Modifier.weight(4f), lignes = 1)
        Discret(duree(c.duree), Modifier.width(64.dp))
        Box(Modifier.widthIn(min = 48.dp), Alignment.CenterEnd) { fin() }
    }
}

@Composable
private fun DejaLa() = Icon(Icones.Fait, "Déjà dans la bibliothèque", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.outline)

@Composable
internal fun Sort(s: SuiviConseils, c: Conseil, acquis: File?, actions: @Composable RowScope.() -> Unit) = when {
    c.cle in s.enCours -> Box(Modifier.size(48.dp).semantics { contentDescription = "Téléchargement" }, Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp) }
    acquis != null -> Etiquette("Ajouté", Modifier.padding(end = 8.dp), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
    else -> Row(content = actions)
}

/** Combien on en a déjà, ou null si ses pistes ne sont pas connues. */
private fun SuiviConseils.dejaLa(c: Conseil): Pair<Int, Int>? = album(c.cle)?.let { a -> a.pistes.count { it.present != null || it.conseil.cle in acquis } to a.pistes.size }
private fun Conseil.sousTitre(la: Pair<Int, Int>?, artiste: Boolean) = listOfNotNull(this.artiste.takeIf { artiste }, album?.annee?.toString()?.takeIf { !artiste }, album?.type?.takeIf { artiste && it != TypeDeSortie.ALBUM }?.nom, la?.let { "${it.first} sur ${it.second}" }).joinToString()

@Composable
private fun LigneAlbum(vue: Vue, s: SuiviConseils, c: Conseil, artiste: Boolean = true) = Ligne(
    c.titre, c.sousTitre(s.dejaLa(c), artiste), ouvrir = { vue.ouvrirAlbum(c) },
    debut = { Pochette(vue, null, 48.dp, adresse = c.image) }, fin = { Icon(Icones.Suite, null, Modifier.padding(end = 8.dp), tint = MaterialTheme.colorScheme.outline) },
)

/** La barre sous la pochette dit ce qu'on en a. */
@Composable
private fun VignetteAlbum(vue: Vue, s: SuiviConseils, c: Conseil, taille: Dp, artiste: Boolean) {
    val la = s.dejaLa(c)
    Vignette(c.titre, c.sousTitre(la, artiste), taille, { vue.ouvrirAlbum(c) }, avance = la?.takeIf { it.second > 0 }?.let { it.first.toFloat() / it.second }) { Pochette(vue, null, it, adresse = c.album?.pochette ?: c.image) }
}

@Composable
internal fun EcranAlbum(vue: Vue, m: PaddingValues) {
    val s by vue.conseiller.suivi.collectAsState()
    val c = vue.album ?: return
    val trouve = s.album(c.cle)
    // Trouvé par son nom ou mis de côté, ses pistes restent à chercher. Un album complété quitte les conseils : on les reprend aussi.
    LaunchedEffect(c.cle, trouve == null) { if (trouve == null) vue.chargerAlbum(c) }
    val decision = s.decisions[c.cle]
    val format = LocalFormat.current
    Preparer(vue, s, trouve?.manquantes.orEmpty())
    Grille(m, Colonnes.TABLEAU) {
        val album = trouve?.album ?: c.album!!
        val pistes = trouve?.pistes.orEmpty()
        val manquantes = trouve?.manquantes.orEmpty().filter { it.cle !in s.acquis }
        val aDemander = manquantes.filter { it.cle !in s.enCours }
        val presents = pistes.mapNotNull { it.present ?: s.acquis[it.conseil.cle] }
        bande("tete") {
            TeteDePage(
                album.titre, listOfNotNull(listOfNotNull(album.artiste, album.type.takeIf { it != TypeDeSortie.ALBUM }?.nom, album.annee?.toString()).joinToString(), trouve?.let { "${presents.size} sur ${morceaux(pistes.size)}" }),
                { Pochette(vue, null, it, adresse = album.pochette ?: album.vignette) },
            ) {
                if (manquantes.isNotEmpty()) Button({ vue.obtenir(aDemander) }, enabled = aDemander.isNotEmpty()) { Text(if (presents.isEmpty()) "Télécharger l'album" else "Compléter l'album (${manquantes.size})") }
                else if (presents.isNotEmpty()) Button({ vue.ecouterFichiers(presents, presents.first()) }) { Text("Écouter") }
                val proposable = trouve == null || manquantes.isNotEmpty()
                if (proposable && decision?.choix != Choix.PLUS_TARD) BoutonSecondaire({ vue.decider(trouve?.conseil ?: c, Choix.PLUS_TARD); vue.retour() }) { Text("Plus tard") }
                if (proposable && decision?.choix != Choix.IGNORE) BoutonSecondaire({ vue.decider(trouve?.conseil ?: c, Choix.IGNORE); vue.retour() }) { Text("Ignorer") }
                if (decision != null) BoutonSecondaire({ vue.decider(c, null); vue.retour() }) { Text("Proposer à nouveau") }
            }
        }
        avis(s)
        if (trouve == null) patience(c.cle in s.charges || s.chercheAlbums, "Recherche des morceaux")
        items(pistes.size, { "p$it" }) { i ->
            val p = pistes[i]
            val fichier = p.present ?: s.acquis[p.conseil.cle]
            val ouvrir = fichier?.let { { vue.ecouterFichiers(presents, it) } }
            val numero = @Composable { Box(Modifier.size(32.dp), Alignment.Center) { Discret("${p.conseil.piste ?: ""}") } }
            val fin = @Composable {
                if (p.present != null) DejaLa()
                else Sort(s, p.conseil, fichier) { Essai(vue, s, p.conseil, surPochette = false); Telecharger(vue, p.conseil) }
            }
            if (!format.tableau) Ligne(p.conseil.titre, duree(p.conseil.duree), ouvrir = ouvrir, debut = numero, erreur = s.echecs[p.conseil.cle], fin = fin)
            else LigneDeTableau(ouvrir) {
                numero()
                Column(Modifier.weight(1f)) {
                    Text(p.conseil.titre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    s.echecs[p.conseil.cle]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                }
                Discret(duree(p.conseil.duree), Modifier.width(64.dp))
                Box(Modifier.widthIn(min = 96.dp), Alignment.CenterEnd) { fin() }
            }
        }
    }
}
