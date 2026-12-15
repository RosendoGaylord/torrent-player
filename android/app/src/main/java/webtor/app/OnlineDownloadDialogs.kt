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
import java.io.IOException
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.sync.withLock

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
    val sizes = remember(c) { mutableStateMapOf<DownloadTrackKey, OnlineTransferSize>() }
    var checkingSizes by remember(c) { mutableStateOf(true) }
    val displayVideo = remember(c) { c?.video.orEmpty().filter { it.supportedForDownload() &&
        (it.kind != DownloadTrackKind.VIDEO || c?.compatibleAudio(it).orEmpty().any { a -> a.supportedSecondary() }) } }
    val displayAudio = remember(c) { c?.audio.orEmpty().filter { it.supportedForDownload() } }
    fun trackSize(key: DownloadTrackKey): OnlineTransferSize? =
        sizes[key] ?: OnlineSizePolicy.hint(c?.trackForSize(key)?.lengthHint)
    fun choiceSize(key: DownloadTrackKey, audioKey: DownloadTrackKey?): OnlineTransferSize? =
        c?.resolve(DownloadChoice(key, audioKey))?.let { tracks ->
            OnlineSizePolicy.total(tracks.map { trackSize(it.key) })
        }
    fun sizeText(size: OnlineTransferSize?): String = when {
        size != null -> (if (size.estimated) "~" else "") +
            android.text.format.Formatter.formatFileSize(context, size.bytes)
        checkingSizes -> "Checking…"
        else -> "Unknown"
    }
    LaunchedEffect(c) {
        if (c == null) return@LaunchedEffect
        try {
            val secondaryKeys = displayVideo.flatMap { c.compatibleAudio(it).filter { a -> a.supportedSecondary() } }
            val keys = (listOfNotNull(primary, secondary) + displayVideo + displayAudio + secondaryKeys).distinct()
            val groups = keys.mapNotNull(c::trackForSize).groupBy { it.url }.values.take(32)
            val client = withContext(Dispatchers.IO) { OnlineDownloadSizeProbe.client() }
            withTimeoutOrNull(25_000L) {
                for (batch in groups.chunked(2)) {
                    val results = coroutineScope {
                        batch.map { tracks -> async {
                            tracks to OnlineDownloadSizeProbe.read(client, tracks.first())
                        } }.awaitAll()
                    }
                    for ((tracks, measured) in results) {
                        if (measured != null) tracks.forEach { sizes[it.key] = measured }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Size discovery never blocks the actual download. */ }
        finally { checkingSizes = false }
    }
    AlertDialog(onDismissRequest = { if (!adding) onDismiss() }, title = { Text("Download media") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item { Text(item.title, style = MaterialTheme.typography.bodyMedium) }
                if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (c != null) {
                    val video = displayVideo
                    val audio = displayAudio
                    if (video.isEmpty() && audio.isEmpty()) item { Text("No compatible direct download is available.") }
                    if (video.isNotEmpty()) item { Text("Video", style = MaterialTheme.typography.titleSmall) }
                    items(video) { key ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            RadioButton(selected = primary == key, onClick = { primary = key; secondary = c.compatibleAudio(key).firstOrNull { it.supportedSecondary() } }, enabled = !adding)
                            val paired = if (primary == key) secondary else c.compatibleAudio(key).firstOrNull { it.supportedSecondary() }
                            OnlineSizeLabel(key.label(), sizeText(choiceSize(key, paired)))
                        }
                    }
                    if (audio.isNotEmpty()) item { Text("Audio only", style = MaterialTheme.typography.titleSmall) }
                    items(audio) { key ->
                        Row(Modifier.fillMaxWidth()) {
                            RadioButton(selected = primary == key, onClick = { primary = key; secondary = null }, enabled = !adding)
                            OnlineSizeLabel(key.label(), sizeText(trackSize(key)))
                        }
                    }
                    if (p?.kind == DownloadTrackKind.VIDEO) {
                        item { Text("Audio track", style = MaterialTheme.typography.titleSmall) }
                        items(c.compatibleAudio(p).filter { it.supportedSecondary() }) { key ->
                            Row(Modifier.fillMaxWidth()) {
                                RadioButton(selected = secondary == key, onClick = { secondary = key }, enabled = !adding)
                                OnlineSizeLabel(key.label(), sizeText(trackSize(key)))
                            }
                        }
                    }
                    item { Text("Download only media you have permission to save. Completed files are automatically saved to your selected download folder. Resume may restart if the server changes the file.", style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (p != null) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Selected transfer size", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text(sizeText(choiceSize(p, secondary)), color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                }
                Text("Video sizes include selected/default audio. ~ = extractor estimate. Final file size may differ.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun OnlineSizeLabel(label: String, size: String) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(size, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.End))
    }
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
    var published by remember { mutableStateOf<Map<String, PublishedDownload>>(emptyMap()) }
    var pendingSaves by remember { mutableStateOf<Set<String>>(emptySet()) }
    val triedSaves = remember { mutableSetOf<String>() }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<OnlineDownloadJob?>(null) }
    var renaming by remember { mutableStateOf<OnlineDownloadJob?>(null) }
    var renameText by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<OnlineDownloadJob?>(null) }
    var filter by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("Recent") }
    var sortMenu by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    val transfers by OnlineDownloadRuntime.live.collectAsState()
    val saving by OnlineDownloadRuntime.saving.collectAsState()
    val serviceMessage by OnlineDownloadRuntime.message.collectAsState()
    var options by remember { mutableStateOf(OnlineDownloadOptions.read(context)) }
    var slotsMenu by remember { mutableStateOf(false) }
    var limitMenu by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(OnlineDownloadStorage.location(context)) }
    fun updateOptions(value: OnlineDownloadOptions) { options = value; value.save(context) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                OnlineDownloadStorage.setFolder(context, uri)
                location = OnlineDownloadStorage.location(context)
            } catch (_: Exception) { error = "Folder permission was not granted." }
        }
    }
    suspend fun refreshJobs() {
        val snapshot = withContext(Dispatchers.IO) {
            val repository = OnlineDownloadRuntime.jobs(context)
            val entries = repository.list()
            Triple(entries, entries.mapNotNull { job ->
                repository.savedProgress(job.id)?.let { job.id to it }
            }.toMap(), entries.filter { it.state == DownloadJobState.READY }.mapNotNull { job ->
                runCatching { OnlineDownloadStorage.receipt(context, job) }.getOrNull()?.let { job.id to it }
            }.toMap() to entries.filter { it.state == DownloadJobState.READY && runCatching {
                java.io.File(repository.directory(it.id), "auto-save").isFile
            }.getOrDefault(false) }.map { it.id }.toSet())
        }
        jobs = snapshot.first; saved = snapshot.second; published = snapshot.third.first
        pendingSaves = snapshot.third.second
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
        error = null
        scope.launch {
            try { block(); refreshJobs() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Download action could not be completed. Check file access and free space." }
            finally { busy = false }
        }
    }
    // Recover a pending publication once per Library visit. Do not compete with
    // a running transfer, and serialize with the service's publication.
    LaunchedEffect(pendingSaves, saving, busy, jobs) {
        if (busy || saving != null || jobs.any { it.state == DownloadJobState.RUNNING }) return@LaunchedEffect
        val job = jobs.firstOrNull { it.id in pendingSaves && it.id !in triedSaves } ?: return@LaunchedEffect
        triedSaves.add(job.id)
        action {
            OnlineDownloadRuntime.saving.value = job.id
            try {
                withContext(Dispatchers.IO) { OnlineDownloadRuntime.storageLock.withLock {
                    OnlineDownloadStorage.publish(context, job)
                } }
            } finally { OnlineDownloadRuntime.saving.value = null }
        }
    }
    fun play(job: OnlineDownloadJob) {
        action {
            val uri = withContext(Dispatchers.IO) { OnlineDownloadStorage.playbackUri(context, job) }
            context.startActivity(Intent(Intent.ACTION_VIEW).setClass(context, PlayerActivity::class.java)
                .setDataAndType(uri, job.choice.primary.mimeType())
                .putExtra("title", job.title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
    fun share(job: OnlineDownloadJob) {
        action {
            val uri = withContext(Dispatchers.IO) { OnlineDownloadStorage.playbackUri(context, job) }
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                .setType(job.choice.primary.mimeType()).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = android.content.ClipData.newRawUri(job.title, uri) }, "Share downloaded media"))
        }
    }
    val visible = remember(jobs, filter, query, sort, saved, published) {
        val filtered = jobs.filter { job ->
            (query.isBlank() || job.title.contains(query, true) || published[job.id]?.name?.contains(query, true) == true) &&
                when (filter) {
                    "Downloading" -> job.state in setOf(DownloadJobState.RUNNING, DownloadJobState.QUEUED)
                    "Paused" -> job.state == DownloadJobState.PAUSED
                    "Completed" -> job.state == DownloadJobState.READY
                    "Failed" -> job.state == DownloadJobState.FAILED
                    else -> true
                }
        }
        when (sort) {
            "Name" -> filtered.sortedBy { (published[it.id]?.name ?: it.title).lowercase() }
            "Size" -> filtered.sortedByDescending { saved[it.id]?.bytes ?: 0L }
            else -> filtered.asReversed()
        }
    }
    fun size(bytes: Long) = android.text.format.Formatter.formatFileSize(context, bytes)
    val downloadList: @Composable () -> Unit = {
        LazyColumn(
            modifier = if (embedded) modifier else Modifier.heightIn(max = 480.dp),
            contentPadding = if (embedded) PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomContentPadding) else PaddingValues(0.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            serviceMessage?.let { item { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } }
            item {
                OnlineDownloadGlass {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Downloads", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${jobs.size} items · ${size(saved.values.sumOf { it.bytes })} media", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { settings = !settings }) {
                            Icon(Icons.Default.Settings, contentDescription = "Download settings")
                        }
                    }
                    if (settings) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Wi-Fi-only", Modifier.weight(1f))
                            Switch(checked = options.wifiOnly, onCheckedChange = { updateOptions(options.copy(wifiOnly = it)) })
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Prioritize playback", Modifier.weight(1f))
                            Switch(checked = options.prioritizePlayback, onCheckedChange = { updateOptions(options.copy(prioritizePlayback = it)) })
                        }
                        Box {
                            TextButton(onClick = { slotsMenu = true }) {
                                Text("Simultaneous downloads: ${options.simultaneous}")
                            }
                            DropdownMenu(expanded = slotsMenu, onDismissRequest = { slotsMenu = false }) {
                                DownloadConcurrency.choices.forEach { slots ->
                                    DropdownMenuItem(text = {
                                        Text(if (slots == DownloadConcurrency.DEFAULT) "$slots (Default)" else slots.toString())
                                    }, onClick = {
                                        updateOptions(options.copy(simultaneous = slots))
                                        slotsMenu = false
                                    })
                                }
                            }
                        }
                        Box {
                            TextButton(onClick = { limitMenu = true }) {
                                Text("Speed: " + if (options.limitKiB == 0) "Unlimited" else "${options.limitKiB} KiB/s")
                            }
                            DropdownMenu(expanded = limitMenu, onDismissRequest = { limitMenu = false }) {
                                OnlineDownloadRate.limitsKiB.forEach { limit ->
                                    DropdownMenuItem(text = { Text(if (limit == 0) "Unlimited" else "$limit KiB/s") },
                                        onClick = { updateOptions(options.copy(limitKiB = limit)); limitMenu = false })
                                }
                            }
                        }
                        Text("Save location", style = MaterialTheme.typography.labelMedium)
                        Text(location, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(enabled = !busy, onClick = { folderPicker.launch(null) }) { Text("Change folder") }
                            if (Build.VERSION.SDK_INT >= 29) TextButton(enabled = !busy, onClick = {
                                OnlineDownloadStorage.setFolder(context, null)
                                location = OnlineDownloadStorage.location(context)
                            }) { Text("Default") }
                        }
                        Text("Network settings apply to the next download session. Folder changes apply to future saves.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (Build.VERSION.SDK_INT < 29 && OnlineDownloadStorage.folder(context) == null)
                            Text("Choose a folder once to enable automatic saving on this Android version.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (jobs.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = query, onValueChange = { query = it },
                            modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(18.dp),
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            placeholder = { Text("Search downloads") })
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.Default.Sort, contentDescription = "Sort downloads: $sort") }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                listOf("Recent", "Name", "Size").forEach { kind ->
                                    DropdownMenuItem(text = { Text(kind) }, onClick = { sort = kind; sortMenu = false })
                                }
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All", "Downloading", "Paused", "Completed", "Failed").forEach { kind ->
                            FilterChip(selected = filter == kind, onClick = { filter = kind }, label = { Text(kind) })
                        }
                    }
                }
            }
            if (visible.isEmpty()) item {
                OnlineDownloadGlass {
                    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Download, null, Modifier.size(50.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(if (jobs.isEmpty()) "No downloads yet" else "No matching downloads", fontWeight = FontWeight.SemiBold)
                        Text(if (jobs.isEmpty()) "Save a video or audio track from the online player." else "Try another filter or search.",
                            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(visible, key = { it.id }) { job ->
                val transfer = transfers[job.id]?.takeIf { job.state == DownloadJobState.RUNNING }
                val live = transfer?.sample
                val graph = transfer?.graph.orEmpty()
                val durable = saved[job.id]
                val receipt = published[job.id]
                val bytes = live?.bytes ?: durable?.bytes
                val verifiedTotal = live?.total?.takeIf { it > 0 } ?: durable?.total
                val hint = transfer?.estimate
                val total = verifiedTotal ?: hint?.takeIf { bytes != null && it > bytes }
                val estimated = verifiedTotal == null && total != null
                val fraction = if (bytes != null && total != null && total > 0 && bytes in 0L..total)
                    (bytes.toDouble() / total).toFloat() else null
                val savingThis = saving == job.id
                val processing = transfer?.processing == true
                val ready = job.state == DownloadJobState.READY && !savingThis
                val status = when {
                    savingThis -> "Saving"
                    processing -> "Processing"
                    ready -> if (receipt != null) "Completed" else "Ready · private file"
                    job.state == DownloadJobState.RUNNING -> "Downloading"
                    else -> job.state.name.lowercase().replaceFirstChar { it.uppercase() }
                }
                var more by remember { mutableStateOf(false) }
                OnlineDownloadGlass {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OnlineDownloadThumbnail(job, receipt, ready, onPlay = { play(job) })
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(job.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(job.choice.primary.label(), style = MaterialTheme.typography.labelSmall,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(status, color = if (ready && receipt != null) Color(0xFF169B62) else MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelMedium)
                        }
                        Box {
                            IconButton(enabled = !busy && !savingThis && job.state != DownloadJobState.RUNNING,
                                onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More download actions") }
                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                if (ready) {
                                    DropdownMenuItem(text = { Text("Share") }, onClick = { more = false; share(job) })
                                    if (receipt != null) DropdownMenuItem(text = { Text("Rename file") }, onClick = {
                                        more = false; renameText = receipt.name.substringBeforeLast('.').removeSuffix("-" + job.id.take(8)); renaming = job
                                    })
                                    if (receipt != null) DropdownMenuItem(text = { Text("Open download location") }, onClick = {
                                        more = false
                                        action {
                                            OnlineDownloadStorage.openLocation(context, receipt)
                                        }
                                    })
                                }
                                DropdownMenuItem(text = { Text("File information") }, onClick = { more = false; info = job })
                                DropdownMenuItem(text = { Text("Remove") }, onClick = { more = false; deleting = job })
                            }
                        }
                    }
                    if (processing || savingThis || (fraction == null && job.state == DownloadJobState.RUNNING))
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(9.dp)))
                    else if (fraction != null)
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(9.dp)))
                    if (bytes != null) Text(
                        if (fraction != null && total != null) "${size(bytes)} / ${if (estimated) "~" else ""}${size(total)} · ${if (estimated) "~" else ""}${(fraction * 100).toInt()}%"
                        else "${size(bytes)} · total unknown", style = MaterialTheme.typography.bodySmall)
                    if (live != null && !processing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(size(live.speed) + "/s", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            OnlineDownloadRate.etaSeconds(live.bytes, live.total, live.speed)?.let { seconds ->
                                Text("ETA ${seconds / 60}m ${seconds % 60}s", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (graph.size > 1) OnlineSpeedGraph(graph)
                    }
                    if (job.state in setOf(DownloadJobState.PAUSED, DownloadJobState.FAILED) && bytes != null && bytes > 0)
                        Text("Saved progress · resume depends on server validation.", style = MaterialTheme.typography.labelSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        when (job.state) {
                            DownloadJobState.RUNNING -> FilledTonalButton(enabled = !busy,
                                onClick = { action { OnlineDownloadRuntime.pause(context, job.id) } }) {
                                Icon(Icons.Default.Pause, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pause")
                            }
                            DownloadJobState.QUEUED -> {
                                FilledTonalButton(enabled = !busy, onClick = { action { OnlineDownloadRuntime.start(context) } }) { Text("Start") }
                                TextButton(enabled = !busy, onClick = { action { withContext(Dispatchers.IO) {
                                    OnlineDownloadRuntime.jobs(context).change(job.id, DownloadJobState.PAUSED)
                                } } }) { Text("Pause") }
                            }
                            DownloadJobState.PAUSED, DownloadJobState.FAILED -> FilledTonalButton(enabled = !busy, onClick = {
                                action {
                                    withContext(Dispatchers.IO) { OnlineDownloadRuntime.jobs(context).change(job.id, DownloadJobState.QUEUED) }
                                    OnlineDownloadRuntime.start(context)
                                }
                            }) { Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (job.state == DownloadJobState.FAILED) "Retry" else "Resume") }
                            DownloadJobState.READY -> if (!savingThis) {
                                Button(enabled = !busy, onClick = { play(job) }) {
                                    Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Play")
                                }
                                if (receipt == null) TextButton(enabled = !busy, onClick = {
                                    action { withContext(Dispatchers.IO) { OnlineDownloadRuntime.storageLock.withLock {
                                        OnlineDownloadStorage.publish(context, job)
                                    } } }
                                }) { Text("Save") }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (!savingThis && job.state != DownloadJobState.RUNNING)
                            IconButton(enabled = !busy, onClick = { deleting = job }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove download")
                            }
                    }
                }
            }
        }
    }
    if (embedded) downloadList()
    else AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Online downloads") },
        text = downloadList, confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") } })
    deleting?.let { job ->
        val ready = job.state == DownloadJobState.READY
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Remove download?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (ready) "Keep the saved file or delete it from storage too." else "Remove this incomplete download and its partial files?")
                    if (ready) OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        deleting = null
                        action { withContext(Dispatchers.IO) { OnlineDownloadRuntime.storageLock.withLock {
                            OnlineDownloadStorage.remove(context, job, false)
                        } } }
                    }) { Text("Remove from Library only") }
                }
            },
            confirmButton = { TextButton(onClick = {
                deleting = null
                action { withContext(Dispatchers.IO) { OnlineDownloadRuntime.storageLock.withLock {
                    OnlineDownloadStorage.remove(context, job, true)
                } } }
            }) { Text(if (ready) "Delete from storage" else "Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
    renaming?.let { job ->
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Rename saved file") },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = renameText.isNotBlank(), onClick = {
                val name = renameText; renaming = null
                action { withContext(Dispatchers.IO) { OnlineDownloadRuntime.storageLock.withLock {
                    OnlineDownloadStorage.rename(context, job, name)
                } } }
            }) { Text("Rename") } }, dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } })
    }
    info?.let { job ->
        AlertDialog(onDismissRequest = { info = null }, title = { Text("File information") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(job.title)
                Text(job.choice.primary.label())
                job.choice.secondary?.let { Text(it.label()) }
                saved[job.id]?.let { Text(size(it.bytes)) }
                published[job.id]?.let { Text(it.name); Text(if (it.mediaStore) "Download/CineTor" else "Selected storage folder") }
                    ?: Text("App-private storage")
            } }, confirmButton = { TextButton(onClick = { info = null }) { Text("Close") } })
    }
}

@Composable
private fun OnlineDownloadGlass(content: @Composable ColumnScope.() -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().clip(shape)
        .background(Brush.verticalGradient(listOf(
            (if (dark) Color(0xFF33264B) else Color.White).copy(alpha = if (dark) .72f else .72f),
            (if (dark) Color(0xFF201631) else Color(0xFFE8DDFF)).copy(alpha = .46f)
        )))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .24f else .9f),
            Color(0xFF8B5CF6).copy(alpha = .25f))), shape)
        .padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
}

@Composable
private fun OnlineDownloadThumbnail(job: OnlineDownloadJob, receipt: PublishedDownload?, ready: Boolean, onPlay: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, job.id, receipt?.uri, ready) {
        value = if (ready && job.choice.primary.kind != DownloadTrackKind.AUDIO) withContext(Dispatchers.IO) {
            runCatching {
                val uri = OnlineDownloadStorage.playbackUri(context, job)
                if (Build.VERSION.SDK_INT >= 29 && receipt != null) {
                    context.contentResolver.loadThumbnail(uri, android.util.Size(160, 90), null)
                } else {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        if (Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90) else null
                    } finally { retriever.release() }
                }
            }.getOrNull()
        } else null
    }
    // Reuse the existing bounded, fixed-host thumbnail cache. Active downloads
    // never start an additional image request; paused entries may load a poster.
    val poster = if (bitmap == null && !ready && job.state != DownloadJobState.RUNNING)
        rememberOnlineThumbnail(job.page).bitmap else cachedOnlineDownloadThumbnail(job.page)
    val artwork = bitmap ?: poster
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.size(width = 86.dp, height = 58.dp).clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFF667EEA))))
        .then(if (ready) Modifier.clickable(onClick = onPlay) else Modifier), contentAlignment = Alignment.Center) {
        artwork?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (artwork == null || ready) Icon(if (job.choice.primary.kind == DownloadTrackKind.AUDIO) Icons.Default.MusicNote else Icons.Default.PlayArrow,
            contentDescription = if (ready) "Play" else null, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun OnlineSpeedGraph(samples: List<Long>) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(32.dp)) {
        val max = samples.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val path = Path()
        samples.forEachIndexed { i, speed ->
            val x = size.width * i / (samples.size - 1).coerceAtLeast(1)
            val y = size.height * (1f - speed.toFloat() / max)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}
