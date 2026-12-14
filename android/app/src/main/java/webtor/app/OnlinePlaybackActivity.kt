package webtor.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.compose.ui.graphics.toArgb
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import android.net.Uri
import java.io.ByteArrayInputStream
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Independent HTTPS player. Keep the existing extractor, DNS and bounded recovery path. */
@androidx.annotation.OptIn(UnstableApi::class)
class OnlinePlaybackActivity : ComponentActivity() {
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var diagnostics by mutableStateOf<OnlinePlaybackDiagnostics?>(null)
    private var title by mutableStateOf("Online media")
    private var loading by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var fullscreen by mutableStateOf(false)
    private var quality by mutableIntStateOf(0)
    private var speed by mutableFloatStateOf(1f)
    private var fitMode by mutableIntStateOf(0)
    private var qualities by mutableStateOf<List<Int>>(emptyList())
    private var tracks by mutableStateOf(Tracks.EMPTY)
    private var audioOnly by mutableStateOf(false)
    private var adaptive by mutableStateOf(false)
    private var page = ""
    private lateinit var mediaQueue: OnlineQueueController
    private var queueRevision by mutableIntStateOf(0)
    private val queuePrefs by lazy { getSharedPreferences("online_queue_preferences", MODE_PRIVATE) }
    private var sessionId = ""
    private var persistError by mutableStateOf(false)
    private fun persistQueue() {
        if (!::mediaQueue.isInitialized || sessionId.isBlank()) return
        val position = player?.currentPosition ?: resumeAt
        persistError = !OnlineQueueSessions.save(this, sessionId, mediaQueue, position, maxHeight)
    }
    private fun updateQueue(save: Boolean = true) {
        queueRevision++
        if (save) persistQueue()
    }
    private var maxHeight = 1080
    private var job: Job? = null
    private var generation = 0
    private var resolved: OnlineResolved? = null
    private var queue = emptyList<OnlineCandidate>()
    private var candidateIndex = 0
    private var refreshed = false
    private var resumeAt = 0L
    private var foreground = false
    private var desiredPlay = true
    private var startupWatch: Job? = null
    private var startupRecoveryUsed = false
    private var preferSegmented = true
    private var usingSegmented = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requestedId = savedInstanceState?.getString("queueSession") ?: intent.getStringExtra("queueSession")
        val restoring = savedInstanceState != null || intent.getBooleanExtra("resumeQueue", false)
        val stored = if (restoring && requestedId != null) OnlineQueueSessions.load(this, requestedId) else null
        page = stored?.queue?.item()?.page ?: savedInstanceState?.getString("currentPage") ?: intent.getStringExtra("page").orEmpty()
        if (OnlineService.fromPage(page) == null) { finish(); return }
        sessionId = requestedId ?: java.util.UUID.randomUUID().toString()
        mediaQueue = stored?.queue ?: OnlineQueueSessions.consume(requestedId)
            ?: OnlineQueueController(OnlineResult(page, intent.getStringExtra("title") ?: "Online media", "", 0))
        if (stored == null) mediaQueue.autoplay(queuePrefs.getBoolean("autoplay", false))
        title = mediaQueue.item()?.title ?: "Online media"
        maxHeight = stored?.maxHeight ?: intent.getIntExtra("maxHeight", 1080).coerceIn(360, 2160)
        resumeAt = stored?.position ?: savedInstanceState?.getLong("position") ?: 0L
        quality = savedInstanceState?.getInt("quality") ?: 0
        speed = savedInstanceState?.getFloat("speed", 1f) ?: 1f
        fitMode = savedInstanceState?.getInt("fitMode") ?: 0
        desiredPlay = if (restoring) false else true
        fullscreen = savedInstanceState?.getBoolean("fullscreen") ?: false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        if (fullscreen) setFullscreenMode(true)
        setContent {
            val state by (application as WebtorApp).session.ui.collectAsState()
            // Follow the app's live light/dark setting; the video overlay uses its own white-on-black colors.
            GaleTheme(dark = state.darkTheme, theme = AppTheme.LIQUID_GLASS, reducedEffects = state.reducedEffects,
                dynamicColors = false, glassRendering = state.glassRendering,
                glassRefraction = state.glassRefraction, glassBlur = state.glassBlur,
                glassReflection = state.glassReflection, glassTransparency = state.glassTransparency) {
                BackHandler(enabled = fullscreen) { setFullscreenMode(false) }
                SideEffect {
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
                    onQuality = ::selectQuality,
                    onSpeed = { value -> speed = value; player?.setPlaybackSpeed(value) },
                    onFitMode = { fitMode = it },
                    onTogglePlay = { player?.let { p ->
                        if (p.playbackState == Player.STATE_ENDED) {
                            mediaQueue.newAttempt()
                            transition(mediaQueue.item())
                        } else {
                            desiredPlay = !p.playWhenReady
                            p.playWhenReady = desiredPlay
                        }
                    } },
                    onAudio = ::selectAudio,
                    onRetry = { rememberPlayback(); refreshed = false; startupRecoveryUsed = false; preferSegmented = true; resolve(resumeAt) },
                    upcoming = upcoming, queueState = queueState, queueSaveFailed = persistError,
                    onQueueSelect = { id -> transition(mediaQueue.select(id)) },
                    onQueueNext = { transition(mediaQueue.next()) },
                    onQueuePrevious = { transition(mediaQueue.previous(player?.currentPosition ?: resumeAt)) },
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

    private fun transition(item: OnlineResult?) {
        if (item == null || !foreground || isFinishing) { updateQueue(); return }
        releasePlayer()
        page = item.page
        title = item.title
        quality = 0
        qualities = emptyList()
        audioOnly = false
        resumeAt = 0L
        refreshed = false
        startupRecoveryUsed = false
        preferSegmented = true
        desiredPlay = true
        updateQueue()
        resolve(0L)
    }

    private fun setFullscreenMode(enabled: Boolean) {
        fullscreen = enabled
        requestedOrientation = if (enabled) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        if (::mediaQueue.isInitialized) { mediaQueue.foreground(true); updateQueue() }
        if (OnlineService.fromPage(page) != null && player == null && job?.isActive != true) resolve(resumeAt)
    }

    private fun rememberPlayback() {
        player?.let { p ->
            if (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_ENDED || p.currentPosition > 0L)
                resumeAt = p.currentPosition.coerceAtLeast(0L)
            desiredPlay = p.playWhenReady
        }
    }

    private fun resolve(position: Long) {
        val token = ++generation
        job?.cancel()
        releasePlayer()
        resumeAt = position.coerceAtLeast(0L)
        resolved = null
        error = null
        loading = true
        job = lifecycleScope.launch {
            try {
                val result = NewPipeMediaProvider.resolve(page, maxHeight)
                if (token != generation || isFinishing || !foreground) return@launch
                resolved = result
                title = result.title
                val previous = mediaQueue.item()
                mediaQueue.resolved(OnlineResult(page, result.title, previous?.uploader.orEmpty(), previous?.duration ?: 0),
                    result.related.filterNot { it.page == result.canonicalPage })
                updateQueue()
                audioOnly = result.audioOnly
                queue = onlineQualityQueue(result, quality)
                // A changed service may no longer offer the previous manual quality.
                if (queue.isEmpty()) { quality = 0; queue = result.candidates }
                candidateIndex = 0
                updateQualities(Tracks.EMPTY)
                openCandidate()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (token == generation) { error = onlineError(e); loading = false }
            } catch (_: LinkageError) {
                if (token == generation) { error = "Online extractor is incompatible with this build. Check for an update."; loading = false }
            }
        }
    }

    private fun currentManifest(): Boolean =
        queue.getOrNull(candidateIndex)?.video?.delivery?.let { it != OnlineDelivery.Progressive } == true

    private fun updateQualities(current: Tracks) {
        tracks = current
        val videoGroups = current.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        val direct = resolved?.qualityCandidates.orEmpty().map { it.video.height }.filter { it > 0 }
        val manifestHeights = if (currentManifest()) videoGroups.flatMap { g ->
            (0 until g.length).filter { g.isTrackSupported(it) }.map { g.getTrackFormat(it).height }.filter { it > 0 }
        } else emptyList()
        qualities = if (audioOnly) emptyList() else (direct + manifestHeights).distinct().sortedDescending()
        adaptive = currentManifest() && videoGroups.any { it.isAdaptiveSupported }
    }

    private fun videoOverride(p: ExoPlayer, height: Int): TrackSelectionOverride? {
        if (!currentManifest() || height <= 0) return null
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            val indexes = (0 until group.length).filter { group.isTrackSupported(it) && group.getTrackFormat(it).height == height }
            if (indexes.isNotEmpty()) return TrackSelectionOverride(group.mediaTrackGroup, indexes.first())
        }
        return null
    }

    private fun applyVideoPreference(p: ExoPlayer) {
        val builder = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(Int.MAX_VALUE, if (quality > 0) quality else maxHeight)
        videoOverride(p, quality)?.let { builder.setOverrideForType(it) }
        val next = builder.build()
        if (p.trackSelectionParameters != next) p.trackSelectionParameters = next
    }

    private fun selectQuality(height: Int) {
        if (height < 0 || (height > 0 && height !in qualities) || height == quality) return
        val p = player
        val result = resolved
        if (p != null && currentManifest() && (height == 0 || videoOverride(p, height) != null)) {
            quality = height
            refreshed = false
            applyVideoPreference(p)
            return
        }
        val next = result?.let { onlineQualityQueue(it, height) }.orEmpty()
        if (next.isEmpty()) {
            // A previous resolution may have failed; allow Auto to re-resolve.
            if (height == 0) { rememberPlayback(); quality = 0; refreshed = false; resolve(resumeAt) }
            return
        }
        rememberPlayback()
        quality = height
        refreshed = false
        startupRecoveryUsed = false
        preferSegmented = true
        queue = next
        candidateIndex = 0
        error = null
        openCandidate()
    }

    private fun selectAudio(group: Tracks.Group?, index: Int) {
        val p = player ?: return
        val builder = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if (group != null) {
            if (group !in p.currentTracks.groups || index !in 0 until group.length || !group.isTrackSupported(index)) return
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        }
        p.trackSelectionParameters = builder.build()
    }

    private fun openCandidate() {
        val result = resolved ?: return
        val candidate = queue.getOrNull(candidateIndex) ?: run {
            releasePlayer()
            error = "Playback unavailable. Try again with a fresh stream or another quality."
            loading = false
            return
        }
        releasePlayer()
        updateQualities(Tracks.EMPTY)
        loading = true
        try {
            val client = AppDns.onlineClient()
            val factory = OkHttpDataSource.Factory(client).setUserAgent(ONLINE_USER_AGENT)
            val sources = DefaultMediaSourceFactory(factory)
            fun source(track: OnlineTrack): MediaSource {
                val item = MediaItem.Builder().setUri(track.url).apply {
                    when (track.delivery) {
                        OnlineDelivery.Hls -> setMimeType(MimeTypes.APPLICATION_M3U8)
                        OnlineDelivery.Dash -> setMimeType(MimeTypes.APPLICATION_MPD)
                        OnlineDelivery.Progressive -> Unit
                    }
                }.build()
                return sources.createMediaSource(item)
            }
            fun segmentedSource(track: OnlineTrack): MediaSource? {
                if (!preferSegmented || result.live) return null
                val xml = track.segmentedManifest ?: return null
                return try {
                    val manifest = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)).use {
                        DashManifestParser().parse(Uri.parse(track.url), it)
                    }
                    if (manifest.dynamic || manifest.periodCount != 1) null
                    else DashMediaSource.Factory(factory).createMediaSource(manifest,
                        MediaItem.Builder().setUri(track.url).build())
                } catch (_: Exception) { null }
                catch (_: LinkageError) { null }
            }
            val segmentedPrimary = segmentedSource(candidate.video)
            val segmentedAudio = candidate.audio?.let(::segmentedSource)
            usingSegmented = segmentedPrimary != null && (candidate.audio == null || segmentedAudio != null)
            val primary = if (usingSegmented) requireNotNull(segmentedPrimary) else source(candidate.video)
            val media = candidate.audio?.let {
                MergingMediaSource(primary, if (usingSegmented) requireNotNull(segmentedAudio) else source(it))
            } ?: primary
            android.util.Log.i("CineTorOnline", "Open transport=${if (usingSegmented) "segmented" else candidate.video.delivery.name} paired=${candidate.audio != null} height=${candidate.video.height} resumeMs=$resumeAt")
            mediaQueue.newAttempt()
            val queueGeneration = mediaQueue.state.generation
            val builder = ExoPlayer.Builder(this)
            // Paired progressive streams need a little more runway before first playback.
            // Preserve the existing memory/time targets and the defaults for other sources.
            if (!result.live && !usingSegmented && candidate.audio != null && candidate.video.delivery == OnlineDelivery.Progressive) {
                builder.setLoadControl(DefaultLoadControl.Builder()
                    .setBufferDurationsMs(50_000, 50_000, 4_500, 3_000)
                    .build())
            }
            val p = builder.build()
            player = p
            // A diagnostics attachment failure must never prevent normal playback.
            diagnostics = try {
                OnlinePlaybackDiagnostics(p,
                    if (usingSegmented) "DASH (segmented)" else candidate.video.delivery.name,
                    candidate.audio != null, foreground && desiredPlay)
            } catch (_: Exception) { null }
            applyVideoPreference(p)
            p.setPlaybackSpeed(speed)
            p.addListener(object : Player.Listener {
                override fun onTracksChanged(newTracks: Tracks) {
                    if (player !== p) return
                    updateQualities(newTracks)
                    applyVideoPreference(p)
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (player !== p) return
                    loading = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                    if (state == Player.STATE_ENDED && p.playWhenReady && foreground) {
                        lifecycleScope.launch {
                            kotlinx.coroutines.yield()
                            if (player === p && foreground && !isFinishing && p.playWhenReady && p.playbackState == Player.STATE_ENDED) {
                                val next = mediaQueue.ended(queueGeneration)
                                if (next == null) {
                                    desiredPlay = false
                                    p.playWhenReady = false
                                }
                                transition(next)
                            }
                        }
                    }
                }
                override fun onPlayerError(failure: PlaybackException) {
                    if (player !== p || isFinishing) return
                    rememberPlayback()
                    // Do not release a player from inside its own listener.
                    lifecycleScope.launch {
                        kotlinx.coroutines.yield()
                        if (player !== p || isFinishing || !foreground) return@launch
                        android.util.Log.i("CineTorOnline", "Playback error code=${failure.errorCode} positionMs=$resumeAt segmented=$usingSegmented")
                        if (usingSegmented && preferSegmented) {
                            preferSegmented = false
                            openCandidate()
                        } else if (!refreshed) { refreshed = true; resolve(resumeAt) }
                        else { candidateIndex++; openCandidate() }
                    }
                }
            })
            p.setMediaSource(media)
            if (!result.live && resumeAt > 0) p.seekTo(resumeAt)
            p.prepare()
            p.playWhenReady = foreground && desiredPlay
            if (!result.live && !startupRecoveryUsed) watchStartup(p)
        } catch (_: Exception) {
            releasePlayer()
            candidateIndex++
            if (candidateIndex < queue.size) openCandidate()
            else { error = "No compatible stream could be opened."; loading = false }
        }
    }

    private fun watchStartup(p: ExoPlayer) {
        startupWatch?.cancel()
        val detector = OnlineStartupRecovery()
        startupWatch = lifecycleScope.launch {
            while (player === p && foreground && !isFinishing && !startupRecoveryUsed) {
                delay(1_000L)
                if (player !== p || !foreground || isFinishing || startupRecoveryUsed) break
                val position = p.currentPosition
                if (position > 12_000L || p.playbackState == Player.STATE_ENDED) break
                if (detector.shouldReopen(SystemClock.elapsedRealtime(), position, p.bufferedPosition,
                        p.playWhenReady && p.playbackState == Player.STATE_BUFFERING &&
                            (position == 0L || p.isCurrentMediaItemSeekable))) {
                    // One same-candidate reopen at the exact current position, never a forward skip.
                    // Keep quality, queue identity, speed and the existing error-fallback budget.
                    startupRecoveryUsed = true
                    resumeAt = position.coerceAtLeast(0L)
                    desiredPlay = p.playWhenReady
                    android.util.Log.i("CineTorOnline", "Startup stall positionMs=$resumeAt bufferedMs=${p.bufferedPosition} segmented=$usingSegmented")
                    if (usingSegmented) preferSegmented = false
                    startupWatch = null
                    openCandidate()
                    break
                }
            }
        }
    }

    private fun releasePlayer() {
        startupWatch?.cancel()
        startupWatch = null
        val old = player
        try { diagnostics?.close() } catch (_: Exception) { /* Observation only. */ }
        diagnostics = null
        player = null
        tracks = Tracks.EMPTY
        adaptive = false
        old?.release()
    }

    override fun onStop() {
        foreground = false
        rememberPlayback()
        if (::mediaQueue.isInitialized) { mediaQueue.foreground(false); updateQueue() }
        generation++
        job?.cancel()
        job = null
        resolved = null
        queue = emptyList()
        releasePlayer()
        refreshed = false
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        rememberPlayback()
        persistQueue()
        outState.putString("queueSession", sessionId)
        outState.putString("currentPage", page)
        outState.putLong("position", resumeAt)
        outState.putInt("quality", quality)
        outState.putFloat("speed", speed)
        outState.putInt("fitMode", fitMode)
        outState.putBoolean("play", desiredPlay)
        outState.putBoolean("fullscreen", fullscreen)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        generation++
        job?.cancel()
        releasePlayer()
        super.onDestroy()
    }
}
