package sillon.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---- Mots

internal fun compter(n: Int, un: String, plusieurs: String = un + "s") = if (n < 2) "$n $un" else "$n $plusieurs"
internal fun morceaux(n: Int) = compter(n, "morceau", "morceaux")

private val HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRANCE)
private val JOUR = DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE)
private val JOUR_ANNEE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE)

internal fun Instant.jour(): LocalDate = atZone(ZoneId.systemDefault()).toLocalDate()
internal fun LocalDate.enMots(): String {
    val aujourdhui = LocalDate.now()
    return when {
        this == aujourdhui -> "Aujourd'hui"
        this == aujourdhui.minusDays(1) -> "Hier"
        year == aujourdhui.year -> "Le " + JOUR.format(this)
        else -> "Le " + JOUR_ANNEE.format(this)
    }
}
internal fun Instant.enMots() = "${jour().enMots()} à ${HEURE.format(atZone(ZoneId.systemDefault()))}"

/** Ce qu'on peut dire d'un morceau d'après sa place, « Artiste/Album/01 Titre », sans l'ouvrir. */
internal class Nom(val titre: String, val dossier: String?)
internal fun Vue.chemin(f: File): String = (bibliotheque?.let { f.relativeToOrSelf(it) } ?: f).path
internal fun Vue.nom(f: File): Nom {
    val dossiers = File(chemin(f)).parentFile?.path?.split(File.separatorChar).orEmpty().filter { it.isNotEmpty() }
    val titre = if (dossiers.size > 1) f.nameWithoutExtension.replace(Regex("""^\d{1,3}[ ._-]+(?=\S)"""), "") else f.nameWithoutExtension
    return Nom(titre, dossiers.joinToString(", ").ifEmpty { null })
}

/** [secondes] en « 3:07 ». */
internal fun duree(secondes: Int) = if (secondes < 3600) "%d:%02d".format(secondes / 60, secondes % 60) else "%d:%02d:%02d".format(secondes / 3600, secondes / 60 % 60, secondes % 60)

// ---- Pochettes

/** Garde en mémoire les dernières images montrées. L'absence de pochette est retenue aussi. */
class Pochettes(private val lire: (File) -> ByteArray?, private val lireAdresse: (String) -> ByteArray?, private val decoder: (ByteArray, Int) -> ImageBitmap) {
    private class Trouvee(val image: ImageBitmap?)
    private data class Cle(val fichier: String, val modifie: Long, val cote: Int)
    private val memoire = object : LinkedHashMap<Cle, Trouvee>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Cle, Trouvee>) = size > 160
    }
    /** ffmpeg est lancé pour chaque image : pas trop à la fois. */
    private val places = Semaphore(3)

    private fun cle(f: File, cote: Int) = Cle(f.path, f.lastModified(), cote)
    suspend fun du(morceau: File, cote: Int) = garder(cle(morceau, cote)) { lire(morceau) }
    suspend fun de(image: File, cote: Int) = garder(cle(image, cote)) { image.takeIf { it.exists() }?.readBytes() }

    suspend fun a(adresse: String, cote: Int) = garder(Cle(adresse, 0, cote)) { lireAdresse(adresse) }

    private suspend fun garder(cle: Cle, lire: () -> ByteArray?): ImageBitmap? {
        synchronized(memoire) { memoire[cle] }?.let { return it.image }
        return places.withPermit {
            withContext(Dispatchers.IO) { runCatching { lire()?.let { decoder(it, cle.cote) } }.getOrNull() }
        }.also { synchronized(memoire) { memoire[cle] = Trouvee(it) } }
    }
}

/** Pochette de [morceau], ou [image] ou celle du web à [adresse] si elles sont données. Sans image, une note. */
@Composable
internal fun Pochette(vue: Vue, morceau: File?, taille: Dp, modifier: Modifier = Modifier, image: File? = null, decrite: String? = null, adresse: String? = null) {
    val cote = if (taille > 160.dp) 800 else if (taille > 64.dp) 400 else 160
    val trouvee by produceState<ImageBitmap?>(null, morceau, image, adresse, cote) {
        value = if (image != null) vue.pochettes.de(image, cote) else if (adresse != null) vue.pochettes.a(adresse, cote) else morceau?.let { vue.pochettes.du(it, cote) }
    }
    val forme = RoundedCornerShape(if (taille > 64.dp) 12.dp else 6.dp)
    Box(modifier.size(taille).clip(forme).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
        trouvee?.let { Image(it, decrite, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icones.Note, null, Modifier.size(taille * 0.42f), tint = MaterialTheme.colorScheme.outline)
    }
}

// ---- Texte et lignes

@Composable
internal fun Discret(texte: String, modifier: Modifier = Modifier, lignes: Int = Int.MAX_VALUE) =
    Text(texte, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = lignes, overflow = TextOverflow.Ellipsis)

@Composable
internal fun Etiquette(texte: String, modifier: Modifier = Modifier, fond: Color = MaterialTheme.colorScheme.tertiaryContainer, encre: Color = MaterialTheme.colorScheme.onTertiaryContainer) =
    Text(texte, modifier.clip(RoundedCornerShape(6.dp)).background(fond).padding(horizontal = 8.dp, vertical = 3.dp), color = encre, style = MaterialTheme.typography.labelMedium, maxLines = 1)

/** Ligne de liste : une image ou une icône, un titre, un détail, une [erreur] s'il y a lieu, et ce qu'on peut en faire. */
@Composable
internal fun Ligne(
    titre: String, detail: String? = null, modifier: Modifier = Modifier, ouvrir: (() -> Unit)? = null, lignesDetail: Int = 1, erreur: String? = null,
    debut: (@Composable () -> Unit)? = null, fin: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (ouvrir != null) Modifier.clickable(role = Role.Button, onClick = ouvrir) else Modifier)
            .heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        debut?.invoke()
        Column(Modifier.weight(1f)) {
            Text(titre, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            detail?.let { Discret(it, lignes = lignesDetail) }
            erreur?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        fin?.invoke()
    }
}

@Composable
internal fun IconeLigne(icone: ImageVector, couleur: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Box(Modifier.size(48.dp), Alignment.Center) { Icon(icone, null, tint = couleur) }

@Composable
internal fun Titre(texte: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) =
    Row(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(texte, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        action?.invoke()
    }

/** Bloc teinté en tête d'écran : où on en est, et la chose à faire. */
@Composable
internal fun Bloc(modifier: Modifier = Modifier, fond: Color = MaterialTheme.colorScheme.surfaceContainerHigh, encre: Color = MaterialTheme.colorScheme.onSurface, contenu: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.fillMaxWidth(), RoundedCornerShape(16.dp), fond, encre) { Column(Modifier.padding(16.dp), content = contenu) }

/** Écran sans contenu : pourquoi, et comment en avoir. */
@Composable
internal fun Vide(icone: ImageVector, titre: String, detail: String, action: (@Composable () -> Unit)? = null) =
    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icone, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
        Text(titre, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(detail, Modifier.padding(top = 4.dp).widthIn(max = 420.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action?.let { Box(Modifier.padding(top = 20.dp)) { it() } }
    }

/** Liste en une ou plusieurs colonnes selon la place. [colonnes] faux : toujours une seule, à largeur lisible. */
@Composable
internal fun Grille(marges: PaddingValues, colonnes: Boolean = true, contenu: LazyGridScope.() -> Unit) {
    val bord = marge
    Box(Modifier.fillMaxSize(), Alignment.TopStart) {
        LazyVerticalGrid(
            if (colonnes) GridCells.Adaptive(328.dp) else GridCells.Fixed(1),
            Modifier.widthIn(max = if (colonnes) 1160.dp else 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(bord, marges.calculateTopPadding() + 8.dp, bord, marges.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp), content = contenu,
        )
    }
}
internal fun LazyGridScope.bande(cle: Any? = null, contenu: @Composable () -> Unit) = item(cle, span = { GridItemSpan(maxLineSpan) }) { contenu() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoutonIcone(icone: ImageVector, nom: String, teinte: Color = LocalContentColor.current, action: () -> Unit) =
    TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below), { PlainTooltip { Text(nom) } }, rememberTooltipState()) {
        IconButton(action) { Icon(icone, nom, tint = teinte) }
    }

/** À côté du bouton principal : même forme, sans remplissage, mais aussi lisible. */
@Composable
internal fun BoutonSecondaire(action: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contenu: @Composable RowScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    OutlinedButton(action, modifier, enabled, colors = ButtonDefaults.outlinedButtonColors(contentColor = c.primary), border = BorderStroke(1.dp, if (enabled) c.outline else c.outlineVariant), content = contenu)
}

/** Laisse une rangée défiler jusqu'aux bords de l'écran, à travers les marges de la grille. */
internal fun Modifier.deborder(marge: Dp) = layout { mesurable, contraintes ->
    val m = marge.roundToPx()
    val place = mesurable.measure(contraintes.copy(minWidth = contraintes.maxWidth + 2 * m, maxWidth = contraintes.maxWidth + 2 * m))
    layout(contraintes.maxWidth, place.height) { place.place(-m, 0) }
}
internal val marge: Dp @Composable get() = if (LocalLarge.current) 24.dp else 16.dp
