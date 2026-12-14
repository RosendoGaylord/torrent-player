package webtor.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.MediaMetadata
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/** Non-exported, user-started foreground service for the existing online session.
 * The platform MediaSession survives replacement of individual Media3 source attempts. */
@androidx.annotation.OptIn(UnstableApi::class)
class OnlineBackgroundService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var owner: OnlinePlaybackSession? = null
    private var session: MediaSession? = null
    private var signature: String? = null
    private var idleSince: Long? = null
    private var savedAt = 0L
    private var stopping = false

    private val tick = object : Runnable {
        override fun run() {
            if (stopping) return
            val current = owner
            if (current == null || OnlinePlaybackOwner.active !== current || !current.backgroundPlayback) {
                stopSelf()
                return
            }
            update(current)
            val now = SystemClock.elapsedRealtime()
            val idle = !current.wantsPlayback || current.error != null ||
                (!current.loading && (current.player == null || current.player?.playbackState == Player.STATE_ENDED))
            if (idle) {
                val since = idleSince ?: now.also { idleSince = it }
                if (now - since >= OnlineBackgroundPolicy.IDLE_SERVICE_MS) {
                    current.persistQueue()
                    stopSelf()
                    return
                }
            } else idleSince = null
            if (!current.isVisible && now - savedAt >= 15_000L) {
                current.persistQueue()
                savedAt = now
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Online playback", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "CineTor background media controls"; setShowBadge(false) })
        session = MediaSession(this, "CineTorOnline").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = command(PLAY)
                override fun onPause() = command(PAUSE)
                override fun onSkipToNext() = command(NEXT)
                override fun onSkipToPrevious() = command(PREVIOUS)
                override fun onStop() = command(STOP)
                override fun onSeekTo(pos: Long) {
                    owner?.takeIf { OnlinePlaybackOwner.active === it }?.seek(pos)
                }
            }, handler)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = OnlinePlaybackOwner.active
        val requested = intent?.getStringExtra("session")
        if (current == null || requested != current.sessionId || !current.backgroundPlayback) {
            // A cancelled foreground start still has to complete its Android start contract.
            // Never replace an already active session because of a stale notification action.
            if (owner == null || OnlinePlaybackOwner.active !== owner) {
                if (intent?.action == START) runCatching {
                    val notice = Notification.Builder(this, CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_media_play)
                        .setContentTitle("CineTor").setContentText("Stopping online playback").build()
                    if (Build.VERSION.SDK_INT >= 29)
                        startForeground(NOTIFICATION_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                    else startForeground(NOTIFICATION_ID, notice)
                }
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }
        if (intent?.action == START) {
            try {
                owner = current
                stopping = false
                session?.setSessionActivity(openPlayer(current))
                session?.isActive = true
                val notice = notification(current)
                if (Build.VERSION.SDK_INT >= 29)
                    startForeground(NOTIFICATION_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                else startForeground(NOTIFICATION_ID, notice)
                signature = null
                idleSince = null
                current.serviceStarted()
                handler.removeCallbacks(tick)
                handler.post(tick)
            } catch (_: Exception) {
                current.serviceFailed()
                stopSelf(startId)
            }
        } else if (owner === current) {
            command(intent?.action.orEmpty())
        } else stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun command(action: String) {
        val current = owner?.takeIf { OnlinePlaybackOwner.active === it && it.backgroundPlayback } ?: return
        when (action) {
            PLAY -> current.playPause(true)
            PAUSE -> current.playPause(false)
            NEXT -> current.next()
            PREVIOUS -> current.previous()
            STOP -> {
                current.playPause(false)
                current.persistQueue()
                // Stop background audio without destroying a visible watch page.
                if (current.isVisible) current.setBackground(false)
                else OnlinePlaybackOwner.close(current)
                stopSelf()
                return
            }
        }
        update(current)
    }

    private fun openPlayer(current: OnlinePlaybackSession): PendingIntent =
        PendingIntent.getActivity(this, 15500,
            Intent(this, OnlinePlaybackActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("queueSession", current.sessionId)
                .putExtra("resumeQueue", true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(current: OnlinePlaybackSession, name: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, OnlineBackgroundService::class.java)
            .setAction(name).putExtra("session", current.sessionId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun notificationSignature(current: OnlinePlaybackSession): String =
        listOf(current.title, current.wantsPlayback, current.loading, current.error != null,
            current.player?.isPlaying, current.player?.playbackState).joinToString("|")

    private fun notification(current: OnlinePlaybackSession): Notification {
        val toggle = if (current.wantsPlayback) PAUSE else PLAY
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
        session?.sessionToken?.let { style.setMediaSession(it) }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(current.title.take(200))
            .setContentText(if (current.loading) "Preparing online stream" else "CineTor · Online playback")
            .setContentIntent(openPlayer(current))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(current.wantsPlayback)
            .setDeleteIntent(action(current, STOP, 15504))
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous, "Previous", action(current, PREVIOUS, 15501)).build())
            .addAction(Notification.Action.Builder(
                if (toggle == PAUSE) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (toggle == PAUSE) "Pause" else "Play", action(current, toggle, 15502)).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_next, "Next", action(current, NEXT, 15503)).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", action(current, STOP, 15504)).build())
            .setStyle(style).build()
    }

    private fun update(current: OnlinePlaybackSession) {
        val player = current.player
        val state = when {
            current.error != null -> PlaybackState.STATE_ERROR
            current.loading -> PlaybackState.STATE_BUFFERING
            player?.isPlaying == true -> PlaybackState.STATE_PLAYING
            player?.playbackState == Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
            else -> PlaybackState.STATE_PAUSED
        }
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_STOP
        if (player?.isCurrentMediaItemSeekable == true) actions = actions or PlaybackState.ACTION_SEEK_TO
        session?.setPlaybackState(PlaybackState.Builder().setActions(actions).setState(state,
            current.currentPosition.coerceAtLeast(0L), if (player?.isPlaying == true) current.speed else 0f,
            SystemClock.elapsedRealtime()).build())
        val key = notificationSignature(current)
        if (signature != key) {
            signature = key
            val metadata = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, current.title.take(200))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "CineTor Online")
            player?.duration?.takeIf { it > 0L }?.let { metadata.putLong(MediaMetadata.METADATA_KEY_DURATION, it) }
            session?.setMetadata(metadata.build())
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(current))
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) owner?.onMemoryPressure()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        owner?.let { OnlinePlaybackOwner.close(it) }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopping = true
        handler.removeCallbacksAndMessages(null)
        val current = owner
        owner = null
        if (current != null && OnlinePlaybackOwner.active === current) current.serviceStopped()
        session?.isActive = false
        session?.release()
        session = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "cinetor_online_playback"
        const val NOTIFICATION_ID = 15590
        const val START = "webtor.app.ONLINE_START"
        const val PLAY = "webtor.app.ONLINE_PLAY"
        const val PAUSE = "webtor.app.ONLINE_PAUSE"
        const val NEXT = "webtor.app.ONLINE_NEXT"
        const val PREVIOUS = "webtor.app.ONLINE_PREVIOUS"
        const val STOP = "webtor.app.ONLINE_STOP"
    }
}
