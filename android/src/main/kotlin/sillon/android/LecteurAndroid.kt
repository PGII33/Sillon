package sillon.android

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import sillon.EtatLecteur
import sillon.Lecteur
import sillon.Morceau
import java.io.File

/** Porte la lecture, écran éteint ou appli fermée. Media3 s'occupe de la notification, de l'écran verrouillé, du casque et des autres applis qui jouent du son. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LecteurService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).setChannelName(R.string.lecture).build().apply { setSmallIcon(R.drawable.notification) })
        val son = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        val lecteur = ExoPlayer.Builder(this).setAudioAttributes(son, true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK)
            // Un essai se charge vite jusqu'au bout : changer de réseau en route ne le coupe pas.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMsForStreaming(TOUT_MS, TOUT_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS).build()).build()
        lecteur.addListener(object : Player.Listener {
            /** Un fichier illisible ou disparu n'arrête pas la file. */
            override fun onPlayerError(error: PlaybackException) { if (lecteur.hasNextMediaItem()) { lecteur.seekToNextMediaItem(); lecteur.prepare() } }
        })
        val ouvrir = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, lecteur).setSessionActivity(ouvrir).setCallback(object : MediaSession.Callback {
            /** Le chemin du morceau voyage dans son identifiant, l'adresse d'un essai à côté. Une autre appli ne peut faire lire qu'un fichier de la bibliothèque. */
            override fun onAddMediaItems(session: MediaSession, demandeur: MediaSession.ControllerInfo, morceaux: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> {
                val dossier = (application as SillonApp).espace.bibliotheque
                return Futures.immediateFuture(
                    morceaux.filter { demandeur.packageName == packageName || dossier != null && File(it.mediaId).normalize().startsWith(dossier) }
                        .map { it.buildUpon().setUri(it.requestMetadata.mediaUri?.takeIf { demandeur.packageName == packageName } ?: Uri.fromFile(File(it.mediaId))).build() }.toMutableList(),
                )
            }
        }).build()
    }

    private companion object { const val TOUT_MS = 30 * 60_000 }

    override fun onGetSession(demandeur: MediaSession.ControllerInfo) = session

    /** Appli balayée : la musique continue si elle joue, sinon plus rien ne reste. */
    override fun onTaskRemoved(intent: Intent?) { if (session?.player?.let { it.playWhenReady && it.mediaItemCount > 0 } != true) stopSelf() }

    override fun onDestroy() { session?.run { player.release(); release() }; session = null; super.onDestroy() }
}

/** Télécommande de [LecteurService] pour l'interface. À n'utiliser que sur le fil principal. */
class LecteurAndroid(private val contexte: Context) : Lecteur {
    override val etat = MutableStateFlow(EtatLecteur())
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var connexion: ListenableFuture<MediaController>? = null
    private var suivi: Job? = null

    /** Le service démarre à la première demande. */
    private fun avec(action: MediaController.() -> Unit) {
        val c = connexion ?: MediaController.Builder(contexte, SessionToken(contexte, ComponentName(contexte, LecteurService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) { connexion = null; suivi?.cancel(); etat.value = EtatLecteur() }
            }).buildAsync().also { nouvelle ->
                connexion = nouvelle
                nouvelle.addListener({ runCatching { nouvelle.get() }.onSuccess { ecouter(it) }.onFailure { connexion = null; etat.update { it.copy(erreur = "Le lecteur n'a pas démarré") } } }, ContextCompat.getMainExecutor(contexte))
            }
        c.addListener({ runCatching { c.get() }.onSuccess(action) }, ContextCompat.getMainExecutor(contexte))
    }

    private fun ecouter(m: MediaController) {
        m.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                publier(m)
                if (!events.contains(Player.EVENT_IS_PLAYING_CHANGED)) return
                suivi?.cancel()
                if (m.isPlaying) suivi = portee.launch { while (true) { delay(500); publier(m) } }
            }
            override fun onPlayerError(error: PlaybackException) = etat.update { it.copy(charge = false, erreur = "Lecture impossible : ${it.courant?.titre}") }
        })
    }

    private fun publier(m: MediaController) = etat.update {
        if (m.mediaItemCount == 0) it.copy(joue = false)
        else it.copy(
            index = m.currentMediaItemIndex, joue = m.playWhenReady && m.playbackState != Player.STATE_ENDED && m.playbackState != Player.STATE_IDLE, position = m.currentPosition,
            charge = it.file.getOrNull(m.currentMediaItemIndex)?.adresse != null && m.playbackState == Player.STATE_BUFFERING,
            duree = m.duration.takeIf { d -> d != C.TIME_UNSET } ?: ((it.file.getOrNull(m.currentMediaItemIndex)?.duree ?: 0) * 1000L),
        )
    }

    override fun jouer(file: List<Morceau>, depart: Int) {
        etat.value = EtatLecteur(file, depart, joue = true, charge = file[depart].adresse != null, duree = file[depart].duree * 1000L)
        avec {
            setMediaItems(file.map { x ->
                MediaItem.Builder().setMediaId(x.fichier.path).setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(x.adresse?.let(Uri::parse)).build())
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(x.titre).setArtist(x.artiste).setAlbumTitle(x.album).setArtworkUri(x.conseil?.image?.let(Uri::parse)).build()).build()
            }, depart, 0)
            prepare(); play()
        }
    }

    override fun basculer() = avec {
        if (playWhenReady && playbackState != Player.STATE_ENDED) return@avec pause()
        if (playbackState == Player.STATE_ENDED) seekToDefaultPosition()
        if (playbackState == Player.STATE_IDLE) prepare()
        play()
    }
    override fun suivant() = avec { seekToNextMediaItem() }
    override fun precedent() = avec { if (currentPosition > Lecteur.DEBUT_MS) seekTo(0) else seekToPreviousMediaItem() }
    override fun aller(position: Long) = avec { seekTo(position) }
    override fun choisir(index: Int) = avec { seekToDefaultPosition(index); prepare(); play() }
    override fun fermer() { avec { stop(); clearMediaItems() }; etat.value = EtatLecteur() }
}
