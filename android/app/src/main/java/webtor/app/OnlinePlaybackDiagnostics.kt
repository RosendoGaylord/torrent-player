package webtor.app

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.analytics.AnalyticsListener
import java.util.Locale

internal data class OnlineDiagnosticSnapshot(
    val decoderName: String?,
    val media: List<Pair<String, String>>,
    val timing: List<Pair<String, String>>,
)

private fun seconds(ms: Long?): String = ms?.let { String.format(Locale.US, "%.2f s", it / 1000.0) } ?: "Not measured"
private fun mbps(bits: Long?): String = bits?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.2f Mbps", it / 1_000_000.0) } ?: "Unavailable"
private fun mib(bytes: Long): String = "${bytes / 1_048_576L} MiB"

/** Read-only listener for one source attempt; all player reads are on its application thread.
 * No URLs, identifiers, network interception, file writes or player-setting changes. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class OnlinePlaybackDiagnostics(
    private val player: ExoPlayer,
    private val transport: String,
    private val paired: Boolean,
    requestedPlay: Boolean,
    private val dedicatedAudio: Boolean = false,
) : Player.Listener, AnalyticsListener {
    private val timing = OnlinePlaybackTiming()
    private var decoderName: String? = null
    private var estimate: Long? = null
    private var estimateAt: Long? = null
    private var closed = false
    private var sampleAt = 0L
    private var sampleFrames: Int? = null
    private var samplePlaying = false

    private fun resetFpsSample() {
        sampleAt = 0L
        sampleFrames = null
        samplePlaying = false
    }

    init {
        timing.observe(SystemClock.elapsedRealtime(), requestedPlay, false, false)
        player.addListener(this)
        try {
            player.addAnalyticsListener(this)
        } catch (failure: Exception) {
            player.removeListener(this)
            throw failure
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (closed) return
        timing.observe(SystemClock.elapsedRealtime(),
            player.playWhenReady && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            player.playbackState == Player.STATE_BUFFERING, player.isPlaying)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) { resetFpsSample() }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (!closed && reason == Player.DISCONTINUITY_REASON_SEEK) {
            timing.seek(SystemClock.elapsedRealtime())
            resetFpsSample()
        }
    }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
        initializedTimestampMs: Long, initializationDurationMs: Long) {
        if (!closed) {
            this.decoderName = decoderName
            resetFpsSample()
        }
    }

    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
        if (this.decoderName == decoderName) {
            this.decoderName = null
            resetFpsSample()
        }
    }

    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int,
        totalBytesLoaded: Long, bitrateEstimate: Long) {
        if (!closed && bitrateEstimate > 0 && totalBytesLoaded > 0) {
            estimate = bitrateEstimate
            estimateAt = SystemClock.elapsedRealtime()
        }
    }

    fun snapshot(): OnlineDiagnosticSnapshot? {
        if (closed) return null
        val now = SystemClock.elapsedRealtime()
        val video = player.videoFormat
        val audio = player.audioFormat
        val size = player.videoSize
        val counters = player.videoDecoderCounters
        counters?.ensureUpdated()
        val dropped = counters?.droppedBufferCount
        val rendered = counters?.renderedOutputBufferCount
        val videoPlaying = player.isPlaying && player.currentTracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_VIDEO)
        val fps = OnlineRenderPolicy.outputFps(sampleFrames, rendered, now - sampleAt, videoPlaying, samplePlaying)
        sampleAt = now
        sampleFrames = rendered
        samplePlaying = videoPlaying
        val tunnelingRequested = (player.trackSelector as? DefaultTrackSelector)?.parameters?.tunnelingEnabled == true
        val totalFrames = (dropped?.toLong() ?: 0L) + (rendered?.toLong() ?: 0L)
        val state = when {
            player.playerError != null -> "Error (${player.playerError?.errorCode})"
            player.playbackState == Player.STATE_ENDED -> "Ended"
            player.playbackState == Player.STATE_BUFFERING -> "Buffering"
            player.isPlaying -> "Playing"
            player.playbackState == Player.STATE_READY -> "Paused / suppressed"
            else -> "Preparing"
        }
        return OnlineDiagnosticSnapshot(decoderName,
            listOf(
                "Playback" to state,
                "Stream type" to (transport + if (dedicatedAudio) " · dedicated audio" else if (paired) " · separate A/V" else ""),
                "Tunneling preference" to if (tunnelingRequested) "Requested (device-dependent)" else "Off",
                "Decoder name" to (decoderName ?: "Unavailable"),
                "Video codec" to (video?.codecs ?: video?.sampleMimeType ?: "Unavailable"),
                "Audio codec" to (audio?.codecs ?: audio?.sampleMimeType ?: "Unavailable"),
                "Resolution" to (if (size.width > 0 && size.height > 0) "${size.width} × ${size.height}" else "Unavailable"),
                "Source FPS" to (video?.frameRate?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.2f fps", it) } ?: "Unavailable"),
                "Renderer output FPS" to (fps?.let { String.format(Locale.US, "%.1f fps", it) } ?: "Not sampled"),
                "Dropped frames" to (dropped?.toString() ?: "Unavailable"),
                "Rendered frames" to (rendered?.toString() ?: "Unavailable"),
                "Dropped-frame ratio" to (if (dropped != null && totalFrames > 0) String.format(Locale.US, "%.2f%%", dropped * 100.0 / totalFrames) else "Unavailable"),
                "Video bitrate (declared)" to mbps(video?.averageBitrate?.takeIf { it > 0 }?.toLong()),
                "Video peak bitrate (declared)" to mbps(video?.peakBitrate?.takeIf { it > 0 }?.toLong()),
                "Audio bitrate (declared)" to mbps(audio?.averageBitrate?.takeIf { it > 0 }?.toLong()),
                "Buffered ahead" to seconds(player.totalBufferedDuration.coerceAtLeast(0L)),
                "Bandwidth estimate" to (if (estimateAt != null) mbps(estimate) else "Not sampled"),
                "Bandwidth sample age" to seconds(estimateAt?.let { (now - it).coerceAtLeast(0L) }),
            ),
            listOf(
                "Play request → playing" to seconds(timing.startupMs),
                "Last seek → playing" to seconds(timing.lastSeekMs),
                "Completed seeks" to timing.completedSeeks.toString(),
                "Playback stalls" to timing.stalls.toString(),
                "Time stalled" to seconds(timing.totalStalledMs(now)),
            )
        )
    }

    fun close() {
        if (closed) return
        closed = true
        try { player.removeListener(this) }
        finally { player.removeAnalyticsListener(this) }
    }
}

/** Only instantiated and sampled while the dialog is visible; run sample() on IO.
 * CPU percentage is for the whole app process, with one core = 100%. */
internal class OnlineDeviceDiagnostics(private val context: Context) {
    private var cpuAt = SystemClock.elapsedRealtime()
    private var cpuMs = Process.getElapsedCpuTime()
    private var lastCodec: String? = null
    private var codecType = "Unavailable"

    fun sample(decoderName: String?): List<Pair<String, String>> {
        if (decoderName != lastCodec) {
            lastCodec = decoderName
            codecType = if (decoderName != null && Build.VERSION.SDK_INT >= 29) runCatching {
                val codec = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { it.name == decoderName }
                when {
                    codec == null -> "Unavailable"
                    codec.isHardwareAccelerated -> "Hardware"
                    codec.isSoftwareOnly -> "Software"
                    else -> "Unavailable"
                }
            }.getOrDefault("Unavailable") else "Unavailable"
        }
        val now = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        val delta = now - cpuAt
        val load = if (delta >= 500L) String.format(Locale.US, "%.1f%%", (cpu - cpuMs).coerceAtLeast(0L) * 100.0 / delta) else "Sampling…"
        if (delta >= 500L) { cpuAt = now; cpuMs = cpu }
        val memory = runCatching {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return@runCatching null
            ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        }.getOrNull()
        val thermal = if (Build.VERSION.SDK_INT >= 29) runCatching {
            when (context.getSystemService(PowerManager::class.java)?.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "None"
                PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
                else -> "Unavailable"
            }
        }.getOrDefault("Unavailable") else "Unavailable"
        val runtime = Runtime.getRuntime()
        return listOf(
            "Decoder type (OS reported)" to codecType,
            "App process CPU" to load,
            "Native heap allocated" to mib(Debug.getNativeHeapAllocatedSize()),
            "App Java heap used" to mib((runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)),
            "System RAM available" to (memory?.let { "${mib(it.availMem)} / ${mib(it.totalMem)}" } ?: "Unavailable"),
            "System memory pressure" to (memory?.let { if (it.lowMemory) "Low memory" else "Normal" } ?: "Unavailable"),
            "Android thermal status" to thermal,
        )
    }
}
