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
import java.util.concurrent.atomic.AtomicReference

internal data class OnlineDownloadProgress(val id: String, val bytes: Long, val total: Long, val speed: Long)

/** Process-wide owner; private staging is excluded from Android backup. */
internal object OnlineDownloadRuntime {
    @Volatile private var repository: OnlineDownloadJobs? = null
    private val updates = MutableStateFlow<OnlineDownloadProgress?>(null)
    val progress = updates.asStateFlow()
    val workerLock = Mutex()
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
        running.set(true)
        worker = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    OnlineDownloadRuntime.workerLock.withLock {
                        val q = OnlineDownloadRuntime.jobs(applicationContext)
                        while (running.get() && q.list().any { it.state == DownloadJobState.QUEUED }) {
                            val root = noBackupFilesDir
                            // Conservatively reserve output-sized staging space plus 128 MiB.
                            val limit = minOf(32L * 1024 * 1024 * 1024, (root.usableSpace - 128L * 1024 * 1024) / 2)
                            if (limit <= 0) break
                            val http = OnlineDownloadHttpTransport()
                            transport.set(http)
                            if (!running.get()) http.cancel()
                            var lastTime = 0L
                            var lastBytes = 0L
                            val runner = OnlineDownloadRunner(q, http, OnlineDownloadMediaAssembler)
                            try {
                                val result = runner.runNext(limit, NewPipeMediaProvider::downloadCatalog, { running.get() }) { id, bytes, total ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastTime >= 1000) {
                                        val speed = if (lastTime == 0L || bytes < lastBytes) 0L else
                                            ((bytes - lastBytes).toDouble() * 1000 / (now - lastTime)).toLong()
                                        val p = OnlineDownloadProgress(id, bytes, total, speed)
                                        OnlineDownloadRuntime.update(p)
                                        notifications.notify(NOTIFICATION, notification(p))
                                        lastTime = now; lastBytes = bytes
                                    }
                                }
                                if (result == null) break
                            } finally {
                                transport.compareAndSet(http, null)
                                http.cancel()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Queue remains available; never crash the playback process. */ }
            finally {
                OnlineDownloadRuntime.update(null)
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
