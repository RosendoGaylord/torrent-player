package webtor.app

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import java.util.Locale

/** Observer only; never controls the decoder, scheduler or cache. */
internal class PlaybackProfiler(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private var opening: Long? = null
    private var started = false
    private var startup: Long? = null
    private var seeking: Long? = null
    private var lastSeek: Long? = null
    private var seeks = 0
    private var stalls = 0
    private var stallStart: Long? = null
    private var stallTotal = 0L
    private var source: String? = null
    private val rates = ArrayDeque<Pair<Long, Long>>()

    @Synchronized fun open() {
        opening = now()
        started = false
        startup = null
        seeking = null
        lastSeek = null
        seeks = 0
        stalls = 0
        stallStart = null
        stallTotal = 0
        source = null
        rates.clear()
    }

    @Synchronized fun seek() {
        finishStall(now())
        if (started) seeking = now()
    }

    @Synchronized fun seekTimeout() { seeking = null }

    @Synchronized fun restarted() {
        val t = now()
        if (!started) {
            startup = opening?.let { (t - it).coerceAtLeast(0) }
            started = true
            opening = null
        } else seeking?.let {
            lastSeek = (t - it).coerceAtLeast(0)
            seeks++
        }
        seeking = null
        finishStall(t)
    }

    @Synchronized fun gate(view: PlaybackGate.View, paused: Boolean) {
        val t = now()
        val stall = started && !paused && seeking == null && !view.seekPending &&
            !view.mpvSeeking && !view.waitingForLength && view.buffering
        if (stall && stallStart == null) {
            stalls++
            stallStart = t
        } else if (!stall) finishStall(t)
    }

    private fun finishStall(t: Long) {
        stallStart?.let { stallTotal += (t - it).coerceAtLeast(0) }
        stallStart = null
    }

    @Synchronized fun network(id: String, rate: Long) {
        if (id != source) { source = id; rates.clear() }
        val t = now()
        rates.addLast(t to rate.coerceAtLeast(0))
        while (rates.isNotEmpty() && (rates.first().first < t - 60_000 || rates.size > 64)) rates.removeFirst()
    }

    data class Snapshot(
        val startupMs: Long?, val seeking: Boolean, val lastSeekMs: Long?,
        val seeks: Int, val stalls: Int, val stallMs: Long, val speeds: List<Pair<Long, Long>>,
    ) {
        private fun seconds(ms: Long) = String.format(Locale.US, "%.2f s", ms / 1000.0)
        val startupLabel get() = startupMs?.let(::seconds) ?: "Opening…"
        val seekLabel get() = if (seeking) "Seeking…" else lastSeekMs?.let(::seconds) ?: "Not measured"
        val stallLabel get() = seconds(stallMs)
    }

    @Synchronized fun snapshot(): Snapshot {
        val t = now()
        return Snapshot(startup, seeking != null, lastSeek, seeks, stalls,
            stallTotal + (stallStart?.let { (t - it).coerceAtLeast(0) } ?: 0),
            rates.filter { it.first >= t - 60_000 }.map { (time, rate) -> (time - t) to rate })
    }
}

internal class PlaybackDeviceSampler(private val context: Context) {
    private var previousTime = SystemClock.elapsedRealtime()
    private var previousCpu = Process.getElapsedCpuTime()
    fun sample(): List<Pair<String, String>> {
        val time = SystemClock.elapsedRealtime()
        val cpu = Process.getElapsedCpuTime()
        val elapsed = time - previousTime
        val used = cpu - previousCpu
        previousTime = time; previousCpu = cpu
        // Process CPU time includes all threads. 100% is one busy logical CPU.
        val cpuLabel = if (elapsed >= 100 && used >= 0)
            String.format(Locale.US, "%.1f%% (one core = 100%%)", used * 100.0 / elapsed)
        else "Sampling…"
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermal = if (Build.VERSION.SDK_INT >= 29) when (power.currentThermalStatus) {
            0 -> "None"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"
            4 -> "Critical"; 5 -> "Emergency"; 6 -> "Shutdown"; else -> "Unknown"
        } else "Unavailable"
        return listOf(
            "App process CPU" to cpuLabel,
            "Android thermal status" to thermal,
            "System RAM available" to "${memory.availMem / 1048576} / ${memory.totalMem / 1048576} MiB",
            "Memory pressure" to if (memory.lowMemory) "Low memory" else "Normal",
        )
    }
}

@Composable
internal fun PlaybackSpeedGraph(samples: List<Pair<Long, Long>>) {
    if (samples.isEmpty()) { Text("Waiting for torrent speed samples"); return }
    val peak = samples.maxOf { it.second }.coerceAtLeast(1)
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        for (i in 0..2) {
            val y = size.height * i / 2
            drawLine(grid, Offset(0f, y), Offset(size.width, y))
        }
        val path = Path()
        samples.forEachIndexed { index, (time, rate) ->
            val x = ((time + 60_000L) / 60_000f).coerceIn(0f, 1f) * size.width
            val y = size.height * (1f - rate.toFloat() / peak.toFloat())
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            if (samples.size == 1) drawCircle(color, 3.dp.toPx(), Offset(x, y))
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
    Text("Peak ${formatSpeed(peak)} · latest ${formatSpeed(samples.last().second)}",
        style = MaterialTheme.typography.labelSmall)
}
