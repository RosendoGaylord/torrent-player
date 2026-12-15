package webtor.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.*
import java.io.FileInputStream
import java.io.IOException

private fun DownloadTrackKey.label(): String = buildString {
    if (kind != DownloadTrackKind.AUDIO) {
        append(if (height > 0) height.toString() + "p" else "Video")
        if (fps > 0) append(" · " + fps + " fps")
    } else {
        append("Audio")
        if (bitrate > 0) append(" · " + bitrate + " kbps")
        if (language.isNotBlank()) append(" · " + language)
        if (audioType.isNotBlank()) append(" · " + audioType)
    }
    append(" · " + format.extension.uppercase())
    if (codec.isNotBlank()) append(" · " + codec)
}
internal fun DownloadTrackKey.mimeType(): String = when (format) {
    DownloadFormat.MP4 -> "video/mp4"
    DownloadFormat.WEBM -> "video/webm"
    DownloadFormat.M4A -> "audio/mp4"
    DownloadFormat.WEBM_AUDIO -> "audio/webm"
    DownloadFormat.MP3 -> "audio/mpeg"
    DownloadFormat.OGG, DownloadFormat.OPUS -> "audio/ogg"
}
private fun DownloadTrackKey.supportedForDownload(): Boolean {
    if (kind == DownloadTrackKind.MUXED) return true
    if (kind == DownloadTrackKind.AUDIO) return format != DownloadFormat.M4A || Build.VERSION.SDK_INT >= 28
    if (Build.VERSION.SDK_INT < 28) return false
    val c = codec.lowercase()
    return when (format) {
        DownloadFormat.MP4 -> c.startsWith("avc") || c.startsWith("hvc") || c.startsWith("hev") ||
            (c.startsWith("av01") && Build.VERSION.SDK_INT >= 34)
        DownloadFormat.WEBM -> c.startsWith("vp8") || c.startsWith("vp9") || c.startsWith("vp08") || c.startsWith("vp09")
        else -> false
    }
}
private fun DownloadTrackKey.supportedSecondary(): Boolean =
    format != DownloadFormat.WEBM_AUDIO || codec.startsWith("vorbis", true) || Build.VERSION.SDK_INT >= 29

@Composable
internal fun OnlineDownloadDialog(item: OnlineResult, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var catalog by remember(item.page) { mutableStateOf<OnlineDownloadCatalog?>(null) }
    var error by remember(item.page) { mutableStateOf<String?>(null) }
    var loading by remember(item.page) { mutableStateOf(true) }
    var adding by remember { mutableStateOf(false) }
    var primary by remember(item.page) { mutableStateOf<DownloadTrackKey?>(null) }
    var secondary by remember(item.page) { mutableStateOf<DownloadTrackKey?>(null) }
    LaunchedEffect(item.page) {
        try {
            catalog = NewPipeMediaProvider.downloadCatalog(item.page)
            val c = catalog ?: return@LaunchedEffect
            primary = c.video.firstOrNull { it.supportedForDownload() && (it.kind != DownloadTrackKind.VIDEO ||
                c.compatibleAudio(it).any { a -> a.supportedSecondary() }) } ?: c.audio.firstOrNull { it.supportedForDownload() }
            secondary = primary?.let { c.compatibleAudio(it).firstOrNull { a -> a.supportedSecondary() } }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Download formats are unavailable for this media." }
        finally { loading = false }
    }
    val c = catalog
    val p = primary
    val choice = p?.let { DownloadChoice(it, secondary) }
    AlertDialog(onDismissRequest = { if (!adding) onDismiss() }, title = { Text("Download media") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item { Text(item.title, style = MaterialTheme.typography.bodyMedium) }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (c != null) {
                    val video = c.video.filter { it.supportedForDownload() && (it.kind != DownloadTrackKind.VIDEO ||
                        c.compatibleAudio(it).any { a -> a.supportedSecondary() }) }
                    val audio = c.audio.filter { it.supportedForDownload() }
                    if (video.isEmpty() && audio.isEmpty()) item { Text("No compatible direct download is available.") }
                    if (video.isNotEmpty()) item { Text("Video", style = MaterialTheme.typography.titleSmall) }
                    items(video) { key ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            RadioButton(selected = primary == key, onClick = { primary = key; secondary = c.compatibleAudio(key).firstOrNull { it.supportedSecondary() } }, enabled = !adding)
                            Text(key.label(), Modifier.padding(top = 12.dp))
                        }
                    }
                    if (audio.isNotEmpty()) item { Text("Audio only", style = MaterialTheme.typography.titleSmall) }
                    items(audio) { key ->
                        Row(Modifier.fillMaxWidth()) {
                            RadioButton(selected = primary == key, onClick = { primary = key; secondary = null }, enabled = !adding)
                            Text(key.label(), Modifier.padding(top = 12.dp))
                        }
                    }
                    if (p?.kind == DownloadTrackKind.VIDEO) {
                        item { Text("Audio track", style = MaterialTheme.typography.titleSmall) }
                        items(c.compatibleAudio(p).filter { it.supportedSecondary() }) { key ->
                            Row(Modifier.fillMaxWidth()) {
                                RadioButton(selected = secondary == key, onClick = { secondary = key }, enabled = !adding)
                                Text(key.label(), Modifier.padding(top = 12.dp))
                            }
                        }
                    }
                    item { Text("Download only media you have permission to save. Completed files are automatically saved to your selected download folder. Resume may restart if the server changes the file.", style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !adding && c != null && choice != null && c.resolve(choice) != null, onClick = {
                val selected = choice ?: return@TextButton
                val chosen = c ?: return@TextButton
                adding = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { OnlineDownloadRuntime.jobs(context).add(chosen.page, chosen.title, selected) }
                        try { OnlineDownloadRuntime.start(context) }
                        catch (_: RuntimeException) { /* Saved queue can be started manually. */ }
                        onDismiss()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = "Could not save download request." }
                    finally { adding = false }
                }
            }) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !adding) { Text("Cancel") } })
}

@Composable
internal fun OnlineDownloadsDialog(onDismiss: () -> Unit) {
    OnlineDownloadsContent(onDismiss = onDismiss)
}

@Composable
internal fun OnlineDownloadsPanel(modifier: Modifier = Modifier, bottomContentPadding: Dp = 0.dp) {
    OnlineDownloadsContent(embedded = true, modifier = modifier, bottomContentPadding = bottomContentPadding, onDismiss = {})
}

@Composable
private fun OnlineDownloadsContent(embedded: Boolean = false, modifier: Modifier = Modifier,
    bottomContentPadding: Dp = 0.dp, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var jobs by remember { mutableStateOf<List<OnlineDownloadJob>>(emptyList()) }
    var saved by remember { mutableStateOf<Map<String, OnlineDownloadSavedProgress>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf<OnlineDownloadJob?>(null) }
    var deleting by remember { mutableStateOf<OnlineDownloadJob?>(null) }
    val progress by OnlineDownloadRuntime.progress.collectAsState()
    val serviceMessage by OnlineDownloadRuntime.message.collectAsState()
    var options by remember { mutableStateOf(OnlineDownloadOptions.read(context)) }
    var limitMenu by remember { mutableStateOf(false) }
    fun updateOptions(value: OnlineDownloadOptions) { options = value; value.save(context) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val selected = exporting
        exporting = null
        val uri: Uri? = result.data?.data
        if (selected != null && result.resultCode == android.app.Activity.RESULT_OK && uri != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val input = OnlineDownloadRuntime.readyFile(context, selected) ?: throw IOException("File missing")
                        val resolver = context.contentResolver
                        try {
                            FileInputStream(input).use { source ->
                                (resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open destination")).use { out ->
                                    val buffer = ByteArray(OnlineDownloadPolicy.BUFFER_BYTES)
                                    while (true) {
                                        ensureActive()
                                        val n = source.read(buffer)
                                        if (n < 0) break
                                        out.write(buffer, 0, n)
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
                            throw e
                        }
                    }
                    try {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, selected.choice.primary.mimeType())
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open downloaded media"))
                    } catch (_: Exception) { error = "File exported. Open it using a file manager." }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = "Export failed. The original download is still saved." }
                finally { busy = false }
            }
        }
    }
    suspend fun refreshJobs() {
        val snapshot = withContext(Dispatchers.IO) {
            val repository = OnlineDownloadRuntime.jobs(context)
            val entries = repository.list()
            entries to entries.mapNotNull { job ->
                repository.savedProgress(job.id)?.let { job.id to it }
            }.toMap()
        }
        jobs = snapshot.first
        saved = snapshot.second
    }
    LaunchedEffect(Unit) {
        while (true) {
            try { refreshJobs() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not read the saved downloads."; break }
            delay(700)
        }
    }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block(); refreshJobs() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Download action could not be completed." }
            finally { busy = false }
        }
    }
    val downloadList: @Composable () -> Unit = {
            LazyColumn(
                modifier = if (embedded) modifier else Modifier.heightIn(max = 400.dp),
                contentPadding = if (embedded) PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomContentPadding) else PaddingValues(0.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                item {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("Wi-Fi-only downloads", Modifier.weight(1f))
                            Switch(checked = options.wifiOnly, onCheckedChange = { updateOptions(options.copy(wifiOnly = it)) })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("Prioritize online playback", Modifier.weight(1f))
                            Switch(checked = options.prioritizePlayback, onCheckedChange = { updateOptions(options.copy(prioritizePlayback = it)) })
                        }
                        Box {
                            TextButton(onClick = { limitMenu = true }) {
                                Text("Speed limit: " + if (options.limitKiB == 0) "Unlimited" else options.limitKiB.toString() + " KiB/s")
                            }
                            DropdownMenu(expanded = limitMenu, onDismissRequest = { limitMenu = false }) {
                                OnlineDownloadRate.limitsKiB.forEach { limit ->
                                    DropdownMenuItem(text = { Text(if (limit == 0) "Unlimited" else limit.toString() + " KiB/s") },
                                        onClick = { updateOptions(options.copy(limitKiB = limit)); limitMenu = false })
                                }
                            }
                        }
                        Text("Settings apply the next time the download service starts. Wi-Fi-only binds media transfers, not all app traffic.", style = MaterialTheme.typography.labelSmall)
                        HorizontalDivider()
                    }
                }
                serviceMessage?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (jobs.isEmpty()) item { Text("No saved downloads yet.") }
                items(jobs, key = { it.id }) { job ->
                    val live = progress?.takeIf { it.id == job.id && job.state == DownloadJobState.RUNNING }
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(job.title, style = MaterialTheme.typography.titleSmall)
                        Text(job.choice.primary.label(), style = MaterialTheme.typography.labelSmall)
                        Text(job.state.name.lowercase().replaceFirstChar { it.uppercase() })
                        val durable = saved[job.id]
                        val bytes = live?.bytes ?: durable?.bytes
                        // A split-track total is known only once both lengths are known.
                        val total = live?.total?.takeIf { it > 0 } ?: durable?.total
                        val fraction = if (bytes != null && total != null && total > 0 && bytes in 0L..total)
                            (bytes.toDouble() / total).toFloat() else null
                        if (fraction != null) {
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                        } else if (job.state == DownloadJobState.RUNNING) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (bytes != null) {
                            val formatter = android.text.format.Formatter.formatFileSize(context, bytes)
                            val size = if (fraction != null && total != null) {
                                formatter + " / " + android.text.format.Formatter.formatFileSize(context, total) +
                                    " · " + (fraction * 100).toInt() + "%"
                            } else formatter + if (job.state == DownloadJobState.READY) "" else " · total unknown"
                            Text(if (job.state in setOf(DownloadJobState.PAUSED, DownloadJobState.FAILED)) "Saved: " + size else size)
                            if (job.state in setOf(DownloadJobState.PAUSED, DownloadJobState.FAILED) && bytes > 0)
                                Text("Resume depends on server file validation.", style = MaterialTheme.typography.labelSmall)
                        }
                        live?.let {
                            Text(android.text.format.Formatter.formatFileSize(context, it.speed) + "/s")
                            OnlineDownloadRate.etaSeconds(it.bytes, it.total, it.speed)?.let { seconds ->
                                Text("ETA: " + (seconds / 60) + "m " + (seconds % 60) + "s", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Row {
                            when (job.state) {
                                DownloadJobState.RUNNING -> TextButton(enabled = !busy, onClick = { action { OnlineDownloadRuntime.pause(context) } }) { Text("Pause") }
                                DownloadJobState.QUEUED -> {
                                    TextButton(enabled = !busy, onClick = { action { OnlineDownloadRuntime.start(context) } }) { Text("Start") }
                                    TextButton(enabled = !busy, onClick = { action { withContext(Dispatchers.IO) { OnlineDownloadRuntime.jobs(context).change(job.id, DownloadJobState.PAUSED) } } }) { Text("Pause") }
                                }
                                DownloadJobState.PAUSED, DownloadJobState.FAILED -> TextButton(enabled = !busy, onClick = {
                                    action {
                                        withContext(Dispatchers.IO) { OnlineDownloadRuntime.jobs(context).change(job.id, DownloadJobState.QUEUED) }
                                        OnlineDownloadRuntime.start(context)
                                    }
                                }) { Text(if (job.state == DownloadJobState.FAILED) "Retry" else "Resume") }
                                DownloadJobState.READY -> TextButton(enabled = !busy && exporting == null, onClick = {
                                    exporting = job
                                    val name = job.title.map { if (it.isLetterOrDigit() || it in " -_.") it else '_' }.joinToString("").trim().take(100).ifBlank { "CineTor media" }
                                    try {
                                        export.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                            .setType(job.choice.primary.mimeType()).putExtra(Intent.EXTRA_TITLE, name + "." + job.choice.primary.format.extension))
                                    } catch (_: Exception) { exporting = null; error = "No document picker is available." }
                                }) { Text("Save & open") }
                            }
                            if (job.state != DownloadJobState.RUNNING) TextButton(enabled = !busy && exporting == null, onClick = { deleting = job }) { Text("Remove") }
                        }
                        HorizontalDivider()
                    }
                }
            }
    }
    if (embedded) {
        downloadList()
    } else {
        AlertDialog(onDismissRequest = { if (!busy && exporting == null) onDismiss() },
            title = { Text("Online downloads") },
            text = downloadList,
            confirmButton = { TextButton(onClick = onDismiss, enabled = !busy && exporting == null) { Text("Close") } })
    }
    deleting?.let { job ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Remove download?") },
            text = { Text("This deletes the private download and partial files. Exported copies are not affected.") },
            confirmButton = { TextButton(onClick = { deleting = null; action { withContext(Dispatchers.IO) { OnlineDownloadRuntime.jobs(context).remove(job.id) } } }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
}
