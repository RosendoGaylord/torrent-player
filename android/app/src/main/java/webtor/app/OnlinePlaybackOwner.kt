package webtor.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf

/** Main-thread-only owner; one online queue/player across Activity recreation and notification return. */
internal object OnlinePlaybackOwner {
    var active by mutableStateOf<OnlinePlaybackSession?>(null)
        private set

    private var observerInstalled = false

    private fun observeTorrentLaunch(context: Context) {
        if (observerInstalled) return
        val app = context.applicationContext as? Application ?: return
        observerInstalled = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                // Never let a retained online audio session compete with the torrent player.
                if (activity is PlayerActivity) active?.let { close(it) }
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    fun obtain(context: Context, intent: Intent, saved: Bundle?): OnlinePlaybackSession? {
        observeTorrentLaunch(context)
        val requested = saved?.getString("queueSession") ?: intent.getStringExtra("queueSession")
        active?.let { current ->
            if (requested != null && current.sessionId == requested) return current
            close(current)
        }
        val session = OnlinePlaybackSession(context.applicationContext)
        if (!session.initialize(intent, saved)) return null
        active = session
        return session
    }

    fun close(session: OnlinePlaybackSession) {
        if (active !== session) return
        active = null
        session.dispose()
    }
}
