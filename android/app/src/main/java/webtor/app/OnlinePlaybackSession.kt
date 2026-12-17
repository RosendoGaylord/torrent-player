package webtor.app

import android.os.Bundle
import androidx.compose.runtime.*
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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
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

import android.content.Context
import android.content.Intent
import android.app.ActivityManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** One app-context-owned online session. Never holds an Activity or video surface. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class OnlinePlaybackSession(private val context: Context) {
    var player by mutableStateOf<ExoPlayer?>(null)
    var diagnostics by mutableStateOf<OnlinePlaybackDiagnostics?>(null)
    var title by mutableStateOf("Online media")
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var quality by mutableIntStateOf(0)
    var speed by mutableFloatStateOf(1f)
    var fitMode by mutableIntStateOf(0)
    var qualities by mutableStateOf<List<Int>>(emptyList())
    var tracks by mutableStateOf(Tracks.EMPTY)
    var audioOnly by mutableStateOf(false)
    var adaptive by mutableStateOf(false)
    var page = ""
    lateinit var mediaQueue: OnlineQueueController
    var queueRevision by mutableIntStateOf(0)
    val queuePrefs by lazy { context.getSharedPreferences("online_queue_preferences", Context.MODE_PRIVATE) }
    var sessionId = ""
    var persistError by mutableStateOf(false)
    fun persistQueue() {
        if (closed || !::mediaQueue.isInitialized || sessionId.isBlank()) return
        val position = player?.currentPosition ?: resumeAt
        persistError = !OnlineQueueSessions.save(context, sessionId, mediaQueue, position, maxHeight)
    }
    fun updateQueue(save: Boolean = true) {
        if (closed) return
        queueRevision++
        if (save) persistQueue()
    }
    var maxHeight = 1080
    private var job: Job? = null
    private var generation = 0
    private var activeQueueGeneration = -1L
    private var resolved: OnlineResolved? = null
    private data class RecentSource(val at: Long, val dns: Long, val result: OnlineResolved)
    // In-memory only, session-local. Only next/previous transitions may reuse a URL.
    private val recent = android.util.LruCache<Pair<String, Int>, RecentSource>(2)
    private var queue = emptyList<OnlineCandidate>()
    private var candidateIndex = 0
    private var refreshed = false
    var resumeAt = 0L
    private var foreground = false
    var desiredPlay by mutableStateOf(true)
    private var startupWatch: Job? = null
    private var startupRecoveryUsed = false
    private var preferSegmented = true
    private var usingSegmented = false
    private var tunnelingAllowed = true
    private var usingDedicatedAudio = false
    private var backgroundAudioRejected = false
    private var manuallySelectedAudio = false


    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var viewToken: Any? = null
    private var visible by mutableStateOf(false)
    private var closed = false
    private var retention: Job? = null
    private var serviceReady = false
    private var serviceRequested = false
    var backgroundPlayback by mutableStateOf(queuePrefs.getBoolean("background_playback", false))
        private set
    val isVisible get() = visible
    val wantsPlayback get() = desiredPlay && !closed
    val currentPosition get() = player?.currentPosition ?: resumeAt
    val isClosed get() = closed

    fun initialize(intent: Intent, savedInstanceState: Bundle?): Boolean {
        val requestedId = savedInstanceState?.getString("queueSession") ?: intent.getStringExtra("queueSession")
        val restoring = savedInstanceState != null || intent.getBooleanExtra("resumeQueue", false)
        val stored = if (restoring && requestedId != null) OnlineQueueSessions.load(context, requestedId) else null
        page = stored?.queue?.item()?.page ?: savedInstanceState?.getString("currentPage") ?: intent.getStringExtra("page").orEmpty()
        if (OnlineService.fromPage(page) == null) return false
        sessionId = requestedId ?: java.util.UUID.randomUUID().toString()
        mediaQueue = stored?.queue ?: OnlineQueueSessions.consume(requestedId)
            ?: OnlineQueueController(OnlineResult(page, intent.getStringExtra("title") ?: "Online media", "", 0))
        if (stored == null) mediaQueue.autoplay(intent.getBooleanExtra("playlistPlayback", false) || queuePrefs.getBoolean("autoplay", false))
        title = mediaQueue.item()?.title ?: "Online media"
        maxHeight = stored?.maxHeight ?: intent.getIntExtra("maxHeight", 1080).coerceIn(360, 2160)
        resumeAt = stored?.position ?: savedInstanceState?.getLong("position") ?: 0L
        quality = savedInstanceState?.getInt("quality") ?: 0
        speed = savedInstanceState?.getFloat("speed", 1f) ?: 1f
        fitMode = savedInstanceState?.getInt("fitMode") ?: 0
        desiredPlay = if (restoring) false else true
        return true
    }

    private fun constrainedBufferBytes(): Int? {
        val manager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        return OnlineBackgroundPolicy.constrainedTargetBytes(
            Runtime.getRuntime().maxMemory(), memory.availMem, memory.lowMemory)
    }

    fun attach(token: Any) {
        viewToken = token
        retention?.cancel()
    }

    fun owns(token: Any): Boolean = !closed && viewToken === token

    fun show(token: Any) {
        if (closed || viewToken !== token) return
        visible = true
        retention?.cancel()
        foreground = true
        mediaQueue.foreground(true)
        activeQueueGeneration = mediaQueue.state.generation
        updateQueue()
        if (backgroundPlayback && desiredPlay) ensureService()
        val p = player
        if (p == null && job?.isActive != true) resolve(resumeAt)
        else if (p != null) {
            if (p.playerError != null) resolve(resumeAt)
            else if (p.playbackState == Player.STATE_ENDED && desiredPlay) finishEnded(p, activeQueueGeneration)
            else if (usingDedicatedAudio) {
                // A muxed item may have switched to its unambiguous standalone audio source.
                // Restore the original video candidate at the same position.
                resumeAt = p.currentPosition.coerceAtLeast(0L)
                openCandidate()
            }
            else {
                // Re-enable video on the existing player before resuming the foreground UI.
                applyVideoPreference(p)
                p.playWhenReady = desiredPlay && p.playbackState != Player.STATE_ENDED
                if (!startupRecoveryUsed && resolved?.live == false && p.currentPosition <= 12_000L) watchStartup(p)
            }
        }
    }

    fun hide(token: Any) {
        if (closed || viewToken !== token || !visible) return
        rememberPlayback()
        visible = false
        if (OnlineBackgroundPolicy.keepPlaying(backgroundPlayback, serviceReady, serviceRequested)) {
            // Keep the same queue/player and audio position, but stop selecting video when audio exists.
            player?.let { current ->
                applyVideoPreference(current)
                if (desiredPlay && current.isCurrentMediaItemSeekable && shouldUseDedicatedAudio() && !usingDedicatedAudio) {
                    scope.launch {
                        kotlinx.coroutines.yield()
                        if (player === current && !closed && !visible && desiredPlay && shouldUseDedicatedAudio()) {
                            resumeAt = current.currentPosition.coerceAtLeast(0L)
                            openCandidate()
                        }
                    }
                }
            }
            persistQueue()
            return
        }
        pauseAndRetain()
    }

    fun detach(token: Any, finishing: Boolean) {
        if (closed || viewToken !== token) return
        hide(token)
        viewToken = null
        if (finishing && !OnlineBackgroundPolicy.keepAfterDetach(backgroundPlayback, serviceReady, serviceRequested))
            OnlinePlaybackOwner.close(this)
    }

    private fun pauseAndRetain() {
        foreground = false
        mediaQueue.foreground(false)
        startupWatch?.cancel()
        startupWatch = null
        player?.playWhenReady = false
        updateQueue()
        if (player == null) {
            generation++
            job?.cancel()
            job = null
            loading = false
        }
        retention?.cancel()
        retention = scope.launch {
            delay(OnlineBackgroundPolicy.RETAIN_MS)
            if (OnlineBackgroundPolicy.evict(visible, serviceReady, OnlineBackgroundPolicy.RETAIN_MS, false)) evictRetained()
        }
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
        if (OnlineBackgroundPolicy.evict(visible, serviceReady, 0L, info.lowMemory)) evictRetained()
    }

    fun onMemoryPressure() {
        recent.evictAll()
        if (closed || visible) return
        if (serviceReady) {
            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
            if (!memory.lowMemory) return
            desiredPlay = false
            player?.playWhenReady = false
            serviceReady = false
            serviceRequested = false
            context.stopService(Intent(context, OnlineBackgroundService::class.java))
        }
        evictRetained()
    }

    fun evictRetained() {
        if (closed || visible || serviceReady) return
        recent.evictAll()
        resumeAt = currentPosition.coerceAtLeast(0L)
        persistQueue()
        generation++
        job?.cancel()
        job = null
        resolved = null
        queue = emptyList()
        releasePlayer()
        refreshed = false
        loading = false
    }

    fun setBackground(enabled: Boolean) {
        if (closed || backgroundPlayback == enabled) return
        backgroundPlayback = enabled
        queuePrefs.edit().putBoolean("background_playback", enabled).apply()
        if (enabled) {
            if (visible && desiredPlay) ensureService()
        } else {
            serviceRequested = false
            serviceReady = false
            player?.setWakeMode(C.WAKE_MODE_NONE)
            context.stopService(Intent(context, OnlineBackgroundService::class.java))
            if (!visible) pauseAndRetain()
        }
    }

    private fun ensureService(fromVisibleMiniPlayer: Boolean = false) {
        if (closed || (!visible && !fromVisibleMiniPlayer) || !backgroundPlayback || serviceReady || serviceRequested) return
        serviceRequested = true
        try {
            ContextCompat.startForegroundService(context, Intent(context, OnlineBackgroundService::class.java)
                .setAction(OnlineBackgroundService.START).putExtra("session", sessionId))
        } catch (_: Exception) { serviceFailed() }
    }

    fun serviceStarted() {
        if (closed || !backgroundPlayback) return
        serviceRequested = false
        serviceReady = true
        retention?.cancel()
        foreground = true
        mediaQueue.foreground(true)
        activeQueueGeneration = mediaQueue.state.generation
        player?.let {
            it.setWakeMode(C.WAKE_MODE_LOCAL)
            applyVideoPreference(it)
        }
        if (desiredPlay && player == null && job?.isActive != true) resolve(resumeAt)
    }

    fun serviceFailed() {
        if (closed) return
        serviceRequested = false
        serviceReady = false
        backgroundPlayback = false
        queuePrefs.edit().putBoolean("background_playback", false).apply()
        player?.setWakeMode(C.WAKE_MODE_NONE)
        if (!visible) pauseAndRetain()
    }

    fun serviceStopped() {
        if (closed) return
        serviceRequested = false
        serviceReady = false
        player?.setWakeMode(C.WAKE_MODE_NONE)
        if (!visible) {
            desiredPlay = false
            pauseAndRetain()
        }
    }

    fun playPause(play: Boolean) {
        if (closed || !foreground) return
        desiredPlay = play
        if (play && backgroundPlayback && visible) ensureService()
        val p = player
        if (p == null) {
            if (play && job?.isActive != true) resolve(resumeAt)
        } else if (play && p.playbackState == Player.STATE_ENDED) {
            mediaQueue.newAttempt()
            transition(mediaQueue.item())
        } else p.playWhenReady = play
    }

    /** User action from MainActivity while it is visible. Reuse the live session;
     * an idle, stopped service may need to be started again. */
    fun miniToggle() {
        if (closed || !backgroundPlayback) return
        if (desiredPlay && foreground) { playPause(false); return }
        if (!activateMini()) return
        playPause(true)
        player?.let(::applyVideoPreference)
    }

    private fun activateMini(): Boolean {
        if (closed || !backgroundPlayback) return false
        foreground = true
        mediaQueue.foreground(true)
        activeQueueGeneration = mediaQueue.state.generation
        retention?.cancel()
        ensureService(fromVisibleMiniPlayer = true)
        if (!OnlineBackgroundPolicy.keepPlaying(backgroundPlayback, serviceReady, serviceRequested)) {
            pauseAndRetain()
            return false
        }
        return true
    }

    fun miniNext() { if (activateMini()) next() }
    fun miniPrevious() { if (activateMini()) previous() }

    fun togglePlay() = playPause(!desiredPlay)
    fun next() { if (foreground && !closed) transition(mediaQueue.next()) }
    fun previous() { if (foreground && !closed) transition(mediaQueue.previous(currentPosition)) }
    fun seek(position: Long) {
        val p = player ?: return
        if (p.isCurrentMediaItemSeekable && p.duration > 0L) p.seekTo(position.coerceIn(0L, p.duration))
    }

    fun retry() {
        if (closed || !foreground) return
        rememberPlayback()
        refreshed = false
        startupRecoveryUsed = false
        preferSegmented = true
        if (backgroundPlayback && visible && desiredPlay) ensureService()
        resolve(resumeAt)
    }
    fun dispose() {
        if (closed) return
        rememberPlayback()
        persistQueue()
        closed = true
        recent.evictAll()
        foreground = false
        visible = false
        viewToken = null
        generation++
        retention?.cancel()
        job?.cancel()
        releasePlayer()
        scope.cancel()
        context.stopService(Intent(context, OnlineBackgroundService::class.java))
    }

    fun transition(item: OnlineResult?) {
        if (closed) return
        if (item == null || !foreground) { updateQueue(); return }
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
        backgroundAudioRejected = false
        manuallySelectedAudio = false
        desiredPlay = true
        updateQueue()
        resolve(0L, reuseRecent = true)
    }

    fun rememberPlayback() {
        player?.let { p ->
            if (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_ENDED || p.currentPosition > 0L)
                resumeAt = p.currentPosition.coerceAtLeast(0L)
            if (foreground) desiredPlay = p.playWhenReady
        }
    }

    fun resolve(position: Long, reuseRecent: Boolean = false) {
        if (closed || !foreground) return
        val token = ++generation
        job?.cancel()
        releasePlayer()
        resumeAt = position.coerceAtLeast(0L)
        resolved = null
        error = null
        loading = true
        job = scope.launch {
            try {
                val key = page to maxHeight
                val dns = AppDns.revision.value
                val cached = if (reuseRecent) recent.get(key)?.takeIf {
                    it.dns == dns && SystemClock.elapsedRealtime() - it.at < 45_000L
                } else null
                if (cached == null) recent.remove(key)
                val result = cached?.result ?: NewPipeMediaProvider.resolve(key.first, key.second)
                if (token != generation || closed || !foreground) return@launch
                if (!result.live && cached == null && AppDns.revision.value == dns) {
                    recent.put(key, RecentSource(SystemClock.elapsedRealtime(), dns, result))
                }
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

    private fun shouldUseDedicatedAudio(): Boolean {
        val result = resolved ?: return false
        val candidate = queue.getOrNull(candidateIndex) ?: return false
        return OnlineRenderPolicy.useSeparateAudio(!visible,
            foreground && OnlineBackgroundPolicy.keepPlaying(backgroundPlayback, serviceReady, serviceRequested),
            result.live, result.audioOnly,
            candidate.audio == null && candidate.video.delivery == OnlineDelivery.Progressive,
            result.backgroundAudio != null, manuallySelectedAudio, backgroundAudioRejected)
    }

    private fun requestTunneling(): Boolean {
        val result = resolved ?: return false
        return OnlineRenderPolicy.requestTunneling(tunnelingAllowed, result.live, result.audioOnly, speed)
    }

    fun changeSpeed(value: Float) {
        speed = value
        player?.let { current ->
            val selector = current.trackSelector as? DefaultTrackSelector
            // Disable tunneling before applying a nonstandard playback speed.
            if (value != 1f && selector != null && selector.parameters.tunnelingEnabled) {
                selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(false))
            }
            current.setPlaybackSpeed(value)
        }
    }

    private fun applyVideoPreference(p: ExoPlayer) {
        val hasAudio = queue.getOrNull(candidateIndex)?.audio != null ||
            p.currentTracks.groups.any { group ->
                group.type == C.TRACK_TYPE_AUDIO && (0 until group.length).any { group.isTrackSupported(it) }
            }
        val disableVideo = OnlineBackgroundPolicy.disableVideo(visible,
            foreground && OnlineBackgroundPolicy.keepPlaying(backgroundPlayback, serviceReady, serviceRequested),
            hasAudio)
        val builder = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disableVideo)
            .setMaxVideoSize(Int.MAX_VALUE, if (quality > 0) quality else maxHeight)
        if (!disableVideo) videoOverride(p, quality)?.let { builder.setOverrideForType(it) }
        val next = builder.build()
        if (p.trackSelectionParameters != next) p.trackSelectionParameters = next
    }

    fun selectQuality(height: Int) {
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

    fun selectAudio(group: Tracks.Group?, index: Int) {
        val p = player ?: return
        val builder = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if (group != null) {
            if (group !in p.currentTracks.groups || index !in 0 until group.length || !group.isTrackSupported(index)) return
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
        }
        manuallySelectedAudio = group != null
        p.trackSelectionParameters = builder.build()
    }

    private fun openCandidate() {
        val result = resolved ?: return
        val original = queue.getOrNull(candidateIndex) ?: run {
            releasePlayer()
            error = "Playback unavailable. Try again with a fresh stream or another quality."
            loading = false
            return
        }
        releasePlayer()
        usingDedicatedAudio = shouldUseDedicatedAudio()
        val candidate = if (usingDedicatedAudio) OnlineCandidate(requireNotNull(result.backgroundAudio)) else original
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
            activeQueueGeneration = mediaQueue.state.generation
            val selector = DefaultTrackSelector(context)
            val tunnelingRequested = !usingDedicatedAudio && requestTunneling()
            selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(tunnelingRequested))
            val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
            val builder = ExoPlayer.Builder(context, renderers).setTrackSelector(selector)
                .setUsePlatformDiagnostics(false)
            // NewPipe-style DefaultLoadControl: automatic selected-track byte targets and
            // 50-second default VOD duration. Preserve the proven paired-progressive startup
            // thresholds. No disk media cache; only constrained devices get a byte override.
            if (!result.live) {
                val pairedProgressive = !usingSegmented && candidate.audio != null &&
                    candidate.video.delivery == OnlineDelivery.Progressive
                val load = DefaultLoadControl.Builder()
                    .setBufferDurationsMs(OnlineBackgroundPolicy.BUFFER_MS, OnlineBackgroundPolicy.BUFFER_MS,
                        if (pairedProgressive) 4_500 else 1_000,
                        if (pairedProgressive) 3_000 else 2_000)
                    .setPrioritizeTimeOverSizeThresholds(false)
                constrainedBufferBytes()?.let { load.setTargetBufferBytes(it) }
                builder.setLoadControl(load.build())
            }
            builder.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(if (backgroundPlayback && serviceReady) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
            val p = builder.build()
            player = p
            // A diagnostics attachment failure must never prevent normal playback.
            diagnostics = try {
                OnlinePlaybackDiagnostics(p,
                    if (usingSegmented) "DASH (segmented)" else candidate.video.delivery.name,
                    candidate.audio != null, foreground && desiredPlay, usingDedicatedAudio)
            } catch (_: Exception) { null }
            applyVideoPreference(p)
            p.setPlaybackSpeed(speed)
            p.addListener(object : Player.Listener {
                private var historyRecorded = false
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (player !== p || closed || !isPlaying || historyRecorded) return
                    historyRecorded = true
                    val item = mediaQueue.item() ?: return
                    val canonical = result.canonicalPage ?: item.page
                    val duration = p.duration.takeIf { it > 0L }?.div(1000) ?: item.duration
                    val played = item.copy(page = canonical, title = result.title, duration = duration)
                    scope.launch(Dispatchers.IO) { OnlineRecentHistory.record(context, played) }
                }
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (player === p && foreground && p.playWhenReady == playWhenReady) desiredPlay = playWhenReady
                }
                override fun onTracksChanged(newTracks: Tracks) {
                    if (player !== p) return
                    updateQualities(newTracks)
                    applyVideoPreference(p)
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (player !== p) return
                    loading = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                    if (state == Player.STATE_ENDED && p.playWhenReady && foreground) {
                        val endedGeneration = activeQueueGeneration
                        scope.launch {
                            kotlinx.coroutines.yield()
                            finishEnded(p, endedGeneration)
                        }
                    }
                }
                override fun onPlayerError(failure: PlaybackException) {
                    if (player !== p || closed || !foreground) return
                    rememberPlayback()
                    // Do not release a player from inside its own listener.
                    scope.launch {
                        kotlinx.coroutines.yield()
                        if (player !== p || closed || !foreground) return@launch
                        android.util.Log.i("CineTorOnline", "Playback error code=${failure.errorCode} positionMs=$resumeAt segmented=$usingSegmented")
                        if (usingDedicatedAudio) {
                            backgroundAudioRejected = true
                            openCandidate()
                        } else if (tunnelingAllowed && selector.parameters.tunnelingEnabled &&
                            failure is ExoPlaybackException && failure.type == ExoPlaybackException.TYPE_RENDERER) {
                            // At most one renderer-compatibility retry per session, same source and position.
                            tunnelingAllowed = false
                            openCandidate()
                        } else if (usingSegmented && preferSegmented) {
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
            if (!result.live && !startupRecoveryUsed && foreground) watchStartup(p)
        } catch (_: Exception) {
            releasePlayer()
            if (usingDedicatedAudio) {
                backgroundAudioRejected = true
                openCandidate()
            } else {
                candidateIndex++
                if (candidateIndex < queue.size) openCandidate()
                else { error = "No compatible stream could be opened."; loading = false }
            }
        }
    }

    private fun finishEnded(p: ExoPlayer, token: Long) {
        if (closed || player !== p || !foreground || !desiredPlay ||
            p.playbackState != Player.STATE_ENDED || token != mediaQueue.state.generation) return
        val next = mediaQueue.ended(token)
        if (next == null) {
            desiredPlay = false
            p.playWhenReady = false
        }
        transition(next)
    }

    private fun watchStartup(p: ExoPlayer) {
        startupWatch?.cancel()
        val detector = OnlineStartupRecovery()
        startupWatch = scope.launch {
            while (player === p && foreground && !closed && !startupRecoveryUsed) {
                delay(1_000L)
                if (player !== p || !foreground || closed || startupRecoveryUsed) break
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
                    if (usingDedicatedAudio) backgroundAudioRejected = true
                    else {
                        if (usingSegmented) preferSegmented = false
                        // Retain the existing one-shot transport recovery, conservatively
                        // disable optional tunneling for this session on a stuck start.
                        tunnelingAllowed = false
                    }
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

}
