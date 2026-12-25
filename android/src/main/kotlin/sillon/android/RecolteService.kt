package sillon.android

import android.app.*
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Garde l'appli active, écran éteint compris, pendant une récolte, un travail sur la bibliothèque ou une connexion par le navigateur. */
class RecolteService : Service() {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as SillonApp
    private var recolte = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        montrer(intent?.getStringExtra(MESSAGE) ?: "Récolte")
        when {
            intent == null -> arreterSiInutile()
            intent.action == ARRETER -> { toutArreter(); arreterSiInutile() }
            // Le travail tourne ailleurs, le service ne fait que tenir l'appli éveillée.
            intent.hasExtra(MESSAGE) -> { suivreTravaux(); arreterSiInutile() }
            !recolte -> recolter(intent.getBooleanExtra(TOUT_REESSAYER, false))
        }
        return START_NOT_STICKY
    }

    private fun toutArreter() { app.atelier.arreter(); app.etabli.arreter(); app.conseiller.arreter() }

    private var etabli: Job? = null
    private var conseils: Job? = null
    /** Ce que font l'établi et le conseiller, dans la notification. */
    private fun suivreTravaux() {
        if (etabli == null) etabli = portee.launch {
            app.etabli.suivi.collect { s ->
                val travail = s.travail
                if (travail != null && !recolte && enAttente.get() > 0) {
                    montrer(s.total?.let { "$travail : ${s.fait} sur $it" } ?: travail, Progres(s.fait, s.total))
                    delay(500)
                }
            }
        }
        if (conseils == null) conseils = portee.launch {
            app.conseiller.suivi.collect { s ->
                if (s.enCours.isNotEmpty() && !recolte && enAttente.get() > 0 && app.etabli.suivi.value.travail == null) {
                    montrer(s.etape ?: "Téléchargement : ${s.fait} sur ${s.total}", Progres(s.fait, s.total.takeIf { _ -> s.etape == null }))
                    delay(500)
                }
            }
        }
    }

    private fun recolter(toutReessayer: Boolean) {
        recolte = true
        val verrou = tenirEveille(this)
        val notification = portee.launch { app.atelier.suivi.collect { if (it.enCours) montrer(resume(it), Progres(it.sorts.size, it.total.takeIf { _ -> it.etape == null })); delay(500) } }
        thread(name = "récolte") {
            try { app.atelier.recolter(toutReessayer = toutReessayer) } finally {
                if (verrou.isHeld) verrou.release()
                portee.launch { notification.cancel(); recolte = false; arreterSiInutile() }
            }
        }
    }

    private fun arreterSiInutile() {
        if (!recolte && enAttente.get() == 0) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    }

    /** Android 15 limite ces services à 6 heures par jour. La prochaine récolte reprendra la suite. */
    override fun onTimeout(startId: Int, fgsType: Int) { toutArreter(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() { portee.cancel(); super.onDestroy() }

    private class Progres(val fait: Int, val total: Int?)

    private fun montrer(texte: String, progres: Progres? = null) {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CANAL, "Travail en cours", NotificationManager.IMPORTANCE_LOW))
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CANAL).setSmallIcon(R.drawable.notification).setContentTitle(texte)
            .setContentIntent(ouvrir).setOngoing(true).setOnlyAlertOnce(true)
        if (progres != null) {
            notification.setProgress(progres.total ?: 0, progres.fait, progres.total == null)
            val arreter = PendingIntent.getService(this, 1, Intent(this, RecolteService::class.java).setAction(ARRETER), PendingIntent.FLAG_IMMUTABLE)
            notification.addAction(Notification.Action.Builder(null, "Arrêter", arreter).build())
        }
        startForeground(1, notification.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun resume(s: sillon.Suivi) = when {
        s.question != null -> "Une vidéo attend ton avis"
        s.etape != null -> s.etape!!
        else -> "${s.sorts.size} sur ${s.total}"
    }

    companion object {
        const val TOUT_REESSAYER = "tout réessayer"
        private const val MESSAGE = "message"
        private const val ARRETER = "arreter"
        private const val CANAL = "travail"
        private const val DUREE_MAX = 6 * 60 * 60_000L
        private val enAttente = AtomicInteger()

        /** Écran éteint, le processeur s'arrêterait sans ce verrou, même avec un service visible. */
        private fun tenirEveille(contexte: Context) = contexte.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sillon:travail").apply { setReferenceCounted(false); acquire(DUREE_MAX) }

        suspend fun <T> garderEveille(contexte: Context, message: String, action: () -> T): T {
            enAttente.incrementAndGet()
            fun prevenir() = contexte.startForegroundService(Intent(contexte, RecolteService::class.java).putExtra(MESSAGE, message))
            prevenir()
            val verrou = tenirEveille(contexte)
            try {
                return runInterruptible(Dispatchers.IO) { action() }
            } finally {
                if (verrou.isHeld) verrou.release()
                enAttente.decrementAndGet()
                // Le service, déjà au premier plan, relit le compte et s'arrête s'il ne sert plus.
                runCatching { prevenir() }
            }
        }
    }
}

/**
 * Récolte quotidienne, en Wi-Fi et en charge. Android l'arrête au bout de quelques minutes et la relance plus tard :
 * chaque passage reprend où le précédent s'est arrêté.
 */
class RecolteQuotidienne : JobService() {
    override fun onStartJob(parametres: JobParameters): Boolean {
        val app = application as SillonApp
        app.relireAcces()
        if (!app.accesFichiers.value || !app.espace.connecte || app.espace.sources.toutes().isEmpty()) return false
        thread(name = "récolte quotidienne") {
            val finie = app.atelier.recolter(seule = true)
            jobFinished(parametres, !finie)
        }
        return true
    }

    override fun onStopJob(parametres: JobParameters): Boolean { (application as SillonApp).atelier.arreter(); return true }

    companion object { const val ID = 1 }
}
