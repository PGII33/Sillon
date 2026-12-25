package sillon.bureau

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.singleWindowApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runInterruptible
import sillon.*
import sillon.ui.App
import sillon.ui.Plateforme
import sillon.ui.Vue
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager
import kotlin.concurrent.thread

private class Bureau(private val atelier: Atelier) : Plateforme {
    override val accesFichiers = MutableStateFlow(true)
    override fun demanderAcces() {}
    override fun recolter(toutReessayer: Boolean) { thread(name = "récolte") { atelier.recolter(toutReessayer = toutReessayer) } }
    override fun ouvrir(url: String) = ouvrirNavigateur(url)
    override suspend fun choisirDossier() = choisir("Dossier de musique", JFileChooser.DIRECTORIES_ONLY)
    override suspend fun choisirJson() = choisir("Identifiants Google (JSON)", JFileChooser.FILES_ONLY)?.readText()
    override suspend fun <T> enFond(message: String, action: () -> T): T = runInterruptible(Dispatchers.IO) { action() }
    override val programmerQuotidienne: ((Boolean) -> Unit)? = null

    override fun decoder(image: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(image).toComposeImageBitmap()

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
    val vue = Vue(espace, atelier, Etabli(espace, outils), Bureau(atelier))
    singleWindowApplication(WindowState(size = DpSize(760.dp, 800.dp)), title = "Sillon") { App(vue) }
}
