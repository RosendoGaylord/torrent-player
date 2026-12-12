package webtor.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class TrackerDnsMode(val id: String, val label: String, val needsCustom: Boolean = false) {
    System("system", "System DNS"),
    Cloudflare("cloudflare", "Cloudflare · DoH"),
    Google("google", "Google · DoH"),
    Quad9("quad9", "Quad9 · DoH"),
    AdGuard("adguard", "AdGuard · DoH"),
    CustomDns("custom-dns", "Custom DNS · IP address", true),
    CustomDoh("custom-doh", "Custom DNS-over-HTTPS", true);

    companion object {
        fun parse(id: String?) = entries.firstOrNull { it.id == id } ?: System
    }
}

@Composable
internal fun TrackerDnsSettings(state: UiState, apply: (TrackerDnsMode, String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var mode by remember(state.dnsMode) { mutableStateOf(state.dnsMode) }
    var custom by remember(state.dnsCustom) { mutableStateOf(state.dnsCustom) }
    var settingsError by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tracker DNS", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Experimental custom resolution for HTTP/HTTPS and UDP trackers. System is unchanged by default.",
            style = MaterialTheme.typography.bodySmall)
        Column(Modifier.selectableGroup()) {
            TrackerDnsMode.entries.forEach { option ->
                val feedback = rememberSettingsFeedback()
                val interaction = remember { MutableInteractionSource() }
                Row(Modifier.fillMaxWidth().settingsPress(interaction, pressedScale = 0.985f)
                    .selectable(selected = mode == option, role = Role.RadioButton, interactionSource = interaction,
                    indication = LocalIndication.current, onClick = { feedback(); mode = option }).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == option, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(option.label)
                }
            }
        }
        if (mode.needsCustom) {
            OutlinedTextField(value = custom, onValueChange = { custom = it }, singleLine = true,
                label = { Text(if (mode == TrackerDnsMode.CustomDoh) "HTTPS DoH endpoint" else "DNS server IP or IP:port") },
                placeholder = { Text(if (mode == TrackerDnsMode.CustomDoh) "https://resolver.example/dns-query" else "1.1.1.1") },
                modifier = Modifier.fillMaxWidth())
        }
        SettingsButton(onClick = { apply(mode, custom) }, enabled = state.engineReady && (!mode.needsCustom || custom.isNotBlank()),
            modifier = Modifier.fillMaxWidth()) { Text("Apply DNS") }
        Text(if (state.dnsApplied) "Engine configured: ${state.dnsMode.label}" else state.dnsError ?: "Resolver not confirmed yet",
            style = MaterialTheme.typography.bodySmall, color = if (state.dnsError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text("No automatic fallback to System DNS if the chosen resolver fails. DoH protects DNS requests, not torrent traffic. Existing pooled connections and cached UDP tracker addresses may retain the previous resolver; restart the app for a clean change. Custom DoH uses system DNS to bootstrap the resolver hostname.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        Text("Android Private DNS", fontWeight = FontWeight.SemiBold)
        Text("For TMDB, WebSocket trackers, DHT bootstrap and other app traffic, configure Android Private DNS separately in your device network settings.",
            style = MaterialTheme.typography.bodySmall)
        SettingsOutlinedButton(onClick = {
            settingsError = runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }.isFailure
        }, modifier = Modifier.fillMaxWidth()) { Text("Open Android network settings") }
        if (settingsError) Text("Open Settings → Network & internet → Private DNS manually.", style = MaterialTheme.typography.bodySmall)
    }
}
