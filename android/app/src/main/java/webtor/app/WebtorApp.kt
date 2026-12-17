package webtor.app

import android.app.Activity
import android.app.Application
import java.lang.ref.WeakReference
import webtor.core.EngineClient
import android.net.ConnectivityManager
import android.util.Log

class WebtorApp : Application() {
    val playbackLeases = PlaybackLeases { if (::session.isInitialized) session.refreshTransferNotification() }
    val httpPlaybackLease = HttpPlaybackLease(playbackLeases)
    private var networkMonitor: NetworkMonitor? = null
    lateinit var engine: EngineHost
        private set
    lateinit var engineClient: EngineClient
        private set
    lateinit var session: LibrarySession
        private set
    private val thumbnailStore = lazy { ThumbnailRepository(this, engine) }
    val thumbnails by thumbnailStore

    @Volatile private var activityRef: WeakReference<Activity>? = null

    fun setCurrentActivity(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun clearCurrentActivity(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    fun currentActivity(): Activity? = activityRef?.get()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            // Keep active bitmaps valid. Only remove the extra cache references.
            CineArtworkCache.releaseMemory()
            OnlineThumbnailCache.releaseMemory()
            if (thumbnailStore.isInitialized()) thumbnails.releaseMemory()
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine = EngineHost(this)
        engineClient = EngineClient(engine)
        val dnsPrefs = getSharedPreferences("settings", MODE_PRIVATE)
        AppDns.configure(engineClient, TrackerDnsMode.parse(dnsPrefs.getString("trackerDnsMode", null)),
            dnsPrefs.getString("trackerDnsCustom", "").orEmpty(), DnsScope.parse(dnsPrefs.getString("dnsScope", null)), ready = false)
        session = LibrarySession(this, engineClient, engine)
        engine.start()
        session.start()
        val cm = getSystemService(ConnectivityManager::class.java)
        networkMonitor = NetworkMonitor(cm, session::updateNetworkState)
        runCatching { networkMonitor!!.start() }
            .onFailure { Log.e(EngineHost.TAG, "Could not monitor network changes", it) }
    }
}
