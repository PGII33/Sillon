package sillon.android

import android.Manifest
import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import sillon.*
import sillon.ui.Plateforme
import sillon.ui.Vue
import java.io.File

/** Porte ce qui doit survivre aux écrans : la récolte et l'état de l'interface. */
class SillonApp : Application(), Plateforme {
    val espace by lazy {
        val musique = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        Espace(File(filesDir, "config"), File(filesDir, "donnees"), parDefaut = File(musique, "Sillon"))
    }
    private val outils by lazy { OutilsAndroid(this) }
    val atelier by lazy { Atelier(espace, outils) }
    val etabli by lazy { Etabli(espace, outils) }
    val conseiller by lazy { Conseiller(espace, outils, Catalogue(espace, outils)) }
    override val lecteur by lazy { LecteurAndroid(this) }
    override val misesAJour by lazy { VersionsAndroid.pour(this)?.let(::MisesAJour) }
    val vue by lazy { Vue(espace, atelier, etabli, conseiller, this) }
    /** L'écran visible, seul capable d'ouvrir un sélecteur de fichiers. */
    var ecran: MainActivity? = null
    var ecranVisible = false

    /** Quand on quitte l'appli et que rien ne tourne, une version prête s'installe sans déranger. */
    fun installerEnPartant() {
        val m = misesAJour ?: return
        if (m.suivi.value.prete && vue.reglages.majSeule && vue.calme && !lecteur.etat.value.joue && VersionsAndroid.discrete(this)) vue.installerMaj()
    }

    // ---- Fichiers

    override val accesFichiers = MutableStateFlow(false)

    fun relireAcces() {
        accesFichiers.value = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    override fun demanderAcces() {
        val ecran = ecran ?: return
        if (Build.VERSION.SDK_INT >= 30) ecran.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else ecran.demanderFichiers()
    }

    override suspend fun choisirDossier() = ecran?.choisirDossier()
    override suspend fun choisirJson() = ecran?.choisirJson()

    // ---- Travail de fond

    override fun recolter(toutReessayer: Boolean) {
        ecran?.demanderNotifications()
        startForegroundService(Intent(this, RecolteService::class.java).putExtra(RecolteService.TOUT_REESSAYER, toutReessayer))
    }

    /** Sans service visible, Android gèle l'appli dès que le navigateur passe devant. */
    override suspend fun <T> enFond(message: String, action: () -> T): T {
        ecran?.demanderNotifications()
        return RecolteService.garderEveille(this, message, action)
    }

    override fun decoder(image: ByteArray, cote: Int): ImageBitmap {
        val mesure = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, mesure)
        // Android ne réduit que par puissances de deux.
        val reduction = Integer.highestOneBit((minOf(mesure.outWidth, mesure.outHeight) / cote).coerceAtLeast(1))
        return BitmapFactory.decodeByteArray(image, 0, image.size, BitmapFactory.Options().apply { inSampleSize = reduction }).asImageBitmap()
    }

    override fun ouvrir(url: String) = startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    override val programmerQuotidienne: ((Boolean) -> Unit) = { active ->
        val planificateur = getSystemService(JobScheduler::class.java)
        if (!active) planificateur.cancel(RecolteQuotidienne.ID)
        else planificateur.schedule(
            JobInfo.Builder(RecolteQuotidienne.ID, ComponentName(this, RecolteQuotidienne::class.java))
                .setPeriodic(24 * 60 * 60_000L)
                .setRequiresCharging(true)
                .setRequiredNetwork(
                    NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        // Un VPN par-dessus le Wi-Fi convient aussi.
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                )
                .setPersisted(true).build(),
        )
    }
}
