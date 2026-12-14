package webtor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.PlaylistAdd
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
            val state by (application as WebtorApp).session.ui.collectAsState()
            GaleTheme(dark = state.darkTheme, theme = state.appTheme,
                reducedEffects = state.reducedEffects, dynamicColors = state.dynamicColors,
                glassRendering = state.glassRendering, glassRefraction = state.glassRefraction,
                glassBlur = state.glassBlur, glassReflection = state.glassReflection,
                glassTransparency = state.glassTransparency) {
                ThemedScreenContainer {
                    Scaffold(containerColor = Color.Transparent,
                        topBar = { TopAppBar(title = { Text("Online media") },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("Back") } },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent)) }) { padding ->
                        OnlineMediaContent(Modifier.fillMaxSize().padding(padding))
                    }
                }
            }
        }
    }
}

private val onlineAccent = Color(0xFF8B5CF6)

/** Shared online search UI; extractor and playback behavior stay isolated. */
@Composable
internal fun OnlineMediaContent(modifier: Modifier = Modifier, bottomContentPadding: Dp = 28.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var service by rememberSaveable { mutableStateOf(OnlineService.YouTube.name) }
    var maxHeight by rememberSaveable { mutableIntStateOf(1080) }
    var results by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var playlists by remember { mutableStateOf(false) }
    var saveTarget by remember { mutableStateOf<OnlineResult?>(null) }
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
                val found = NewPipeMediaProvider.search(OnlineService.valueOf(service), term)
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
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = if (isSearchFocused) onlineAccent else if (isDark) Color(0xFFC4B5FD) else Color(0xFF7C3AED),
                    )
                },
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
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                query = ""
                                searching = false
                                generation++
                                job?.cancel()
                                busy = false
                                results = emptyList()
                                error = null
                            },
                        ) {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = if (isDark) Color(0xFFC4B5FD) else Color(0xFF7C3AED),
                            )
                        }
                    }
                },
            )
        }


        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            var menu by remember { mutableStateOf(false) }
            Box {
                SettingsOutlinedButton(onClick = { menu = true }) { Text(OnlineService.valueOf(service).label) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    OnlineService.entries.forEach { item ->
                        DropdownMenuItem(text = { Text(item.label) }, onClick = {
                            menu = false; service = item.name; searching = false; generation++; job?.cancel(); busy = false; results = emptyList(); error = null
                        })
                    }
                }
            }
            var qualityMenu by remember { mutableStateOf(false) }
            Box {
                SettingsOutlinedButton(onClick = { qualityMenu = true }) { Text("${maxHeight}p max") }
                DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                    listOf(360, 720, 1080, 2160).forEach { height ->
                        DropdownMenuItem(text = { Text("${height}p") }, onClick = { maxHeight = height; qualityMenu = false })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton(onClick = { submit() }, enabled = query.isNotBlank(), modifier = Modifier.weight(1f)) {
                Text("Search / Open")
            }
            SettingsOutlinedButton(onClick = { playlists = true }) { Text("Playlists") }
        }
        savedQueue?.let { saved ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsOutlinedButton(onClick = {
                    val current = saved.queue.item() ?: return@SettingsOutlinedButton
                    context.startActivity(Intent(context, OnlinePlaybackActivity::class.java)
                        .putExtra("page", current.page).putExtra("title", current.title)
                        .putExtra("queueSession", saved.id).putExtra("resumeQueue", true)
                        .putExtra("maxHeight", saved.maxHeight))
                }, modifier = Modifier.weight(1f)) { Text("Resume queue") }
                SettingsOutlinedButton(onClick = { OnlineQueueSessions.clear(context); savedQueue = null }) { Text("Clear") }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("NewPipeExtractor ${NewPipeMediaProvider.version} · Online media only",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!searching) {
            OnlineDiscoveryHome(Modifier.weight(1f), bottomContentPadding,
                active = !playlists && saveTarget == null,
                onPlay = { item, row -> play(item.page, item, row) },
                onSave = { saveTarget = it })
        } else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = bottomContentPadding)) {
            items(results, key = { it.page }) { item ->
                val shape = RoundedCornerShape(22.dp)
                ThemedCard(modifier = Modifier.fillMaxWidth().clip(shape).clickable { play(item.page, item) },
                    shape = shape) {
                    Column(Modifier.fillMaxWidth().advancedGlassSurface(radiusDp = 22f, style = 1f).padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium)
                                Text(item.uploader + if (item.duration > 0) " · ${playbackTime(item.duration * 1000)}" else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { saveTarget = item }) {
                                Icon(Icons.Default.PlaylistAdd, "Save to playlist", tint = onlineAccent)
                            }
                        }
                    }
                }
            }
        }
    }
    if (playlists) OnlinePlaylistsDialog(onDismiss = { playlists = false },
        onPlay = { items -> playlists = false; playOnlinePlaylist(context, items, maxHeight) })
    saveTarget?.let { item -> OnlinePlaylistsDialog(onDismiss = { saveTarget = null }, saveItem = item) }
}
