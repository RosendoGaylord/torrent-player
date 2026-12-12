package webtor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class PerformanceMode(val label: String, val detail: String, val forwardMiB: Int, val backMiB: Int) {
    Balanced("Balanced", "Original CineTor tuning. Keeps your current RAM and speed settings.", 32, 16),
    Turbo("Turbo", "Fast peer discovery and more player read-ahead. Preserves Ghost Pro.", 64, 32),
    Cinema4K("4K Cinema", "Large player buffer for high bitrate streams. Existing hardware decoding policy.", 128, 64),
    WeakNetwork("Weak Network", "Larger read-ahead with moderate new connection activity.", 96, 48),
    BatterySaver("Battery Saver", "Fewer new peer dials and smaller player buffers; existing transfers continue.", 24, 8);

    data class Network(val dialRate: Int, val explore: Boolean)

    fun network(baseRate: Int, baselineExplore: Boolean, thermal: Int, ghostPro: Boolean = false): Network {
        val normal = when (this) {
            Balanced -> Network(baseRate, baselineExplore)
            Turbo -> Network(80, true)
            Cinema4K -> Network(80, false)
            WeakNetwork -> Network(40, false)
            BatterySaver -> Network(20, false)
        }
        // Android Severe (3) suppresses only extra discovery. Critical (4+) also
        // reduces new dials. Never change an existing transfer's bandwidth cap.
        return when {
            thermal >= 4 -> Network(minOf(normal.dialRate, 20), false)
            thermal >= 3 || ghostPro -> normal.copy(explore = false)
            else -> normal
        }
    }

    companion object {
        fun parse(value: String?): PerformanceMode = entries.firstOrNull { it.name == value } ?: Balanced
    }
}

enum class SwarmMode(val label: String, val detail: String) {
    Classic("Classic Swarm (v134)", "Original speed-first peer selection and discovery. Default."),
    Smart("Smart Swarm (v135)", "Experimental scoring with RTT, recent delivery and adaptive source history.");

    companion object {
        fun parse(value: String?): SwarmMode = entries.firstOrNull { it.name == value } ?: Classic
    }
}

internal fun performanceThermalLabel(status: Int) = when (status) {
    0 -> "None"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"; 4 -> "Critical"
    5 -> "Emergency"; 6 -> "Shutdown"; else -> "Unavailable"
}

@Composable
internal fun PerformanceSettings(state: UiState, select: (PerformanceMode) -> Unit, selectSwarm: (SwarmMode) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Performance mode", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Column(Modifier.selectableGroup()) {
            PerformanceMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth().selectable(selected = state.performanceMode == mode, role = Role.RadioButton,
                    onClick = { select(mode) }).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = state.performanceMode == mode, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(mode.label, fontWeight = FontWeight.SemiBold)
                        Text(mode.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        HorizontalDivider()
        Text("Swarm Controller", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Column(Modifier.selectableGroup()) {
            SwarmMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth().selectable(selected = state.swarmMode == mode, role = Role.RadioButton,
                    onClick = { selectSwarm(mode) }).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = state.swarmMode == mode, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(mode.label, fontWeight = FontWeight.SemiBold)
                        Text(mode.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(if (state.swarmApplied) "Engine confirmed: ${state.swarmMode.label}" else state.swarmError ?: "Waiting for engine confirmation",
            style = MaterialTheme.typography.bodySmall)
        Text("Applies to new dial selections and future burst trimming. Existing connections are not restarted; compare with a fresh torrent session.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        Text("Android thermal status: ${performanceThermalLabel(state.thermalStatus)}",
            color = if (state.thermalStatus >= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(when {
            state.thermalStatus >= 4 -> "Critical: new peer dials reduced; extra discovery off."
            state.thermalStatus >= 3 -> "Severe: extra peer exploration off. Current transfer speed and RAM settings unchanged."
            else -> "No thermal performance reduction. Android system protection remains active."
        }, style = MaterialTheme.typography.bodySmall)
        Text(if (state.performanceApplied) "Engine: ${state.performanceDialRate} new dials/s · exploration ${if (state.performanceExploration) "on" else "off"}"
            else state.performanceError ?: "Engine tuning not confirmed yet", style = MaterialTheme.typography.bodySmall)
        if (state.ghostProMode) Text("Ghost Pro preserved. Legacy peer-slot exploration is incompatible with it.", style = MaterialTheme.typography.bodySmall)
        Text("Next player open: ${state.performanceMode.forwardMiB} MiB forward / ${state.performanceMode.backMiB} MiB back buffer.",
            style = MaterialTheme.typography.bodySmall)
        Text("Torrent RAM limit and manual speed limits are unchanged. These are tuning profiles, not CPU quotas or guaranteed performance.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
