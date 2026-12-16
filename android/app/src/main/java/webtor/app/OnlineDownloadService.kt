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
import java.util.concurrent.ConcurrentHashMap

internal data class OnlineDownloadProgress(val id: String, val bytes: Long, val total: Long, val speed: Long)

/** Process-wide owner; private staging is excluded from Android backup. */
internal object OnlineDownloadRuntime {
    @Volatile private var repository: OnlineDownloadJobs? = null
    data class Live(val sample: OnlineDownloadProgress? = null, val estimate: Long? = null,
        val processing: Boolean = false, val graph: List<Long> = emptyList())
    private val updates = MutableStateFlow<Map<String, Live>>(emptyMap())
    val live = updates.asStateFlow()
    @Synchronized fun change(id: String, transform: (Live) -> Live) {
        val old = updates.value
        updates.value = old + (id to transform(old[id] ?: Live()))
    }
    @Synchronized fun clear(id: String) { updates.value = updates.value - id }
    private val messages = MutableStateFlow<String?>(null)
    val message = messages.asStateFlow()
    fun setMessage(value: String?) { messages.value = value }
    val workerLock = Mutex()
    val storageLock = Mutex()
    val saving = MutableStateFlow<String?>(null)
    @Synchronized fun jobs(context: Context): OnlineDownloadJobs =
        repository ?: OnlineDownloadJobs(File(context.applicationContext.noBackupFilesDir, "online-downloads"))
            .also { repository = it }
    fun start(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, OnlineDownloadService::class.java).setAction("run"))
    }
    fun pause(context: Context, id: String) {
        context.startService(Intent(context, OnlineDownloadService::class.java).setAction("pause").putExtra("id", id))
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
    private class Lane {
        val paused = AtomicBoolean()
        @Volatile var http: OnlineDownloadHttpTransport? = null
        fun pause() { paused.set(true); http?.cancel() }
    }
    private val lanes = ConcurrentHashMap<String, Lane>()
    private lateinit var budget: DownloadBudget
    private val pendingStart = AtomicBoolean()
    private fun stopDownloads() {
        running.set(false)
        lanes.values.forEach { it.pause() }
    }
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
            val id = intent.getStringExtra("id")
            if (id == null) {
                pendingStart.set(false)
                stopDownloads()
            } else lanes[id]?.pause()
            if (worker == null) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != "run") { if (worker == null) stopSelf(); return START_NOT_STICKY }
        if (worker != null) {
            pendingStart.set(true)
            return START_NOT_STICKY
        }
        return startQueue()
    }
    private fun startQueue(): Int {
        try { startForeground(NOTIFICATION, notification()) }
        catch (_: RuntimeException) { stopSelf(); return START_NOT_STICKY }
        val options = OnlineDownloadOptions.read(this)
        val capacity = options.simultaneous
        budget = DownloadBudget(capacity)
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
                        pendingStart.set(false)
                        stopDownloads()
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
                        coroutineScope {
                            while (running.get()) {
                                pendingStart.set(false)
                                val limit = minOf(32L * 1024 * 1024 * 1024,
                                    (noBackupFilesDir.usableSpace - 128L * 1024 * 1024) / (2L * capacity))
                                if (limit <= 0) {
                                    OnlineDownloadRuntime.setMessage("Not enough free storage to start a download.")
                                    break
                                }
                                if (!networkAllowed()) break
                                val job = if (lanes.size < capacity) q.claim(capacity, lanes.keys.toSet()) else null
                                if (job == null) {
                                    if (lanes.isEmpty() && q.list().none { it.state == DownloadJobState.QUEUED }) break
                                    delay(200)
                                    continue
                                }
                                val lane = Lane()
                                lanes[job.id] = lane
                                launch(start = CoroutineStart.UNDISPATCHED) {
                                    try {
                                        yield()
                                        val bound = network?.let { wifi.client(it) }
                                        try {
                                            download(q, job, limit, lane, bound, ::networkAllowed)
                                        } finally { bound?.connectionPool?.evictAll() }
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) {
                                        android.util.Log.i("CineTorDownload", "worker=" + e.javaClass.simpleName)
                                    } finally {
                                        try {
                                            if (q.list().any { it.id == job.id && it.state == DownloadJobState.RUNNING })
                                                q.change(job.id, DownloadJobState.PAUSED)
                                        } finally {
                                            OnlineDownloadRuntime.clear(job.id)
                                            lanes.remove(job.id, lane)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { OnlineDownloadRuntime.setMessage("Download stopped. Check network and storage, then try again.") }
            finally {
                monitor.cancel()
                running.set(false)
                worker = null
                if (!destroyed && pendingStart.getAndSet(false)) {
                    startQueue()
                } else if (!destroyed) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }
    private suspend fun download(q: OnlineDownloadJobs, job: OnlineDownloadJob, limit: Long,
        lane: Lane, bound: okhttp3.OkHttpClient?, networkAllowed: () -> Boolean) {
        fun active() = running.get() && !lane.paused.get() && networkAllowed()
        val http = OnlineDownloadHttpTransport({ bound ?: AppDns.onlineClient() }, { rate.get() }, ::active)
        http.budget = budget
        lane.http = http
        val id = job.id
        var lastTime = SystemClock.elapsedRealtime()
        var lastBytes = 0L
        var lastReport = lastTime
        try {
            val runner = OnlineDownloadRunner(q, http, OnlineDownloadMediaAssembler, true) { stage, detail ->
                if (stage == "transfer" && detail.startsWith("elapsedMs="))
                    OnlineDownloadRuntime.change(id) { it.copy(processing = true) }
                android.util.Log.i("CineTorDownload", "$stage: $detail")
            }
            runner.networkReady = {
                val manager = getSystemService(android.net.ConnectivityManager::class.java)
                val caps = manager?.let { it.getNetworkCapabilities(it.activeNetwork) }
                caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }
            runner.estimate = { _, total -> OnlineDownloadRuntime.change(id) { it.copy(estimate = total) } }
            val result = runner.runClaimed(job, limit, NewPipeMediaProvider::downloadCatalog, ::active) { _, bytes, total ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastTime >= 1000 || bytes == total) {
                    val received = http.received.get()
                    val speed = (received - lastBytes) * 1000L / (now - lastTime).coerceAtLeast(1L)
                    if (now - lastReport >= 5_000L) {
                        android.util.Log.i("CineTorDownload", "rateBps=$speed capBps=${rate.get()} activeJobs=${lanes.size}")
                        lastReport = now
                    }
                    val sample = OnlineDownloadProgress(id, bytes, total, speed)
                    OnlineDownloadRuntime.change(id) {
                        it.copy(sample = sample, graph = (it.graph + speed).takeLast(30))
                    }
                    val samples = OnlineDownloadRuntime.live.value.values.mapNotNull { it.sample }
                    val sum = samples.sumOf { it.bytes }
                    val size = if (samples.all { it.total > 0 }) samples.sumOf { it.total } else -1L
                    notifications.notify(NOTIFICATION, notification(OnlineDownloadProgress(id, sum, size, 0)))
                    lastTime = now
                    lastBytes = received
                }
            }
            if (result.state == DownloadJobState.PAUSED) {
                val reason = when {
                    lane.paused.get() && running.get() -> "item"
                    !networkAllowed() -> "network-policy"
                    !running.get() -> "service"
                    else -> "interrupted"
                }
                android.util.Log.i("CineTorDownload", "pause=$reason")
            }
            if (result.state == DownloadJobState.READY) {
                OnlineDownloadRuntime.storageLock.withLock {
                    OnlineDownloadRuntime.saving.value = id
                    try {
                        OnlineDownloadStorage.publish(applicationContext, result)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        OnlineDownloadRuntime.setMessage("Download complete. Automatic save unavailable; use Save in Library.")
                    } finally { OnlineDownloadRuntime.saving.value = null }
                }
            }
        } finally {
            android.util.Log.i("CineTorDownload", http.summary())
            http.cancel()
            http.closePool()
            lane.http = null
        }
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        pendingStart.set(false)
        stopDownloads()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        destroyed = true
        pendingStart.set(false)
        stopDownloads()
        scope.cancel()
        super.onDestroy()
    }
    companion object {
        private const val CHANNEL = "online_downloads"
        private const val NOTIFICATION = 3106
    }
}
