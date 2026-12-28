package sillon.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import sillon.*
import java.io.File

/** Télécharge l'APK publié sur GitHub et le confie à l'installateur d'Android, qui vérifie qu'il porte la même signature. */
class VersionsAndroid(private val app: SillonApp) : SourceDeVersions {
    private val github = VersionsGitHub(File(app.noBackupFilesDir, "versions"), "-${Build.SUPPORTED_ABIS.first()}.apk")

    override fun derniere(): Version? { github.oublier(Version.ACTUELLE); return github.derniere() }
    override fun preparer(version: Version, avance: (Float) -> Unit) = github.telecharger(version, avance)
    /** Un APK pèse plus de 100 Mo. */
    override val libre: Boolean get() = !app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    override fun installer(version: Version) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            throw MiseAJourImpossible("Autorise Sillon à installer des applis, puis recommence")
        }
        val apk = github.fichier(version)
        val installateur = app.packageManager.packageInstaller
        val demande = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName); setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        installateur.mySessions.forEach { runCatching { installateur.abandonSession(it.sessionId) } }
        val id = installateur.createSession(demande)
        installateur.openSession(id).use { session ->
            session.openWrite("sillon", 0, apk.length()).use { sortie -> apk.inputStream().use { it.copyTo(sortie) }; session.fsync(sortie) }
            val suite = PendingIntent.getBroadcast(app, 3, Intent(app, SuiteInstallation::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(suite.intentSender)
        }
    }

    companion object {
        /** Sans question d'Android : l'appli peut alors s'en charger seule. */
        fun discrete(contexte: Context) = Build.VERSION.SDK_INT >= 31 && contexte.packageManager.canRequestPackageInstalls()
        /** Une version de développement n'a pas la signature des versions publiées : elle ne se met pas à jour. */
        fun pour(app: SillonApp): VersionsAndroid? = if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) null else VersionsAndroid(app)
    }
}

/** Ce que répond l'installateur : une question pour l'utilisateur, ou un refus. En cas de succès, l'appli est déjà arrêtée. */
class SuiteInstallation : BroadcastReceiver() {
    override fun onReceive(contexte: Context, intent: Intent) {
        val app = contexte.applicationContext as SillonApp
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val question = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                // Appli fermée entre-temps : la question attendra la prochaine demande.
                if (app.ecranVisible) question?.let { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> app.misesAJour?.refuser("Cette version n'a pas la même signature : désinstalle Sillon, puis installe-la")
            PackageInstaller.STATUS_FAILURE_STORAGE -> app.misesAJour?.refuser("Pas assez de place pour installer")
            else -> app.misesAJour?.refuser("Installation refusée : ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }
}
