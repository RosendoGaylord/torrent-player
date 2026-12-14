package webtor.app

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.PlaylistAdd
import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.AspectRatio
import android.media.AudioManager
import android.view.Window
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val VideoWhite = Color.White

/** Portrait colors follow the app's active Liquid Glass light/dark scheme.
 * Fullscreen controls intentionally do not use these foreground colors. */
private data class OnlinePlayerPalette(
    val dark: Boolean,
    val foreground: Color, val secondary: Color, val accent: Color,
    val background: List<Color>, val panel: List<Color>, val flatPanel: Color,
    val tile: List<Color>, val edge: Color, val highlight: Color,
    val icon: List<Color>, val chip: List<Color>,
    val track: Color, val buffered: Color, val thumb: Color,
)

@Composable
private fun onlinePlayerPalette(): OnlinePlayerPalette {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(dark) {
        if (dark) OnlinePlayerPalette(true,
            Color(0xFFF6F1FF), Color(0xFFCCBBDD), Color(0xFFC084FC),
            listOf(Color(0xFF1B1334), Color(0xFF0C0917), Color(0xFF17132D)),
            listOf(Color(0xF0372854), Color(0xEA19152C)), Color(0xFF1D1727),
            listOf(Color(0xFF35264C), Color(0xFF1B162B)), Color(0xFF7654AC), Color(0xFFC4B5FD),
            listOf(Color(0xD93F3350), Color(0xB51C1528)),
            listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.05f)),
            Color.White.copy(alpha = 0.13f), Color(0xFF9682B0), Color(0xFFF6F1FF))
        else OnlinePlayerPalette(false,
            Color(0xFF20182F), Color(0xFF5F536F), Color(0xFF7134C9),
            listOf(Color(0xFFE4D2FB), Color(0xFFE6EDFC), Color(0xFFF1E6FC)),
            listOf(Color(0xF8FFFFFF), Color(0xE8F4EEFF)), Color(0xFFF7F3FF),
            listOf(Color.White, Color(0xFFF0EAFB)), Color(0xFFBBA5E0), Color.White,
            listOf(Color.White, Color(0xFFECE4FA)),
            listOf(Color(0xFAFFFFFF), Color(0xE6F0E8FC)),
            Color(0xFFD9D0E9), Color(0xFFA99AC6), Color.White)
    }
}

private enum class OnlineMenu { Quality, Speed, Audio, Scale, Queue, More, Diagnostics }

/** Dark glass overlays rather than an opaque default Media3 controller. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun OnlinePlayerScreen(
    player: ExoPlayer?, diagnostics: OnlinePlaybackDiagnostics?, title: String, loading: Boolean, error: String?,
    fullscreen: Boolean, requestedQuality: Int, autoCap: Int, qualities: List<Int>,
    adaptive: Boolean, tracks: Tracks, audioOnly: Boolean, speed: Float, fitMode: Int,
    window: Window, onBack: () -> Unit, onFullscreen: () -> Unit, onQuality: (Int) -> Unit,
    onSpeed: (Float) -> Unit, onFitMode: (Int) -> Unit, onTogglePlay: () -> Unit,
    onAudio: (Tracks.Group?, Int) -> Unit, onRetry: () -> Unit,
    backgroundPlayback: Boolean, onBackgroundPlayback: (Boolean) -> Unit,
    currentItem: OnlineResult?,
    upcoming: List<Pair<QueueEntry, OnlineResult>>, queueState: OnlineQueueState, queueSaveFailed: Boolean,
    onQueueSelect: (String) -> Unit, onQueueNext: () -> Unit, onQueuePrevious: () -> Unit,
    onQueueAutoplay: (Boolean) -> Unit, onQueueRepeat: () -> Unit, onQueueShuffle: () -> Unit,
    onQueueRemove: (String) -> Unit, onQueueEnqueue: (String, Boolean) -> Unit,
    onQueueMove: (String, Int) -> Unit,
) {
    val context = LocalContext.current
    val palette = onlinePlayerPalette()
    val compactCinema = LocalConfiguration.current.screenWidthDp < 560
    val pageMode = !fullscreen && LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    var expandedTitle by remember { mutableStateOf(false) }
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val currentPlayer by rememberUpdatedState(player)
    val currentToggle by rememberUpdatedState(onTogglePlay)
    val currentSpeedChange by rememberUpdatedState(onSpeed)
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    val currentFullscreen by rememberUpdatedState(onFullscreen)
    var menu by remember { mutableStateOf<OnlineMenu?>(null) }
    var playlistTarget by remember { mutableStateOf<OnlineResult?>(null) }
    var interactionEpoch by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var wantsPlay by remember { mutableStateOf(false) }
    var seekable by remember { mutableStateOf(false) }
    var actualHeight by remember { mutableIntStateOf(0) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var gestureActive by remember { mutableStateOf(false) }
    var gestureText by remember { mutableStateOf<String?>(null) }
    fun showControls() { controls = true; interactionEpoch++ }
    fun unlock() { locked = false; showControls() }
    BackHandler(enabled = locked && !pageMode) { unlock() }
    fun seekBy(delta: Long) {
        val p = currentPlayer ?: return
        if (!p.isCurrentMediaItemSeekable || p.duration <= 0L || p.duration == C.TIME_UNSET) return
        p.seekTo((p.currentPosition + delta).coerceIn(0L, p.duration))
        gestureText = if (delta > 0) "+10 s" else "−10 s"
        showControls()
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Use the session's existing speed path (including its tunneling safeguard).
    // This is a temporary gesture, not a new persistent speed preference.
    var speedBeforeHold by remember { mutableStateOf<Float?>(null) }
    fun endSpeedHold() {
        val previous = speedBeforeHold ?: return
        speedBeforeHold = null
        if (previous != 2f) currentSpeedChange(previous)
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) endSpeedHold()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            endSpeedHold()
        }
    }
    val timelineVisible = ((pageMode || controls) && menu == null && !locked) ||
        scrub != null || gestureActive
    LaunchedEffect(player) {
        controls = true
        scrub = null
        gestureActive = false
        if (player == null) {
            playing = false
            wantsPlay = false
            seekable = false
            actualHeight = 0
        }
    }
    // Do not invalidate the full Compose player five times a second when its timeline
    // is hidden or a diagnostics dialog is being scrolled. Stop all UI polling on pause.
    LaunchedEffect(player, lifecycle, timelineVisible) {
        val p = player ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            fun updateProgress() {
                position = p.currentPosition.coerceAtLeast(0L)
                duration = p.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
                buffered = p.bufferedPosition.coerceAtLeast(0L)
            }
            fun updateState() {
                playing = p.isPlaying
                wantsPlay = p.playWhenReady && p.playbackState != Player.STATE_ENDED
                seekable = p.isCurrentMediaItemSeekable && p.duration > 0L
                actualHeight = p.videoSize.height.coerceAtLeast(0)
                duration = p.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
            }
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_VIDEO_SIZE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_AVAILABLE_COMMANDS_CHANGED)) {
                        updateState()
                        if (timelineVisible) updateProgress()
                    }
                }
            }
            p.addListener(listener)
            try {
                updateState()
                if (timelineVisible) {
                    while (currentPlayer === p) {
                        updateProgress()
                        delay(500L)
                    }
                } else {
                    // No hidden progress timer. Listener handles playback state changes.
                    kotlinx.coroutines.awaitCancellation()
                }
            } finally { p.removeListener(listener) }
        }
    }
    LaunchedEffect(pageMode) { controls = true; if (pageMode) locked = false }
    LaunchedEffect(pageMode, controls, playing, loading, menu, scrub, gestureActive, interactionEpoch, locked) {
        if (!pageMode && !locked && controls && playing && !loading && menu == null && scrub == null && !gestureActive) {
            delay(3000)
            controls = false
        }
    }
    LaunchedEffect(playing, error) { if (!playing || error != null) controls = true }
    LaunchedEffect(gestureText, gestureActive) {
        if (gestureText != null && !gestureActive) { delay(850); gestureText = null }
    }

    val scaleNames = listOf("Fit", "Fill", "Zoom")
    val mode = when (fitMode) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val displayPosition = scrub?.let { (it * duration).toLong() } ?: position
    val metadata = buildList {
        add(if (audioOnly) "Online audio" else "Online video")
        if (!audioOnly && actualHeight > 0) add("${actualHeight}p")
        if (duration > 0L) add(PlayerGestures.clock(duration / 1000.0))
    }.joinToString(" · ")
    val qualityLabel = if (requestedQuality == 0) "Auto" else "${requestedQuality}p"
    val qualityEnabled = qualities.isNotEmpty() || requestedQuality != 0
    val hasAudio = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
    val transport: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            OnlineIcon(Icons.Default.Replay10, "Back 10 seconds", { seekBy(-10_000L) },
                enabled = seekable, size = 48.dp, visualSize = 40.dp)
            OnlineIcon(if (wantsPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (wantsPlay) "Pause" else "Play", { onTogglePlay(); showControls() },
                enabled = player != null, selected = true, size = 56.dp, visualSize = 48.dp)
            OnlineIcon(Icons.Default.Forward10, "Forward 10 seconds", { seekBy(10_000L) },
                enabled = seekable, size = 48.dp, visualSize = 40.dp)
        }
    }
    val seekTimeline: @Composable () -> Unit = {
        if (duration > 0L) {
            OnlineTimeline(
                played = (displayPosition.toDouble() / duration).toFloat().coerceIn(0f, 1f),
                buffered = (buffered.toDouble() / duration).toFloat().coerceIn(0f, 1f),
                enabled = seekable,
                compact = !pageMode,
                onChange = { scrub = it; showControls() },
                onFinish = {
                    val value = scrub
                    val p = currentPlayer
                    if (value != null && p != null && p.isCurrentMediaItemSeekable && p.duration > 0L)
                        p.seekTo((value * p.duration).toLong().coerceIn(0L, p.duration))
                    scrub = null
                    showControls()
                },
            )
        }
    }
    val timeline: @Composable () -> Unit = {
        seekTimeline()
        if (duration > 0L) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(PlayerGestures.clock(displayPosition / 1000.0), color = palette.foreground, style = MaterialTheme.typography.labelMedium)
                Text(PlayerGestures.clock(duration / 1000.0), color = palette.secondary, style = MaterialTheme.typography.labelMedium)
            }
        } else if (player != null && player.isCurrentMediaItemLive) {
            Text("LIVE", color = palette.accent, style = MaterialTheme.typography.labelLarge)
        }
    }
    val reduced = LocalReducedEffects.current
    val pageBackground = Brush.verticalGradient(if (reduced)
        listOf(palette.background.first(), palette.background.first())
        else palette.background)
    // Keep the video node outside the lazy list, just like the torrent player.
    // Scrolling only changes the visible slot; the underlying surface keeps its size and binding.
    val scene = if (pageMode) rememberGlassScene(palette.dark) else null
    val videoShift = remember { mutableFloatStateOf(0f) }
    CompositionLocalProvider(LocalGlassScene provides scene) {
    BoxWithConstraints(Modifier.fillMaxSize().then(
        if (pageMode) Modifier.background(pageBackground)
            .then(if (scene != null) Modifier.glassSceneBackground(scene) else Modifier)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 8.dp)
        else Modifier.background(Color.Black)
    ).clipToBounds()) {
        val playerH = constraints.maxWidth * 9f / 16f
        LaunchedEffect(pageMode, playerH) { videoShift.floatValue = 0f }
        val collapse = remember(playerH) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y >= 0f) return Offset.Zero
                    val next = (videoShift.floatValue + available.y).coerceIn(-playerH, 0f)
                    val used = next - videoShift.floatValue
                    videoShift.floatValue = next
                    return Offset(0f, used)
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y <= 0f) return Offset.Zero
                    val next = (videoShift.floatValue + available.y).coerceIn(-playerH, 0f)
                    val used = next - videoShift.floatValue
                    videoShift.floatValue = next
                    return Offset(0f, used)
                }
            }
        }
    Column(Modifier.fillMaxSize().then(if (pageMode) Modifier.nestedScroll(collapse) else Modifier),
        verticalArrangement = Arrangement.spacedBy(if (pageMode) 8.dp else 0.dp)) {
        if (pageMode) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OnlineIcon(Icons.Default.ArrowBack, "Back", onBack, size = 44.dp)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_cinetor_glass), contentDescription = null, modifier = Modifier.size(38.dp))
                    Text("Cine", color = palette.foreground, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Tor", color = palette.accent, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                OnlineIcon(Icons.Default.Fullscreen, "Fullscreen", onFullscreen, size = 44.dp)
            }
        }
        val videoShape = RoundedCornerShape(18.dp)
        Box(if (pageMode) Modifier.fillMaxWidth().clipToBounds()
            .layout { measurable, constraints ->
                val height = playerH.roundToInt().coerceIn(0, constraints.maxHeight)
                val video = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                val shown = (height + videoShift.floatValue).roundToInt().coerceIn(0, height)
                layout(video.width, shown) { video.place(0, shown - height) }
            }.clip(videoShape).background(Color.Black).border(1.dp, palette.edge, videoShape)
            else Modifier.fillMaxWidth().weight(1f)) {
        AndroidView(
            factory = { ctx -> OnlineVideoSurface(ctx) },
            update = { view -> view.bind(player, mode) },
            onReset = null,
            onRelease = { view -> view.unbind() },
            modifier = Modifier.fillMaxSize(),
        )

        // Only the video touch layer receives gestures; the controls above it consume their own input.
        Box(Modifier.fillMaxSize()
            .pointerInput(player, pageMode, locked) {
                detectTapGestures(
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            // Also runs on canceled touch or pointer-input replacement.
                            endSpeedHold()
                        }
                    },
                    onLongPress = {
                        val active = currentPlayer
                        if (!locked && menu == null && active != null && active.isPlaying &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && speedBeforeHold == null) {
                            val previous = active.playbackParameters.speed
                            speedBeforeHold = previous
                            if (previous != 2f) currentSpeedChange(2f)
                        }
                    },
                    onTap = { if (!locked && !pageMode) { if (controls) controls = false else showControls() } },
                    onDoubleTap = { point ->
                        if (!locked) when (PlayerGestures.side(point.x, size.width.toFloat())) {
                            -1 -> seekBy(-10_000L)
                            1 -> seekBy(10_000L)
                            else -> if (!pageMode) { currentToggle(); showControls() }
                        }
                    },
                )
            }
            .pointerInput(player, fullscreen, locked) {
                if (locked) return@pointerInput
                val classifySlop = 12.dp.toPx()
                val screenSwipeSlop = 48.dp.toPx()
                var dx = 0f
                var dy = 0f
                var startX = 0f
                var startPos = 0L
                var startBrightness = 0.5f
                var startVolume = 0f
                var target = 0L
                var drag = OnlineFullscreenGesture.NONE
                detectDragGestures(
                    onDragStart = { start ->
                        dx = 0f; dy = 0f; startX = start.x
                        startPos = currentPlayer?.currentPosition ?: 0L
                        startBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
                        drag = OnlineFullscreenGesture.NONE
                        target = startPos
                        gestureActive = true
                        showControls()
                    },
                    onDragEnd = {
                        val p = currentPlayer
                        if (drag == OnlineFullscreenGesture.SEEK && p != null && p.isCurrentMediaItemSeekable && p.duration > 0L)
                            p.seekTo(target.coerceIn(0L, p.duration))
                        gestureActive = false
                        interactionEpoch++
                        if (drag == OnlineFullscreenGesture.SCREEN && OnlineFullscreenGestures.shouldToggle(fullscreen, dx, dy, screenSwipeSlop)) {
                            gestureText = null
                            currentFullscreen()
                        }
                    },
                    onDragCancel = { gestureActive = false; interactionEpoch++ },
                ) { change, amount ->
                    change.consume()
                    dx += amount.x
                    dy += amount.y
                    if (drag == OnlineFullscreenGesture.NONE)
                        drag = OnlineFullscreenGestures.classify(dx, dy, startX, size.width.toFloat(), classifySlop)
                    when (drag) {
                        OnlineFullscreenGesture.BRIGHTNESS -> {
                            val value = PlayerGestures.level(startBrightness, dy, size.height.coerceAtLeast(1).toFloat()).coerceAtLeast(0.02f)
                            window.attributes = window.attributes.apply { screenBrightness = value }
                            gestureText = "Brightness ${(value * 100).roundToInt()}%"
                        }
                        OnlineFullscreenGesture.VOLUME -> {
                            val value = PlayerGestures.level(startVolume, dy, size.height.coerceAtLeast(1).toFloat())
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val level = (value * max).roundToInt()
                            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }
                            gestureText = "Volume ${(level * 100f / max).roundToInt()}%"
                        }
                        OnlineFullscreenGesture.SEEK -> {
                            val p = currentPlayer
                            if (p != null && p.isCurrentMediaItemSeekable && p.duration > 0L) {
                                target = (startPos + (dx / size.width.coerceAtLeast(1) * 120_000f).toLong()).coerceIn(0L, p.duration)
                                gestureText = PlayerGestures.clock(target / 1000.0)
                            }
                        }
                        OnlineFullscreenGesture.SCREEN -> {
                            gestureText = if (OnlineFullscreenGestures.shouldToggle(fullscreen, dx, dy, screenSwipeSlop))
                                if (fullscreen) "Release to exit fullscreen" else "Release for fullscreen"
                            else null
                        }
                        OnlineFullscreenGesture.NONE -> Unit
                    }
                }
            })

        Box(Modifier.fillMaxSize().then(if (pageMode) Modifier.padding(6.dp) else Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 8.dp))) {
            val show = controls || error != null || loading
            if (locked && !pageMode) {
                OnlineFullscreenIcon(Icons.Default.Lock, "Unlock screen", { unlock() },
                    modifier = Modifier.align(Alignment.TopEnd), backdrop = true)
            } else {
                androidx.compose.animation.AnimatedVisibility(visible = !pageMode && show, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                    Row(Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.70f), Color.Transparent)))
                        .padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OnlineFullscreenIcon(Icons.Default.ExpandMore, "Back", onBack)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(title, color = VideoWhite, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(if (audioOnly) "Online audio" else if (actualHeight > 0) "${actualHeight}p · CineTor" else "CineTor",
                                color = VideoWhite.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        if (!audioOnly) OnlineFullscreenChip(
                            if (requestedQuality > 0) "${requestedQuality}p" else if (actualHeight > 0) "${actualHeight}p" else "Auto",
                            "Video quality", enabled = qualityEnabled) { menu = OnlineMenu.Quality; showControls() }
                        if (!compactCinema) OnlineFullscreenIcon(Icons.Default.Info, "Playback diagnostics", { menu = OnlineMenu.Diagnostics; showControls() })
                        if (!compactCinema) OnlineFullscreenIcon(Icons.Default.Headphones, "Audio tracks", { menu = OnlineMenu.Audio; showControls() }, enabled = hasAudio)
                        if (!compactCinema) OnlineFullscreenIcon(Icons.Default.QueueMusic, "Up Next queue", { menu = OnlineMenu.Queue; showControls() })
                        OnlineFullscreenIcon(Icons.Default.LockOpen, "Lock screen", {
                            menu = null; gestureText = null; scrub = null; locked = true
                        })
                        OnlineFullscreenIcon(Icons.Default.MoreVert, "More options", { menu = OnlineMenu.More; showControls() })
                    }
                }
                if (loading && error == null) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp), color = VideoWhite, strokeWidth = 3.dp)
                } else if (error == null) {
                    androidx.compose.animation.AnimatedVisibility(visible = !pageMode && controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(if (compactCinema) 4.dp else 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnlineFullscreenIcon(Icons.Default.SkipPrevious, "Previous video", { onQueuePrevious(); showControls() }, enabled = player != null)
                            OnlineFullscreenIcon(Icons.Default.Replay10, "Back 10 seconds", { seekBy(-10_000L) }, enabled = seekable)
                            OnlineFullscreenIcon(if (wantsPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (wantsPlay) "Pause" else "Play", { onTogglePlay(); showControls() },
                                enabled = player != null, selected = true)
                            OnlineFullscreenIcon(Icons.Default.Forward10, "Forward 10 seconds", { seekBy(10_000L) }, enabled = seekable)
                            OnlineFullscreenIcon(Icons.Default.SkipNext, "Next video", { onQueueNext(); showControls() },
                                enabled = upcoming.isNotEmpty() || queueState.repeat == QueueRepeat.ALL)
                        }
                    }
                }
                error?.let { message ->
                    OnlineGlassPanel(Modifier.align(Alignment.Center).widthIn(max = 440.dp).fillMaxWidth()) {
                        Text(message, color = palette.foreground, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        SettingsButton(onClick = { showControls(); onRetry() }, modifier = Modifier.fillMaxWidth()) { Text("Retry playback") }
                    }
                }
                if (speedBeforeHold != null) {
                    Text("2×", color = VideoWhite, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = if (pageMode) 6.dp else 54.dp)
                            .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 4.dp))
                }
                gestureText?.let { value ->
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(value, color = VideoWhite, style = MaterialTheme.typography.labelLarge)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(visible = !pageMode && show, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                    Column(Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))))
                        .padding(top = 10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                if (duration > 0L) {
                                    Text(PlayerGestures.clock(displayPosition / 1000.0), color = VideoWhite, style = MaterialTheme.typography.labelLarge)
                                    Text(" / " + PlayerGestures.clock(duration / 1000.0),
                                        color = VideoWhite.copy(alpha = 0.70f), style = MaterialTheme.typography.labelLarge)
                                    val ahead = (buffered - position).coerceAtLeast(0L)
                                    if (ahead >= 1000L) Text("  ·  buffered " + PlayerGestures.clock(ahead / 1000.0),
                                        color = VideoWhite.copy(alpha = 0.65f), style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else if (player != null && player.isCurrentMediaItemLive) {
                                    Text("LIVE", color = VideoWhite, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (!audioOnly) OnlineFullscreenIcon(Icons.Default.AspectRatio,
                                "Video scaling: " + scaleNames.getOrElse(fitMode) { "Fit" }, {
                                    val next = OnlineFullscreenGestures.nextFit(fitMode)
                                    onFitMode(next); gestureText = scaleNames[next]; showControls()
                                })
                            OnlineFullscreenIcon(if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                if (fullscreen) "Exit fullscreen" else "Fullscreen", onFullscreen)
                        }
                        seekTimeline()
                    }
                }
            }
        }
        }
        if (pageMode) {
            var visibleCount by remember { mutableIntStateOf(20) }
            LazyColumn(Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                contentPadding = PaddingValues(bottom = 8.dp)) {
                item(key = "title") {
                    Column {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(Brush.verticalGradient(palette.icon))
                            .border(1.dp, palette.highlight.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                            .clickable { expandedTitle = !expandedTitle }.padding(start = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, color = palette.foreground, style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold, maxLines = if (expandedTitle) Int.MAX_VALUE else 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            OnlineIcon(if (expandedTitle) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                if (expandedTitle) "Collapse title" else "Expand title",
                                { expandedTitle = !expandedTitle }, size = 48.dp, visualSize = 32.dp)
                        }
                        Text(metadata, color = palette.secondary, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 4.dp, top = 3.dp))
                    }
                }
                item(key = "gap-title") { Spacer(Modifier.height(8.dp)) }
                item(key = "options") {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val count = if (audioOnly) 3 else 5
                        val tileWidth = ((maxWidth - 4.dp * (count - 1).toFloat()) / count.toFloat()).coerceIn(64.dp, 72.dp)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                            if (!audioOnly) OnlineOptionTile(Icons.Default.HighQuality, "Quality", qualityLabel, tileWidth, qualityEnabled) {
                                menu = OnlineMenu.Quality; showControls()
                            }
                            OnlineOptionTile(Icons.Default.Speed, "Speed", "${speed}×", tileWidth) { menu = OnlineMenu.Speed; showControls() }
                            OnlineOptionTile(Icons.Default.Headphones, "Audio", if (hasAudio) "Tracks" else "—", tileWidth, hasAudio) {
                                menu = OnlineMenu.Audio; showControls()
                            }
                            if (!audioOnly) OnlineOptionTile(Icons.Default.AspectRatio, "Fit", scaleNames.getOrElse(fitMode) { "Fit" }, tileWidth) {
                                menu = OnlineMenu.Scale; showControls()
                            }
                            OnlineBackgroundToggle(backgroundPlayback, tileWidth) { onBackgroundPlayback(it); showControls() }
                        }
                    }
                }
                item(key = "gap-options") { Spacer(Modifier.height(8.dp)) }
                item(key = "playback") {
                    OnlineGlassPanel(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Playback details", color = palette.foreground, fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { menu = OnlineMenu.Diagnostics; showControls() }) {
                                Icon(Icons.Default.Info, "Playback diagnostics", tint = palette.accent)
                            }
                        }
                        transport()
                        timeline()
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically) {
                            OnlineQueueAction(Icons.Default.SkipPrevious, "Previous video", onClick = onQueuePrevious)
                            OnlineQueueAction(Icons.Default.SkipNext, "Next video",
                                enabled = upcoming.isNotEmpty() || queueState.repeat == QueueRepeat.ALL, onClick = onQueueNext)
                            OnlineQueueAction(Icons.Default.Shuffle,
                                if (queueState.shuffleSeed == null) "Shuffle off" else "Shuffle on",
                                active = queueState.shuffleSeed != null, onClick = onQueueShuffle)
                            OnlineQueueAction(if (queueState.repeat == QueueRepeat.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                "Repeat ${queueState.repeat.name.lowercase()}", active = queueState.repeat != QueueRepeat.OFF,
                                onClick = onQueueRepeat)
                            OnlineQueueAction(Icons.Default.PlayCircleOutline,
                                if (queueState.autoplay) "Autoplay on" else "Autoplay off", active = queueState.autoplay,
                                onClick = { onQueueAutoplay(!queueState.autoplay) })
                            if (currentItem != null) OnlineQueueAction(Icons.Default.PlaylistAdd, "Save current video to playlist",
                                onClick = { playlistTarget = currentItem })
                        }
                        Spacer(Modifier.height(4.dp))
                        HorizontalDivider(color = palette.edge.copy(alpha = 0.35f))
                        Spacer(Modifier.height(6.dp))
                        val bufferLabel = if (duration > 0L)
                            "${(buffered.toDouble() / duration * 100).roundToInt().coerceIn(0, 100)}%" else "—"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Buffered", color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                            Text(bufferLabel, color = palette.foreground, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Stream mode", color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                            Text(if (player == null) "—" else if (adaptive) "Adaptive" else "Standard",
                                color = palette.foreground, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Middle swipe up: fullscreen · sides: brightness/volume · sideways: seek. Double tap to skip 10 seconds.",
                            color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
                item(key = "gap-queue") { Spacer(Modifier.height(8.dp)) }
                // Adjacent lazy items share a continuous surface. Only visible rows
                // compose thumbnails; no per-row card gaps or eager artwork requests.
                item(key = "queue-header") {
                    OnlineQueuePanelPart(top = true) {
                        Text("Up Next", color = palette.foreground, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium)
                        if (upcoming.isEmpty()) Text(if (loading) "Loading related videos…" else "No upcoming videos",
                            color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                        if (queueSaveFailed) Text("Queue could not be saved on this device.",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                items(upcoming.take(visibleCount), key = { "queue:${it.first.id}" }) { (entry, item) ->
                    OnlineQueuePanelPart {
                        var actions by remember { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .clickable { onQueueSelect(entry.id) }.padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                OnlineQueueThumbnail(item.page)
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, color = palette.foreground, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium)
                                    Text(item.uploader + if (item.duration > 0) " · " + PlayerGestures.clock(item.duration.toDouble()) else "",
                                        color = palette.secondary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Box {
                                IconButton(onClick = { actions = true }) {
                                    Icon(Icons.Default.MoreVert, "Options for ${item.title}", tint = palette.foreground)
                                }
                                DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                                    DropdownMenuItem(text = { Text("Play next") }, onClick = { actions = false; onQueueEnqueue(entry.id, true) })
                                    DropdownMenuItem(text = { Text("Save to playlist") }, onClick = { actions = false; playlistTarget = item })
                                    if (entry.origin == QueueOrigin.RELATED) {
                                        DropdownMenuItem(text = { Text("Add to queue") }, onClick = { actions = false; onQueueEnqueue(entry.id, false) })
                                    } else {
                                        DropdownMenuItem(text = { Text("Move up") }, onClick = { actions = false; onQueueMove(entry.id, -1) })
                                        DropdownMenuItem(text = { Text("Move down") }, onClick = { actions = false; onQueueMove(entry.id, 1) })
                                    }
                                    DropdownMenuItem(text = { Text("Remove") }, onClick = { actions = false; onQueueRemove(entry.id) })
                                }
                            }
                        }
                        HorizontalDivider(color = palette.edge.copy(alpha = 0.18f))
                    }
                }
                item(key = "queue-footer") {
                    OnlineQueuePanelPart(bottom = true) {
                        if (upcoming.size > visibleCount) {
                            TextButton(onClick = { visibleCount += 20 }) { Text("Show more (${upcoming.size - visibleCount})") }
                        }
                    }
                }
            }
        }
    }
    }
    }


    playlistTarget?.let { item ->
        OnlinePlaylistsDialog(onDismiss = { playlistTarget = null; showControls() }, saveItem = item)
    }
    if (menu == OnlineMenu.Diagnostics) {
        OnlineDiagnosticsDialog(diagnostics, onDismiss = { menu = null; showControls() })
    } else menu?.let { type ->
        var queueVisible by remember(type) { mutableIntStateOf(20) }
        val menuHeight = (LocalConfiguration.current.screenHeightDp - 150).coerceIn(80, 320).dp
        AlertDialog(
            onDismissRequest = { menu = null; showControls() },
            title = { Text(when (type) {
                OnlineMenu.Quality -> "Video quality"
                OnlineMenu.Speed -> "Playback speed"
                OnlineMenu.Audio -> "Audio tracks"
                OnlineMenu.Scale -> "Video scaling"
                OnlineMenu.Queue -> "Up Next"
                OnlineMenu.More -> "Playback options"
                OnlineMenu.Diagnostics -> "Playback diagnostics"
            }) },
            text = {
                Column(Modifier.heightIn(max = menuHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (type) {
                        OnlineMenu.Quality -> {
                            Text(if (adaptive) "Adaptive streaming available" else "Direct streams may briefly buffer when switched.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OnlineChoice("Auto · up to ${autoCap}p", requestedQuality == 0) { onQuality(0); menu = null; showControls() }
                            qualities.forEach { height ->
                                OnlineChoice("${height}p" + if (height == actualHeight) " · playing" else "", requestedQuality == height) {
                                    onQuality(height); menu = null; showControls()
                                }
                            }
                        }
                        OnlineMenu.Speed -> listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { value ->
                            OnlineChoice(if (value == 1f) "Normal (1×)" else "${value}×", speed == value) {
                                onSpeed(value); menu = null; showControls()
                            }
                        }
                        OnlineMenu.Audio -> {
                            OnlineChoice("Auto", false) { onAudio(null, 0); menu = null; showControls() }
                            var number = 0
                            tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { group ->
                                for (index in 0 until group.length) {
                                    if (!group.isTrackSupported(index)) continue
                                    val format = group.getTrackFormat(index)
                                    number++
                                    val label = format.label ?: format.language ?: "Track $number"
                                    val bitrate = if (format.bitrate > 0) " · ${format.bitrate / 1000} kbps" else ""
                                    OnlineChoice(label + bitrate, group.isTrackSelected(index)) {
                                        onAudio(group, index); menu = null; showControls()
                                    }
                                }
                            }
                        }
                        OnlineMenu.Scale -> scaleNames.forEachIndexed { index, label ->
                            OnlineChoice(label, fitMode == index) { onFitMode(index); menu = null; showControls() }
                        }
                        OnlineMenu.More -> {
                            if (!pageMode) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("Background playback")
                                    Text("Keep playing with screen off or another app open.",
                                        style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(checked = backgroundPlayback, onCheckedChange = onBackgroundPlayback)
                            }
                            if (!audioOnly) OnlineChoice("Video quality", false) { menu = OnlineMenu.Quality }
                            OnlineChoice("Playback speed", false) { menu = OnlineMenu.Speed }
                            if (hasAudio) OnlineChoice("Audio tracks", false) { menu = OnlineMenu.Audio }
                            OnlineChoice("Up Next", false) { menu = OnlineMenu.Queue }
                            OnlineChoice("Playback diagnostics", false) { menu = OnlineMenu.Diagnostics }
                            if (currentItem != null) OnlineChoice("Save to playlist", false) {
                                menu = null; playlistTarget = currentItem
                            }
                        }
                        OnlineMenu.Diagnostics -> Unit // The dedicated live dialog is shown above.
                        OnlineMenu.Queue -> {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Autoplay", modifier = Modifier.weight(1f))
                                Switch(checked = queueState.autoplay, onCheckedChange = onQueueAutoplay)
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = onQueueShuffle) { Text(if (queueState.shuffleSeed == null) "Shuffle off" else "Shuffle on") }
                                TextButton(onClick = onQueueRepeat) { Text("Repeat " + queueState.repeat.name.lowercase()) }
                            }
                            if (upcoming.isEmpty()) Text(if (loading) "Loading related videos…" else "No upcoming videos")
                            upcoming.take(queueVisible).forEach { (entry, item) ->
                                key(entry.id) {
                                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .clickable { menu = null; onQueueSelect(entry.id); showControls() }.padding(10.dp)) {
                                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                        Text(item.uploader + if (item.duration > 0) " · " + PlayerGestures.clock(item.duration.toDouble()) else "",
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (upcoming.size > queueVisible) TextButton(onClick = { queueVisible += 20 }) { Text("Show more") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { menu = null; showControls() }) { Text("Close") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnlineTimeline(played: Float, buffered: Float, enabled: Boolean,
    onChange: (Float) -> Unit, onFinish: () -> Unit, compact: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    val palette = onlinePlayerPalette()
    Slider(value = played, onValueChange = onChange, onValueChangeFinished = onFinish,
        enabled = enabled, interactionSource = source, modifier = Modifier.fillMaxWidth().then(if (compact) Modifier.height(40.dp) else Modifier),
        thumb = {
            Box(Modifier.size(if (compact) 14.dp else 18.dp).clip(CircleShape)
                .background(if (compact) VideoWhite else palette.thumb)
                .then(if (compact) Modifier else Modifier.border(1.dp, palette.edge, CircleShape)))
        },
        track = {
            Box(Modifier.fillMaxWidth().height(if (compact) 3.dp else 3.5.dp).clip(CircleShape).background(if (compact) VideoWhite.copy(alpha = 0.22f) else palette.track)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(buffered.coerceIn(0f, 1f)).background(if (compact) VideoWhite.copy(alpha = 0.45f) else palette.buffered))
                Box(Modifier.fillMaxHeight().fillMaxWidth(played.coerceIn(0f, 1f)).clip(CircleShape)
                    .background(Brush.horizontalGradient(if (compact) listOf(VideoWhite, VideoWhite)
                        else listOf(Color(0xFF8B5CF6), Color(0xFFC084FC)))))
            }
        })
}

@Composable
private fun OnlineOptionTile(icon: ImageVector, label: String, value: String, width: Dp,
    enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    val palette = onlinePlayerPalette()
    Box(Modifier.width(width).height(48.dp).settingsPress(source)
        .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth().height(38.dp).clip(shape)
            .background(Brush.verticalGradient(palette.icon))
            .advancedGlassSurface(radiusDp = 16f, style = 1f, interaction = source)
            .border(1.dp, Brush.linearGradient(listOf(palette.highlight.copy(alpha = if (palette.dark) 0.42f else 0.98f), palette.edge)), shape)
            .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            val tint = palette.foreground.copy(alpha = if (enabled) 1f else 0.42f)
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(value, color = palette.secondary.copy(alpha = if (enabled) 1f else 0.42f),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun OnlineGlassPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val reduced = LocalReducedEffects.current
    val palette = onlinePlayerPalette()
    Column(modifier.clip(shape)
        .background(Brush.verticalGradient(if (reduced) listOf(palette.flatPanel, palette.flatPanel) else palette.panel))
        .border(1.dp, Brush.linearGradient(listOf(palette.highlight.copy(alpha = 0.85f), palette.edge, Color(0xFF60A5FA).copy(alpha = 0.5f))), shape)
        .padding(12.dp), content = content)
}

@Composable
private fun OnlineIcon(icon: ImageVector, description: String, onClick: () -> Unit,
    enabled: Boolean = true, selected: Boolean = false, size: Dp = 48.dp, visualSize: Dp = size) {
    val source = remember { MutableInteractionSource() }
    val palette = onlinePlayerPalette()
    IconButton(onClick = onClick, enabled = enabled, interactionSource = source,
        modifier = Modifier.size(size).settingsPress(source)) {
        Box(Modifier.size(visualSize).clip(CircleShape)
            .background(Brush.verticalGradient(if (selected) listOf(Color(0xFF8B5CF6), Color(0xFF6330B5))
                else palette.icon))
            .advancedGlassSurface(radiusDp = 999f, style = if (selected) 2f else 1f, interaction = source)
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (palette.dark) 0.48f else 0.98f),
                if (selected) Color(0xFFA855F7) else palette.edge.copy(alpha = 0.7f))), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = (if (selected) VideoWhite else palette.foreground).copy(alpha = if (enabled) 1f else 0.35f),
                modifier = Modifier.size(if (selected) 28.dp else if (visualSize <= 32.dp) 18.dp else 22.dp))
        }
    }
}

/** Direct portrait toggle next to Fit; same state and callback as the fullscreen More switch. */
@Composable
private fun OnlineBackgroundToggle(checked: Boolean, width: Dp, onCheckedChange: (Boolean) -> Unit) {
    val palette = onlinePlayerPalette()
    val source = remember { MutableInteractionSource() }
    val tint = if (checked) VideoWhite else palette.foreground
    val shape = RoundedCornerShape(16.dp)
    IconToggleButton(checked = checked, onCheckedChange = onCheckedChange,
        interactionSource = source, modifier = Modifier.width(width).height(48.dp).settingsPress(source)) {
        Row(Modifier.fillMaxWidth().height(38.dp).clip(shape)
            .background(Brush.verticalGradient(if (checked)
                listOf(Color(0xFF8B5CF6), Color(0xFF6330B5)) else palette.icon))
            .advancedGlassSurface(radiusDp = 16f, style = if (checked) 2f else 1f, interaction = source)
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (palette.dark) 0.48f else 0.98f),
                if (checked) Color(0xFFA855F7) else palette.edge.copy(alpha = 0.7f))), shape)
            .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.MusicNote,
                if (checked) "Background playback on" else "Background playback off",
                tint = tint, modifier = Modifier.size(14.dp))
            Column {
                Text("BG", color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(if (checked) "ON" else "OFF", color = tint,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

/** Icon-only queue controls; active states remain visible and announced by description. */
@Composable
private fun OnlineQueueAction(icon: ImageVector, description: String, enabled: Boolean = true,
    active: Boolean = false, onClick: () -> Unit) {
    val palette = onlinePlayerPalette()
    val source = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, enabled = enabled, interactionSource = source,
        modifier = Modifier.size(48.dp).settingsPress(source)) {
        Box(Modifier.size(34.dp).clip(CircleShape)
            .background(if (active) palette.accent.copy(alpha = 0.18f) else Color.Transparent),
            contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = (if (active) palette.accent else palette.foreground)
                .copy(alpha = if (enabled) 1f else 0.38f), modifier = Modifier.size(21.dp))
        }
    }
}

/** One visual queue panel without retaining offscreen row compositions. */
@Composable
private fun OnlineQueuePanelPart(top: Boolean = false, bottom: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    val palette = onlinePlayerPalette()
    val shape = RoundedCornerShape(topStart = if (top) 24.dp else 0.dp,
        topEnd = if (top) 24.dp else 0.dp, bottomStart = if (bottom) 24.dp else 0.dp,
        bottomEnd = if (bottom) 24.dp else 0.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(palette.flatPanel)
        .padding(start = 12.dp, end = 8.dp, top = if (top) 12.dp else 0.dp,
            bottom = if (bottom) 8.dp else 0.dp), content = content)
}

/** Reuse the existing fixed-host, bounded memory thumbnail loader. */
@Composable
private fun OnlineQueueThumbnail(page: String) {
    val artwork = rememberOnlineThumbnail(page)
    val palette = onlinePlayerPalette()
    Box(Modifier.size(width = 80.dp, height = 45.dp).clip(RoundedCornerShape(8.dp))
        .background(palette.track), contentAlignment = Alignment.Center) {
        val bitmap = artwork.bitmap
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = palette.secondary,
                modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun OnlineChip(label: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val palette = onlinePlayerPalette()
    Box(Modifier.heightIn(min = 44.dp).settingsPress(source).clip(CircleShape)
        .background(Brush.verticalGradient(palette.chip))
        .border(1.dp, palette.edge.copy(alpha = if (palette.dark) 0.5f else 0.75f), CircleShape)
        .clickable(enabled = enabled, onClickLabel = description, interactionSource = source, indication = null, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = palette.foreground.copy(alpha = if (enabled) 1f else 0.4f), style = MaterialTheme.typography.labelLarge,
            maxLines = 1)
    }
}

@Composable
private fun OnlineChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) SettingsButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }
    else SettingsOutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

/** Lightweight fullscreen controls; leave the portrait glass components unchanged. */
@Composable
private fun OnlineFullscreenIcon(icon: ImageVector, description: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, selected: Boolean = false, backdrop: Boolean = false) {
    IconButton(onClick = onClick, enabled = enabled,
        modifier = modifier.size(if (selected) 64.dp else 48.dp).clip(CircleShape)
            .background(if (selected || backdrop) Color.Black.copy(alpha = 0.40f) else Color.Transparent)) {
        Icon(icon, description, tint = VideoWhite.copy(alpha = if (enabled) 1f else 0.38f),
            modifier = Modifier.size(if (selected) 36.dp else 26.dp))
    }
}

@Composable
private fun OnlineFullscreenChip(label: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
        .clickable(enabled = enabled, onClickLabel = description, onClick = onClick)
        .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = VideoWhite.copy(alpha = if (enabled) 1f else 0.38f),
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
