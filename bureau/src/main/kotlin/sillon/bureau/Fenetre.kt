package sillon.bureau

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.singleWindowApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Surface
import sillon.*
import sillon.ui.App
import sillon.ui.Plateforme
import sillon.ui.Vue
import sillon.ui.raccourci
import java.awt.Dimension
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager
import kotlin.concurrent.thread

/** La même police que sur Android, que la fenêtre apporte avec elle. */
internal val ROBOTO = FontFamily(
    Font("polices/Roboto-Regular.ttf", FontWeight.Normal), Font("polices/Roboto-Medium.ttf", FontWeight.Medium), Font("polices/Roboto-Bold.ttf", FontWeight.Bold),
)

internal class Bureau(private val atelier: Atelier, override val lecteur: Lecteur, override val misesAJour: MisesAJour? = null) : Plateforme {
    override val accesFichiers = MutableStateFlow(true)
    override fun demanderAcces() {}
    override fun recolter(toutReessayer: Boolean) { thread(name = "récolte") { atelier.recolter(toutReessayer = toutReessayer) } }
    override fun ouvrir(url: String) = ouvrirNavigateur(url)
    override suspend fun choisirDossier() = choisir("Dossier de musique", JFileChooser.DIRECTORIES_ONLY)
    override suspend fun choisirJson() = choisir("Identifiants Google (JSON)", JFileChooser.FILES_ONLY)?.readText()
    override suspend fun <T> enFond(message: String, action: () -> T): T = runInterruptible(Dispatchers.IO) { action() }
    override val programmerQuotidienne: ((Boolean) -> Unit)? = null

    override fun decoder(image: ByteArray, cote: Int): ImageBitmap {
        val entiere = Image.makeFromEncoded(image)
        if (maxOf(entiere.width, entiere.height) <= cote) return entiere.toComposeImageBitmap()
        val echelle = (cote.toFloat() / minOf(entiere.width, entiere.height)).coerceAtMost(1f)
        val (l, h) = (entiere.width * echelle).toInt() to (entiere.height * echelle).toInt()
        return Surface.makeRasterN32Premul(l, h).use { s ->
            s.canvas.drawImageRect(entiere, Rect.makeWH(entiere.width.toFloat(), entiere.height.toFloat()), Rect.makeWH(l.toFloat(), h.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
            s.makeImageSnapshot().toComposeImageBitmap()
        }
    }

    private fun choisir(titre: String, mode: Int): File? = JFileChooser().run {
        dialogTitle = titre
        fileSelectionMode = mode
        if (showOpenDialog(null) == JFileChooser.APPROVE_OPTION) selectedFile else null
    }
}

internal fun ouvrirFenetre(espace: Espace) {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val outils = object : Outils {
        override val telechargeur = YtDlp()
        override val audio = Ffmpeg()
    }
    val atelier = Atelier(espace, outils)
    val vue = Vue(espace, atelier, Etabli(espace, outils), Conseiller(espace, outils, Catalogue(espace, outils)), Bureau(atelier, LecteurPc(), VersionsNix.duPaquet(espace.donnees)?.let { it.oublier(Version.ACTUELLE); MisesAJour(it) }))
    singleWindowApplication(WindowState(size = DpSize(1240.dp, 800.dp)), title = "Sillon", onKeyEvent = vue::raccourci) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(360, 480) }
        val devant = LocalWindowInfo.current.isWindowFocused
        // Le bureau change parfois de thème avec l'heure : on relit quand la fenêtre revient.
        val sombre by produceState<Boolean?>(remember { themeSombre() }, devant) { value = withContext(Dispatchers.IO) { themeSombre() } }
        App(vue, ROBOTO, sombre ?: isSystemInDarkTheme())
    }
}
