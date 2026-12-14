package webtor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Observes existing playback; the dialog never pauses, seeks or replaces the player. */
@Composable
internal fun OnlineDiagnosticsDialog(diagnostics: OnlinePlaybackDiagnostics?, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var sample by remember(diagnostics) { mutableStateOf<OnlineDiagnosticSnapshot?>(null) }
    var system by remember(diagnostics) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(diagnostics, context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val device = OnlineDeviceDiagnostics(context)
            while (true) {
                // Player reads stay on its application thread. OS queries do not.
                val current = runCatching { diagnostics?.snapshot() }.getOrNull()
                sample = current
                system = withContext(Dispatchers.IO) {
                    try { device.sample(current?.decoderName) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { listOf("Device metrics" to "Unavailable") }
                }
                delay(1000)
            }
        }
    }
    val height = (LocalConfiguration.current.screenHeightDp - 145).coerceIn(80, 560).dp
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Playback diagnostics") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = height).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sample == null) Text("Waiting for an active stream…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                sample?.let { info ->
                    Text("Video & network", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    DiagnosticRows(info.media)
                    HorizontalDivider()
                    Text("Source attempt performance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    DiagnosticRows(info.timing)
                    HorizontalDivider()
                }
                Text("Device performance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                DiagnosticRows(system)
                Text("Updates about once a second while open. Frame counts are for the active video renderer; timings reset on source replacement and exclude extraction time. Stall timing excludes initial loading, seeks and pauses. CPU is whole-app usage (one core = 100%); heap figures are allocator estimates. Bandwidth is an estimate, not current download speed. Declared bitrate and source FPS may be unavailable.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun DiagnosticRows(rows: List<Pair<String, String>>) {
    rows.forEach { (label, value) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium)
        }
    }
}
