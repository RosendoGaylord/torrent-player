package webtor.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal data class OnlineDownloadProgress(val id: String, val bytes: Long, val total: Long, val speed: Long)

/** Process-wide owner; private staging is excluded from Android backup. */
internal object OnlineDownloadRuntime {
    @Volatile private var repository: OnlineDownloadJobs? = null
    private val updates = MutableStateFlow<OnlineDownloadProgress?>(null)
    val progress = updates.asStateFlow()
    private val messages = MutableStateFlow<String?>(null)
    val message = messages.asStateFlow()
    fun setMessage(value: String?) { messages.value = value }
    val workerLock = Mutex()
    val storageLock = Mutex()
    val phase = MutableStateFlow<String?>(null)
    val estimatedTotal = MutableStateFlow<Pair<String, Long>?>(null)
    val saving = MutableStateFlow<String?>(null)
    @Synchronized fun jobs(context: Context): OnlineDownloadJobs =
        repository ?: OnlineDownloadJobs(File(context.applicationContext.noBackupFilesDir, "online-downloads"))
            .also { repository = it }
    fun update(value: OnlineDownloadProgress?) { updates.value = value }
    fun start(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, OnlineDownloadService::class.java).setAction("run"))
    }
    fun pause(context: Context) {
        context.startService(Intent(context, OnlineDownloadService::class.java).setAction("pause"))
    }
    fun readyFile(context: Context, job: OnlineDownloadJob): File? {
        val q = jobs(context)
        if (q.list().none { it.id == job.id && it.state == DownloadJobState.READY }) return null
        return File(q.directory(job.id), "media." + job.choice.primary.format.extension)
            .takeIf { it.isFile && it.length() > 0 }
    }
}

/** User-started, non-sticky dataSync service. A timeout pauses work rather than restarting it. */
class OnlineDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = AtomicBoolean(false)
    private val transport = AtomicReference<OnlineDownloadHttpTransport?>(null)
    private var worker: Job? = null
    private var destroyed = false
    private val rate = AtomicLong(0)
    private val notifications by lazy { getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Online downloads", NotificationManager.IMPORTANCE_LOW))
    }
    private fun notification(progress: OnlineDownloadProgress? = null): Notification {
        val pause = PendingIntent.getService(this, 3107,
            Intent(this, OnlineDownloadService::class.java).setAction("pause"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val launch = PendingIntent.getActivity(this, 3108,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("CineTor · Online downloads")
            .setContentText(progress?.let { android.text.format.Formatter.formatFileSize(this, it.bytes) + " downloaded" } ?: "Preparing download")
            .setContentIntent(launch).setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100, progress?.takeIf { it.total > 0 }?.let { (it.bytes.toDouble() / it.total * 100).toInt().coerceIn(0, 100) } ?: 0, progress == null || progress.total <= 0)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Pause", pause).build())
            .build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "pause") {
            running.set(false); transport.get()?.cancel()
            if (worker == null) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != "run") { if (worker == null) stopSelf(); return START_NOT_STICKY }
        if (worker != null) return START_NOT_STICKY
        try { startForeground(NOTIFICATION, notification()) }
        catch (_: RuntimeException) { stopSelf(); return START_NOT_STICKY }
        val options = OnlineDownloadOptions.read(this)
        val wifi = OnlineDownloadWifi(this)
        val network = if (options.wifiOnly) wifi.current() else null
        if (options.wifiOnly && network == null) {
            OnlineDownloadRuntime.setMessage("Wi-Fi-only: connect to validated Wi-Fi without VPN/proxy, then Start or Resume.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        OnlineDownloadRuntime.setMessage(null)
        running.set(true)
        fun networkAllowed() = network == null || wifi.isAllowed(network)
        fun refreshRate() {
            // Main-thread snapshot of the online player only; no changes to player state.
            val session = OnlinePlaybackOwner.active
            val playback = if (session == null || !session.wantsPlayback ||
                (!session.isVisible && !session.backgroundPlayback)) OnlineDownloadRate.Playback.IDLE
                else if (session.loading) OnlineDownloadRate.Playback.BUFFERING else OnlineDownloadRate.Playback.PLAYING
            rate.set(OnlineDownloadRate.effectiveBytes(options.limitKiB, options.prioritizePlayback, playback))
        }
        refreshRate()
        worker = scope.launch {
            val monitor = launch {
                while (running.get()) {
                    if (!networkAllowed()) {
                        OnlineDownloadRuntime.setMessage("Wi-Fi connection changed. Download paused; use Resume when ready.")
                        running.set(false); transport.get()?.cancel()
                        break
                    }
                    refreshRate()
                    delay(400)
                }
            }
            try {
                withContext(Dispatchers.IO) {
                    OnlineDownloadRuntime.workerLock.withLock {
                        val q = OnlineDownloadRuntime.jobs(applicationContext)
                        while (running.get() && q.list().any { it.state == DownloadJobState.QUEUED }) {
                            val root = noBackupFilesDir
                            // Conservatively reserve output-sized staging space plus 128 MiB.
                            val limit = minOf(32L * 1024 * 1024 * 1024, (root.usableSpace - 128L * 1024 * 1024) / 2)
                            if (limit <= 0) {
                                OnlineDownloadRuntime.setMessage("Not enough free storage to start a download.")
                                break
                            }
                            if (!networkAllowed()) { OnlineDownloadRuntime.setMessage("Waiting for Wi-Fi. Use Start or Resume."); break }
                            val boundClient = network?.let { wifi.client(it) }
                            val http = OnlineDownloadHttpTransport({ boundClient ?: AppDns.onlineClient() }, { rate.get() }, { running.get() && networkAllowed() })
                            transport.set(http)
                            if (!running.get()) http.cancel()
                            var lastTime = SystemClock.elapsedRealtime()
                            var lastBytes = 0L
                            // Preserve aggregate rate/priority behavior: parallel only with both caps disabled.
                            val parallel = options.limitKiB == 0 && !options.prioritizePlayback
                            OnlineDownloadRuntime.phase.value = null
                            OnlineDownloadRuntime.estimatedTotal.value = null
                            val runner = OnlineDownloadRunner(q, http, OnlineDownloadMediaAssembler, parallel) { stage, detail ->
                                if (stage == "transfer" && detail.startsWith("elapsedMs=")) OnlineDownloadRuntime.phase.value = "Processing"
                                android.util.Log.i("CineTorDownload", "$stage: $detail")
                            }
                            runner.estimate = { id, total -> OnlineDownloadRuntime.estimatedTotal.value = id to total }
                            try {
                                val result = runner.runNext(limit, NewPipeMediaProvider::downloadCatalog, { running.get() && networkAllowed() }) { id, bytes, total ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastTime >= 1000 || bytes == total) {
                                        val received = http.received.get()
                                        val speed = ((received - lastBytes).toDouble() * 1000 /
                                            (now - lastTime).coerceAtLeast(1)).toLong()
                                        val p = OnlineDownloadProgress(id, bytes, total, speed)
                                        OnlineDownloadRuntime.update(p)
                                        notifications.notify(NOTIFICATION, notification(p))
                                        lastTime = now; lastBytes = received
                                    }
                                }
                                if (result == null) break
                                if (result.state == DownloadJobState.READY) {
                                    OnlineDownloadRuntime.saving.value = result.id
                                    try {
                                        OnlineDownloadRuntime.storageLock.withLock {
                                            OnlineDownloadStorage.publish(applicationContext, result)
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) {
                                        OnlineDownloadRuntime.setMessage("Download complete. Automatic save unavailable; use Save in Library.")
                                    } finally { OnlineDownloadRuntime.saving.value = null }
                                }
                                OnlineDownloadRuntime.phase.value = null
                                if (!networkAllowed()) {
                                    OnlineDownloadRuntime.setMessage("Wi-Fi connection changed. Use Resume when ready.")
                                    break
                                }
                            } finally {
                                android.util.Log.i("CineTorDownload", http.summary())
                                transport.compareAndSet(http, null)
                                http.cancel()
                                boundClient?.connectionPool?.evictAll()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { OnlineDownloadRuntime.setMessage("Download stopped. Check network and storage, then try again.") }
            finally {
                monitor.cancel()
                OnlineDownloadRuntime.update(null)
                OnlineDownloadRuntime.phase.value = null
                OnlineDownloadRuntime.estimatedTotal.value = null
                OnlineDownloadRuntime.saving.value = null
                running.set(false)
                worker = null
                if (!destroyed) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        running.set(false)
        transport.get()?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        destroyed = true
        running.set(false)
        transport.get()?.cancel()
        scope.cancel()
        super.onDestroy()
    }
    companion object {
        private const val CHANNEL = "online_downloads"
        private const val NOTIFICATION = 3106
    }
}
