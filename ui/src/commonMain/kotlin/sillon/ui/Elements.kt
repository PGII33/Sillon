package sillon.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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

/**
 * Comment ranger une liste. [UNE] : une colonne à largeur lisible. [LIGNES] : des lignes, sur autant de colonnes que possible.
 * [TABLEAU] : des lignes sur toute la largeur si elle suffit aux colonnes d'un tableau, sinon comme [LIGNES]. [POCHETTES] : un mur de pochettes sur grand écran, sinon comme [LIGNES].
 */
internal enum class Colonnes { UNE, LIGNES, TABLEAU, POCHETTES }

@Composable
internal fun Grille(marges: PaddingValues, colonnes: Colonnes = Colonnes.LIGNES, contenu: LazyGridScope.() -> Unit) {
    val f = LocalFormat.current
    val etat = rememberLazyGridState()
    val pochettes = colonnes == Colonnes.POCHETTES && f.large
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            when {
                pochettes -> GridCells.Fixed(f.colonnes)
                colonnes == Colonnes.UNE || colonnes == Colonnes.TABLEAU && f.tableau -> GridCells.Fixed(1)
                else -> GridCells.Adaptive(minOf(328.dp, f.contenu - f.marge * 2))
            },
            Modifier.fillMaxSize(), etat,
            contentPadding = PaddingValues(f.marge, marges.calculateTopPadding() + 8.dp, if (colonnes == Colonnes.UNE) maxOf(f.marge, f.contenu - f.marge - 760.dp) else f.marge, marges.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (pochettes) Format.ECART else 32.dp), content = contenu,
        )
        Ascenseur(etat, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = marges.calculateTopPadding() + 4.dp, bottom = marges.calculateBottomPadding() + 4.dp, end = 2.dp))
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

/** Pochette, titre et détail, l'un sous l'autre. [avance] : part déjà là, de 0 à 1. */
@Composable
internal fun Vignette(titre: String, detail: String?, taille: Dp, ouvrir: () -> Unit, modifier: Modifier = Modifier, etiquette: String? = null, avance: Float? = null, action: String? = null, pochette: @Composable (Dp) -> Unit) =
    Column(modifier.width(taille).padding(bottom = 16.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = action, role = Role.Button, onClick = ouvrir)) {
        Box {
            pochette(taille)
            etiquette?.let { Etiquette(it, Modifier.align(Alignment.BottomStart).padding(8.dp)) }
        }
        if (avance != null) LinearProgressIndicator({ avance }, Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp), gapSize = 0.dp, drawStopIndicator = {})
        Text(titre, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Discret(detail ?: "", lignes = 1)
    }

/** Quelques pochettes : une rangée qui défile sur téléphone, [rangees] rangées entières sur grand écran. */
@Composable
internal fun <T> Vignettes(liste: List<T>, rangees: Int, vignette: @Composable (T, Dp) -> Unit) {
    val f = LocalFormat.current
    if (!f.large) LazyRow(Modifier.deborder(f.marge), contentPadding = PaddingValues(horizontal = f.marge), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(liste.size) { vignette(liste[it], f.vignette) } }
    else Column { liste.take(rangees * f.colonnes).chunked(f.colonnes).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(Format.ECART)) { r.forEach { vignette(it, f.vignette) } } } }
}

/** Choix côte à côte : ils défilent sur téléphone, passent à la ligne sur grand écran. */
@Composable
internal fun <T> Puces(choix: List<T>, actuel: T, nom: (T) -> String, modifier: Modifier = Modifier, choisir: (T) -> Unit) {
    val puce = @Composable { c: T -> FilterChip(c == actuel, { choisir(c) }, { Text(nom(c)) }) }
    if (LocalFormat.current.large) FlowRow(modifier, Arrangement.spacedBy(8.dp)) { choix.forEach { puce(it) } }
    else LazyRow(modifier.deborder(marge), contentPadding = PaddingValues(horizontal = marge), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(choix.size) { puce(choix[it]) } }
}

/** Champ de recherche et choix en tête d'une liste : sur la même ligne quand la place le permet. */
@Composable
internal fun Tete(champ: @Composable (Modifier) -> Unit, puces: @Composable (Modifier) -> Unit) =
    if (LocalFormat.current.tableau) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) { champ(Modifier.width(340.dp)); puces(Modifier.weight(1f)) }
    else Column { champ(Modifier.fillMaxWidth()); puces(Modifier.padding(top = 8.dp)) }

/** Ordre d'une liste : ce qui sert, et les autres au toucher. */
@Composable
internal fun <T> Tri(choix: List<T>, actuel: T, nom: (T) -> String, icone: ImageVector = Icones.Trier, role: String = "Trier", choisir: (T) -> Unit) = Box {
    var ouvert by remember { mutableStateOf(false) }
    TextButton({ ouvert = true }, contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) { Icon(icone, role, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(nom(actuel)) }
    DropdownMenu(ouvert, { ouvert = false }) {
        choix.forEach { c -> DropdownMenuItem({ Text(nom(c)) }, { ouvert = false; choisir(c) }, trailingIcon = { if (c == actuel) Icon(Icones.Fait, "Choisi", tint = MaterialTheme.colorScheme.primary) }) }
    }
}

/** Haut d'un album ou d'un artiste : les actions sont à côté de la pochette quand la place le permet, dessous sinon. */
@Composable
internal fun TeteDePage(titre: String, details: List<String>, pochette: (@Composable (Dp) -> Unit)?, actions: @Composable FlowRowScope.() -> Unit) {
    val f = LocalFormat.current
    val boutons = @Composable { FlowRow(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp), content = actions) }
    Column(Modifier.padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (f.large) 28.dp else 16.dp)) {
            pochette?.invoke(if (f.tableau) 208.dp else if (f.large) 160.dp else 120.dp)
            Column(Modifier.weight(1f)) {
                Text(titre, style = if (f.tableau) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                details.forEach { Discret(it, lignes = 2) }
                if (f.large) boutons()
            }
        }
        if (!f.large) boutons()
    }
}

/** Noms des colonnes d'un tableau, au-dessus de ses lignes. */
@Composable
internal fun NomsDeColonnes(contenu: @Composable RowScope.() -> Unit) = Column {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically, contenu)
    HorizontalDivider(Modifier.padding(bottom = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
/** Ligne d'un tableau. Les largeurs doivent suivre [NomsDeColonnes]. */
@Composable
internal fun LigneDeTableau(ouvrir: (() -> Unit)?, contenu: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (ouvrir != null) Modifier.clickable(role = Role.Button, onClick = ouvrir) else Modifier).heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 6.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically, contenu,
)
