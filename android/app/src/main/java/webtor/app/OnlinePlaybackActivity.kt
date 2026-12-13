package webtor.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Independent HTTPS player. Re-resolve the page instead of persisting expiring CDN URLs. */
@androidx.annotation.OptIn(UnstableApi::class)
class OnlinePlaybackActivity : ComponentActivity() {
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var title by mutableStateOf("Online media")
    private var loading by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var page = ""
    private var maxHeight = 1080
    private var job: Job? = null
    private var generation = 0
    private var resolved: OnlineResolved? = null
    private var candidateIndex = 0
    private var refreshed = false
    private var resumeAt = 0L
    private var foreground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = intent.getStringExtra("page").orEmpty()
        if (OnlineService.fromPage(page) == null) { finish(); return }
        maxHeight = intent.getIntExtra("maxHeight", 1080).coerceIn(360, 2160)
        resumeAt = savedInstanceState?.getLong("position") ?: 0L
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val state by (application as WebtorApp).session.ui.collectAsState()
            GaleTheme(dark = state.darkTheme, theme = state.appTheme, reducedEffects = state.reducedEffects,
                dynamicColors = state.dynamicColors) {
                Column(Modifier.fillMaxSize().padding(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { finish() }) { Text("Back") }
                        Text(title, modifier = Modifier.weight(1f).padding(top = 10.dp), maxLines = 2)
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    AndroidView(factory = { ctx -> PlayerView(ctx).apply { useController = true } },
                        update = { view -> view.player = player }, modifier = Modifier.fillMaxWidth().weight(1f))
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                        Button(onClick = { refreshed = false; resolve(resumeAt) }) { Text("Retry with fresh stream") }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        if (OnlineService.fromPage(page) != null && player == null && job?.isActive != true) resolve(resumeAt)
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
                if (token != generation || isFinishing) return@launch
                resolved = result
                title = result.title
                candidateIndex = 0
                openCandidate()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (token == generation) { error = onlineError(e); loading = false }
            } catch (_: LinkageError) {
                if (token == generation) { error = "Online extractor is incompatible with this build. Check for an update."; loading = false }
            }
        }
    }

    private fun openCandidate() {
        val result = resolved ?: return
        val candidate = result.candidates.getOrNull(candidateIndex) ?: run {
            error = "Playback unavailable. Try again with a fresh stream or lower quality."; loading = false; return
        }
        releasePlayer()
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
            val primary = source(candidate.video)
            val media = candidate.audio?.let { MergingMediaSource(primary, source(it)) } ?: primary
            val p = ExoPlayer.Builder(this).build()
            player = p
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, maxHeight).build()
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (player !== p) return
                    loading = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE
                }
                override fun onPlayerError(failure: PlaybackException) {
                    if (player !== p || isFinishing) return
                    if (p.currentPosition > 0) resumeAt = p.currentPosition
                    // Do not release a player from inside its own listener.
                    lifecycleScope.launch {
                        kotlinx.coroutines.yield()
                        if (player !== p || isFinishing || !foreground) return@launch
                        if (!refreshed) { refreshed = true; resolve(resumeAt) }
                        else { candidateIndex++; openCandidate() }
                    }
                }
            })
            p.setMediaSource(media)
            if (!result.live && resumeAt > 0) p.seekTo(resumeAt)
            p.prepare()
            p.playWhenReady = foreground
        } catch (_: Exception) {
            releasePlayer()
            candidateIndex++
            if (candidateIndex < result.candidates.size) openCandidate()
            else { error = "No compatible stream could be opened."; loading = false }
        }
    }

    private fun releasePlayer() {
        val old = player
        player = null
        old?.release()
    }

    override fun onStop() {
        foreground = false
        player?.let { if (it.currentPosition > 0) resumeAt = it.currentPosition }
        generation++
        job?.cancel()
        job = null
        resolved = null
        releasePlayer()
        refreshed = false
        super.onStop()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("position", player?.currentPosition ?: resumeAt)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        generation++
        job?.cancel()
        releasePlayer()
        super.onDestroy()
    }
}
