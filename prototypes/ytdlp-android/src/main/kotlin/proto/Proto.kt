// PROTOTYPE JETABLE. Tout sort dans logcat, étiquette PROTO.
package proto

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import android.util.Log
import android.widget.TextView
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

fun dire(s: String) = s.lines().filter { it.isNotBlank() }.forEach { Log.i("PROTO", it) }

class Ecran : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(TextView(this).apply { text = "Voir logcat, étiquette PROTO"; textSize = 20f; setPadding(48, 200, 48, 48) })
        startForegroundService(Intent(this, Recolte::class.java).putExtras(intent))
    }
}

class Recolte : Service() {
    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("r", "Récolte", NotificationManager.IMPORTANCE_LOW))
        startForeground(
            1,
            Notification.Builder(this, "r").setContentTitle("Récolte").setSmallIcon(android.R.drawable.stat_sys_download).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        val urls = i?.getStringExtra("urls")?.split(",") ?: listOf("https://www.youtube.com/watch?v=jNQXAC9IVRw")
        val maj = i?.getBooleanExtra("maj", false) ?: false
        val verrou = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sillon:proto").apply { acquire(30 * 60_000L) }
        thread {
            try {
                etape("init") { YoutubeDL.init(this); FFmpeg.getInstance().init(this) }
                version()
                if (maj) {
                    etape("mise à jour") { dire("MAJ ${YoutubeDL.updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE)}") }
                    version()
                }
                if (i?.getBooleanExtra("lot", false) == true) telecharger(urls) else urls.forEach { telecharger(listOf(it)) }
                dire("FINI")
            } catch (e: Throwable) {
                dire("ECHEC ${e.stackTraceToString()}")
            } finally {
                verrou.release()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun version() = etape("version") {
        dire("yt-dlp " + YoutubeDL.execute(YoutubeDLRequest(emptyList<String>()).addOption("--version"), null, null).out.trim())
    }

    private fun telecharger(urls: List<String>) = etape("téléchargement de ${urls.size} morceau(x)") {
        val dossier = File(getExternalFilesDir(null), "morceaux").apply { mkdirs() }
        val r = YoutubeDLRequest(urls)
            .addOption("--cache-dir", File(cacheDir, "yt-dlp").path)
            .addOption("-v")
            // Évite le calcul JavaScript (32 à 46 s par morceau avec QuickJS). Repli : sans cette option.
            .addOption("--extractor-args", "youtube:player_client=visionos")
            .addOption("-f", "bestaudio")
            .addOption("-x")
            .addOption("--no-playlist")
            .addOption("--force-overwrites")
            .addOption("-o", "${dossier.path}/%(id)s.%(ext)s")
        val debut = SystemClock.elapsedRealtime()
        val rep = YoutubeDL.execute(r, null) { _, _, l -> if ("%" !in l) dire("+${SystemClock.elapsedRealtime() - debut} ms ${l.take(110)}") }
        dire(rep.err.lines().filter { "WARNING" in it || "ERROR" in it }.joinToString("\n"))
        dossier.listFiles()?.forEach { dire("FICHIER ${it.name} ${it.length()} octets") }
    }

    private fun etape(nom: String, f: () -> Unit) {
        val t = SystemClock.elapsedRealtime()
        f()
        dire("ETAPE $nom : ${SystemClock.elapsedRealtime() - t} ms, écran allumé=${getSystemService(PowerManager::class.java).isInteractive}")
    }
}
