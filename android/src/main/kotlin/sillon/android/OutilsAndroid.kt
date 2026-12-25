package sillon.android

import android.content.Context
import android.media.MediaScannerConnection
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import sillon.*
import java.io.File

/**
 * yt-dlp et ffmpeg de youtubedl-android, lancés par le cœur comme sur PC.
 * La bibliothèque ne sert qu'à les déballer et à mettre yt-dlp à jour.
 */
class OutilsAndroid(private val contexte: Context) : Outils {
    private val binaires = contexte.applicationInfo.nativeLibraryDir
    private val base = File(contexte.noBackupFilesDir, YoutubeDL.baseName)
    private val paquets = File(base, "packages")
    private val environnement = mapOf(
        "LD_LIBRARY_PATH" to "$paquets/python/usr/lib:$paquets/ffmpeg/usr/lib",
        "SSL_CERT_FILE" to "$paquets/python/usr/etc/tls/cert.pem",
        "PYTHONHOME" to "$paquets/python/usr",
        "HOME" to "$paquets/python/usr",
        "PATH" to "${System.getenv("PATH")}:$binaires",
        "TMPDIR" to contexte.cacheDir.path,
    )

    override val telechargeur = YtDlp(
        Programme(
            listOf(
                "$binaires/libpython.so", "$base/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}",
                "--ffmpeg-location", "$binaires/libffmpeg.so", "--js-runtimes", "quickjs:$binaires/libqjs.so",
                "--cache-dir", File(contexte.cacheDir, "yt-dlp").path,
            ),
            environnement,
        ),
    )
    override val audio = Ffmpeg(Programme(listOf("$binaires/libffmpeg.so"), environnement), Programme(listOf("$binaires/libffprobe.so"), environnement))

    /** ffmpeg emprunte des bibliothèques à celles de yt-dlp : les deux se déballent ensemble. */
    override fun preparerAudio() {
        YoutubeDL.init(contexte)
        FFmpeg.init(contexte)
    }

    override fun preparer(etape: (String) -> Unit): String? {
        preparerAudio()
        // YouTube change souvent : on suit les versions de yt-dlp, sans interroger GitHub plus d'une fois par jour.
        val memoire = contexte.getSharedPreferences("sillon", Context.MODE_PRIVATE)
        val maintenant = System.currentTimeMillis()
        if (maintenant - memoire.getLong(VERIFIE, 0) in 0 until JOUR) return null
        etape("Mise à jour de yt-dlp")
        return try {
            YoutubeDL.updateYoutubeDL(contexte)
            memoire.edit().putLong(VERIFIE, maintenant).apply()
            null
        } catch (e: Exception) {
            "yt-dlp n'a pas pu être mis à jour (${(e.cause ?: e).message}), la version présente est utilisée"
        }
    }

    /** Tient les lecteurs de musique au courant. */
    override fun change(fichier: File) = MediaScannerConnection.scanFile(contexte, arrayOf(fichier.path), null, null)

    private companion object {
        const val VERIFIE = "yt-dlp vérifié"
        const val JOUR = 24 * 60 * 60_000L
    }
}
