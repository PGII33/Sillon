package sillon.android

import android.Manifest
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.CompletableDeferred
import sillon.ThemeVoulu
import sillon.ui.App
import java.io.File

class MainActivity : ComponentActivity() {
    private val app get() = application as SillonApp
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { app.relireAcces() }
    private val dossier = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { rendre(it) }
    private val document = registerForActivityResult(ActivityResultContracts.OpenDocument()) { rendre(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BackHandler(enabled = app.vue.peutRevenir) { app.vue.retour() }
            val sombre = when (app.vue.reglages.theme) { ThemeVoulu.SYSTEME -> isSystemInDarkTheme(); ThemeVoulu.CLAIR -> false; ThemeVoulu.SOMBRE -> true }
            // Les icônes du système restent lisibles sur le thème choisi.
            LaunchedEffect(sombre) { SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { sombre }.let { enableEdgeToEdge(it, it) } }
            App(app.vue)
        }
    }

    override fun onStart() { super.onStart(); app.ecranVisible = true }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) { app.ecranVisible = false; if (choix == null) app.installerEnPartant() } }
    override fun onResume() { super.onResume(); app.ecran = this; app.relireAcces() }
    override fun onDestroy() { if (app.ecran === this) app.ecran = null; super.onDestroy() }

    fun demanderFichiers() = permission.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    fun demanderNotifications() { if (Build.VERSION.SDK_INT >= 33) permission.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }

    private suspend fun <T> demander(selecteur: ActivityResultLauncher<T>, entree: T): Uri? {
        choix?.complete(null)
        return CompletableDeferred<Uri?>().also { choix = it; selecteur.launch(entree) }.await()
    }

    suspend fun choisirJson(): String? = demander(document, arrayOf("application/json", "application/octet-stream", "text/plain"))
        ?.let { app.contentResolver.openInputStream(it)?.use { flux -> flux.readBytes().decodeToString() } }

    /** Le sélecteur rend « primary:Music/Sillon » ou « 1234-ABCD:Musique » : on en déduit le vrai chemin, dont ffmpeg a besoin. */
    suspend fun choisirDossier(): File? = demander(dossier, null)?.let {
        val (volume, chemin) = DocumentsContract.getTreeDocumentId(it).split(':', limit = 2).let { p -> p[0] to p.getOrElse(1) { "" } }
        File(if (volume == "primary") "/storage/emulated/0" else "/storage/$volume", chemin)
    }

    private companion object {
        /** Survit à une rotation pendant le choix. */
        var choix: CompletableDeferred<Uri?>? = null
        fun rendre(uri: Uri?) { choix?.complete(uri); choix = null }
    }
}
