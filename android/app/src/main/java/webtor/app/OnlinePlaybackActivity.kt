package webtor.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi

/** Video UI attaches to the app-owned online session; leaving Recents never recreates it by itself. */
@androidx.annotation.OptIn(UnstableApi::class)
class OnlinePlaybackActivity : ComponentActivity() {
    private lateinit var controller: OnlinePlaybackSession
    private val viewToken = Any()
    private var fullscreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = OnlinePlaybackOwner.obtain(applicationContext, intent, savedInstanceState)
        if (session == null) { finish(); return }
        controller = session
        controller.attach(viewToken)
        fullscreen = savedInstanceState?.getBoolean("fullscreen") ?: false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        if (fullscreen) setFullscreenMode(true)
        setContent {
            with(controller) {
                val state by (application as WebtorApp).session.ui.collectAsState()
            // Follow the app's live light/dark setting; the video overlay uses its own white-on-black colors.
            GaleTheme(dark = state.darkTheme, theme = AppTheme.LIQUID_GLASS, reducedEffects = state.reducedEffects,
                dynamicColors = false, glassRendering = state.glassRendering,
                glassRefraction = state.glassRefraction, glassBlur = state.glassBlur,
                glassReflection = state.glassReflection, glassTransparency = state.glassTransparency) {
                BackHandler(enabled = fullscreen) { setFullscreenMode(false) }
                LaunchedEffect(fullscreen, state.darkTheme) {
                    // Explicitly restore portrait system bars on exit as well as shading cinema bars.
                    val barColor = if (fullscreen) android.graphics.Color.BLACK
                        else themeColorScheme(AppTheme.LIQUID_GLASS, state.darkTheme).background.toArgb()
                    window.statusBarColor = barColor
                    window.navigationBarColor = barColor
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !fullscreen && !state.darkTheme
                        isAppearanceLightNavigationBars = !fullscreen && !state.darkTheme
                    }
                }
                LaunchedEffect(fullscreen) {
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        if (fullscreen) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
                    }
                }
                val queueVersion = queueRevision
                val upcoming = remember(queueVersion) { mediaQueue.upcoming() }
                val queueState = remember(queueVersion) { mediaQueue.state }
                OnlinePlayerScreen(
                    player = player, diagnostics = diagnostics, title = title, loading = loading, error = error,
                    fullscreen = fullscreen, requestedQuality = quality, autoCap = maxHeight,
                    qualities = qualities, adaptive = adaptive, tracks = tracks, audioOnly = audioOnly,
                    speed = speed, fitMode = fitMode, window = window,
                    onBack = { if (fullscreen) setFullscreenMode(false) else finish() },
                    onFullscreen = { setFullscreenMode(!fullscreen) },
                    onQuality = controller::selectQuality,
                    onSpeed = controller::changeSpeed,
                    onFitMode = { fitMode = it },
                    onTogglePlay = controller::togglePlay,
                    onAudio = controller::selectAudio,
                    onRetry = controller::retry,
                    backgroundPlayback = backgroundPlayback, onBackgroundPlayback = controller::setBackground,
                    currentItem = mediaQueue.item(),
                    upcoming = upcoming, queueState = queueState, queueSaveFailed = persistError,
                    onQueueSelect = { id -> transition(mediaQueue.select(id)) },
                    onQueueNext = controller::next,
                    onQueuePrevious = controller::previous,
                    onQueueAutoplay = { value ->
                        mediaQueue.autoplay(value)
                        queuePrefs.edit().putBoolean("autoplay", value).apply()
                        updateQueue()
                    },
                    onQueueRepeat = { mediaQueue.repeat(); updateQueue() },
                    onQueueShuffle = { mediaQueue.shuffle(); updateQueue() },
                    onQueueRemove = { id -> mediaQueue.remove(id); updateQueue() },
                    onQueueMove = { id, delta -> mediaQueue.move(id, delta); updateQueue() },
                    onQueueEnqueue = { id, priority -> mediaQueue.enqueueSuggestion(id, priority); updateQueue() },
                )
            }
        }
    }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // Notification/mini player return uses the same session; a stale Activity
        // must never attach itself to a different active playback session.
        setIntent(intent)
        if (::controller.isInitialized && intent.getStringExtra("queueSession") != controller.sessionId) finish()
    }

    private fun setFullscreenMode(enabled: Boolean) {
        fullscreen = enabled
        requestedOrientation = if (enabled) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    override fun onResume() {
        super.onResume()
        if (::controller.isInitialized) {
            if (controller.owns(viewToken)) controller.show(viewToken) else finish()
        }
    }

    override fun onPause() {
        if (::controller.isInitialized) controller.hide(viewToken)
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::controller.isInitialized && (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)) {
            controller.onMemoryPressure()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::controller.isInitialized && controller.owns(viewToken)) {
            controller.persistQueue()
            outState.putString("queueSession", controller.sessionId)
            outState.putString("currentPage", controller.page)
            outState.putLong("position", controller.currentPosition)
            outState.putInt("quality", controller.quality)
            outState.putFloat("speed", controller.speed)
            outState.putInt("fitMode", controller.fitMode)
            outState.putBoolean("play", controller.desiredPlay)
            outState.putBoolean("fullscreen", fullscreen)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.detach(viewToken, isFinishing)
        super.onDestroy()
    }
}
