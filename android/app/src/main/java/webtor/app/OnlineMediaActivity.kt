package webtor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp

/** Legacy internal activity entry remains valid; the primary entry is the home dock. */
class OnlineMediaActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by rememberOnlineAppearance((application as WebtorApp).session)
            var optionsOpen by remember { mutableStateOf(false) }
            GaleTheme(dark = state.darkTheme, theme = state.appTheme,
                reducedEffects = state.reducedEffects, dynamicColors = state.dynamicColors,
                glassRendering = state.glassRendering, glassRefraction = state.glassRefraction,
                glassBlur = state.glassBlur, glassReflection = state.glassReflection,
                glassTransparency = state.glassTransparency) {
                ThemedScreenContainer {
                    Scaffold(containerColor = Color.Transparent,
                        topBar = { TopAppBar(title = { Text("Online media") },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("Back") } },
                            actions = { OnlineOptionsButton(onClick = { optionsOpen = true }) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent)) }) { padding ->
                        OnlineMediaContent(Modifier.fillMaxSize().padding(padding),
                            optionsOpen = optionsOpen, onDismissOptions = { optionsOpen = false })
                    }
                }
            }
        }
    }
}

private val onlineAccent = Color(0xFF8B5CF6)

/** Shared online search UI; extractor and playback behavior stay isolated. */
@Composable
internal fun OnlineMediaContent(modifier: Modifier = Modifier, bottomContentPadding: Dp = 28.dp,
    optionsOpen: Boolean = false, onDismissOptions: () -> Unit = {}) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var service by rememberSaveable { mutableStateOf(OnlineService.YouTube.name) }
    val selectedService = OnlineService.entries.firstOrNull { it.name == service } ?: OnlineService.YouTube
    var maxHeight by rememberSaveable { mutableIntStateOf(1080) }
    var results by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var playlists by remember { mutableStateOf(false) }
    var downloadsOpen by remember { mutableStateOf(false) }
    var saveTarget by remember { mutableStateOf<OnlineResult?>(null) }
    var downloadTarget by remember { mutableStateOf<OnlineResult?>(null) }
    var searching by remember { mutableStateOf(false) }
    fun play(page: String, selected: OnlineResult? = null, source: List<OnlineResult> = results) {
        val initial = selected ?: OnlineResult(page, "Online media", "", 0)
        val tail = if (selected != null) source.dropWhile { it.page != selected.page }.drop(1) else emptyList()
        val session = OnlineQueueSessions.prepare(initial, tail)
        context.startActivity(Intent(context, OnlinePlaybackActivity::class.java)
            .putExtra("page", page).putExtra("title", initial.title).putExtra("queueSession", session)
            .putExtra("maxHeight", maxHeight))
    }
    var savedQueue by remember { mutableStateOf(OnlineQueueSessions.load(context)) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) savedQueue = OnlineQueueSessions.load(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun submit() {
        val term = query.trim()
        if (term.isBlank()) return
        focus.clearFocus()
        generation++
        val token = generation
        job?.cancel()
        error = null
        busy = false
        if (term.contains("://")) {
            if (OnlineService.fromPage(term) == OnlineService.YouTube &&
                runCatching { java.net.URI(term).path == "/playlist" }.getOrDefault(false)) {
                error = "Playlist import is no longer available. Open an individual video instead."
            } else if (OnlineService.fromPage(term) != null) play(term)
            else error = "Paste a supported HTTPS video or audio page."
            return
        }
        searching = true
        results = emptyList()
        busy = true
        job = scope.launch {
            try {
                val found = NewPipeMediaProvider.search(selectedService, term)
                if (generation == token) {
                    results = found
                    if (found.isEmpty()) error = "No playable results on this page."
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (generation == token) error = onlineError(e) }
            catch (_: LinkageError) { if (generation == token) error = "Extractor is incompatible. Check for an update." }
            finally { if (generation == token) busy = false }
        }
    }
    Column(modifier = modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(2.dp))
        val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val searchInteraction = remember { MutableInteractionSource() }
        val isSearchFocused by searchInteraction.collectIsFocusedAsState()
        val pillScale by animateFloatAsState(
            targetValue = if (isSearchFocused) 1.015f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "searchPillScale",
        )
        val pillGlow by animateDpAsState(
            targetValue = if (isSearchFocused) 20.dp else 10.dp,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow,
            ),
            label = "searchPillGlow",
        )
        val pillShape = RoundedCornerShape(50)
        val pillFill = if (isDark) {
            Brush.verticalGradient(
                listOf(Color(0xFF271F3F).copy(alpha = 0.72f), Color(0xFF161126).copy(alpha = 0.64f))
            )
        } else {
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.88f), Color(0xFFF3EEFF).copy(alpha = 0.78f))
            )
        }
        val pillBorder = if (isSearchFocused) {
            Brush.linearGradient(listOf(onlineAccent, Color(0xFFC084FC), onlineAccent.copy(alpha = 0.7f)))
        } else if (isDark) {
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.24f), onlineAccent.copy(alpha = 0.35f)))
        } else {
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.95f), onlineAccent.copy(alpha = 0.32f)))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pillScale
                    scaleY = pillScale
                }
                .shadow(
                    elevation = pillGlow,
                    shape = pillShape,
                    ambientColor = onlineAccent.copy(alpha = if (isSearchFocused) 0.75f else 0.35f),
                    spotColor = onlineAccent.copy(alpha = if (isSearchFocused) 0.85f else 0.4f),
                )
                .clip(pillShape)
                .background(pillFill)
                .advancedGlassSurface(radiusDp = 999f, style = 1f, interaction = searchInteraction)
                .border(if (isSearchFocused) 1.dp else 0.75.dp, pillBorder, pillShape),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                interactionSource = searchInteraction,
                shape = pillShape,
                placeholder = {
                    Text(
                        "Search or paste video URL",
                        color = if (isDark) Color(0xFFA79CC4) else Color(0xFF6B5E8C),
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    cursorColor = onlineAccent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty() || searching) {
                            IconButton(onClick = {
                                query = ""
                                searching = false
                                generation++
                                job?.cancel()
                                busy = false
                                results = emptyList()
                                error = null
                            }) {
                                Icon(Icons.Default.Clear, "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { submit() }, enabled = query.isNotBlank(),
                            modifier = Modifier.padding(end = 4.dp)) {
                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(50))
                                .background(if (query.isNotBlank())
                                    Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7)))
                                else Brush.linearGradient(listOf(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)))),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Search, "Search or open URL",
                                    tint = if (query.isNotBlank()) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
            )
        }


        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!searching) {
            OnlineDiscoveryHome(Modifier.weight(1f), bottomContentPadding,
                active = !optionsOpen && !playlists && saveTarget == null && downloadTarget == null,
                onPlay = { item, row -> play(item.page, item, row) },
                onSave = { saveTarget = it })
        } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = bottomContentPadding)) {
            items(results, key = { it.page }) { item ->
                var actions by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(22.dp)
                ThemedCard(modifier = Modifier.fillMaxWidth().clip(shape), shape = shape) {
                    Row(Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .clickable { play(item.page, item) },
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(14.dp))) {
                                OnlineDiscoveryImage(item, Modifier.fillMaxSize())
                                if (item.duration > 0) Text(playbackTime(item.duration * 1000L),
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                        .clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = 0.75f))
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                Text(item.title, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text(item.uploader, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Box {
                            IconButton(onClick = { actions = true }) {
                                Icon(Icons.Default.MoreVert, "Options for ${item.title}",
                                    tint = MaterialTheme.colorScheme.onSurface)
                            }
                            DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                                DropdownMenuItem(text = { Text("Download") },
                                    leadingIcon = { Icon(Icons.Default.Download, null) },
                                    onClick = { actions = false; downloadTarget = item })
                                DropdownMenuItem(text = { Text("Save to playlist") },
                                    leadingIcon = { Icon(Icons.Default.PlaylistAdd, null) },
                                    onClick = { actions = false; saveTarget = item })
                                DropdownMenuItem(text = { Text("Share") },
                                    leadingIcon = { Icon(Icons.Default.Share, null) },
                                    onClick = {
                                        actions = false
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, item.page)
                                        }
                                        try {
                                            context.startActivity(Intent.createChooser(send, "Share video"))
                                        } catch (_: android.content.ActivityNotFoundException) {
                                            android.widget.Toast.makeText(context, "No sharing app available",
                                                android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
    if (optionsOpen) {
        AlertDialog(onDismissRequest = onDismissOptions,
            title = { Text("Online options") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    var sourceMenu by remember { mutableStateOf(false) }
                    var qualityMenu by remember { mutableStateOf(false) }
                    Text("Search provider", style = MaterialTheme.typography.labelMedium)
                    Box {
                        SettingsOutlinedButton(onClick = { sourceMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(selectedService.label)
                        }
                        DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                            OnlineService.entries.forEach { item ->
                                DropdownMenuItem(text = { Text(item.label) }, onClick = {
                                    sourceMenu = false
                                    service = item.name
                                    searching = false
                                    generation++
                                    job?.cancel()
                                    busy = false
                                    results = emptyList()
                                    error = null
                                })
                            }
                        }
                    }
                    Text("Maximum video quality", style = MaterialTheme.typography.labelMedium)
                    Box {
                        SettingsOutlinedButton(onClick = { qualityMenu = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("${maxHeight}p max")
                        }
                        DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                            listOf(360, 720, 1080, 2160).forEach { height ->
                                DropdownMenuItem(text = { Text("${height}p") }, onClick = {
                                    maxHeight = height; qualityMenu = false
                                })
                            }
                        }
                    }
                    HorizontalDivider()
                    SettingsOutlinedButton(onClick = { onDismissOptions(); playlists = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Playlists & Favorites")
                    }
                    SettingsOutlinedButton(onClick = { onDismissOptions(); downloadsOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Online downloads")
                    }
                    savedQueue?.let { saved ->
                        SettingsOutlinedButton(onClick = {
                            val current = saved.queue.item() ?: return@SettingsOutlinedButton
                            onDismissOptions()
                            context.startActivity(Intent(context, OnlinePlaybackActivity::class.java)
                                .putExtra("page", current.page).putExtra("title", current.title)
                                .putExtra("queueSession", saved.id).putExtra("resumeQueue", true)
                                .putExtra("maxHeight", saved.maxHeight))
                        }, modifier = Modifier.fillMaxWidth()) { Text("Resume queue") }
                        TextButton(onClick = { OnlineQueueSessions.clear(context); savedQueue = null }) { Text("Clear saved queue") }
                    }
                    Text("NewPipeExtractor ${NewPipeMediaProvider.version} · Online media only",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = onDismissOptions) { Text("Close") } })
    }
    if (downloadsOpen) OnlineDownloadsDialog(onDismiss = { downloadsOpen = false })
    if (playlists) OnlinePlaylistsDialog(onDismiss = { playlists = false },
        onPlay = { items -> playlists = false; playOnlinePlaylist(context, items, maxHeight) })
    saveTarget?.let { item -> OnlinePlaylistsDialog(onDismiss = { saveTarget = null }, saveItem = item) }
    downloadTarget?.let { item -> OnlineDownloadDialog(item, onDismiss = { downloadTarget = null }) }
}

@Composable
internal fun OnlineOptionsButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.MoreVert, "Online options", tint = MaterialTheme.colorScheme.primary)
    }
}
