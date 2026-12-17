package webtor.app

import androidx.compose.ui.draw.drawBehind

import androidx.compose.ui.geometry.Offset

import androidx.compose.animation.core.LinearEasing

import androidx.compose.animation.core.infiniteRepeatable

import androidx.compose.animation.core.animateFloat

import androidx.compose.animation.core.rememberInfiniteTransition

import androidx.compose.ui.semantics.Role

import androidx.compose.foundation.selection.selectable

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.ui.draw.shadow

import androidx.compose.foundation.interaction.collectIsPressedAsState

import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: UiState,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit = {},
    onSelectMagnet: (String) -> Unit = {},
    onOpenFile: (() -> Unit)? = null,
    onPause: (DownloadEntry) -> Unit,
    onResume: (DownloadEntry) -> Unit,
    onPlay: (DownloadEntry, Int?) -> Unit,
    onOpen: (DownloadEntry) -> Unit,
    onDelete: (DownloadEntry) -> Unit,
    onRetry: (DownloadEntry) -> Unit,
    onMessageShown: () -> Unit,
    onPauseBatch: ((Set<String>) -> Unit)? = null,
    onResumeBatch: ((Set<String>) -> Unit)? = null,
    onDeleteBatch: ((Set<String>, Boolean) -> Unit)? = null,
    onHomeLayout: (HomeLayout) -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    val tabFeedback = rememberSettingsFeedback()
    val mini = OnlinePlaybackOwner.active?.takeIf { it.backgroundPlayback && !it.isVisible }
    val miniInset = if (mini != null) 78.dp else 0.dp
    val streamCtx = LocalContext.current
    val streamPrefs = remember { streamCtx.getSharedPreferences("torrent_search_prefs", android.content.Context.MODE_PRIVATE) }
    var streamMode by remember { mutableStateOf(streamPrefs.getBoolean("stream_mode", false)) }
    var activeTab by rememberSaveable { mutableStateOf(0) }
    var onlineDownloads by rememberSaveable { mutableStateOf(false) }
    val downloadPager = rememberPagerState(initialPage = if (onlineDownloads) 1 else 0, pageCount = { 2 })
    val downloadScope = rememberCoroutineScope()
    LaunchedEffect(downloadPager) {
        snapshotFlow { downloadPager.settledPage }.collect { onlineDownloads = it == 1 }
    }
    fun showDownloadsPage(page: Int) {
        downloadScope.launch { downloadPager.animateScrollToPage(page) }
    }
    var previousPrimaryTab by rememberSaveable { mutableStateOf(0) }
    val onlineStateHolder = rememberSaveableStateHolder()
    var onlineOptionsOpen by remember { mutableStateOf(false) }
    LaunchedEffect(activeTab) { if (activeTab != 2) onlineOptionsOpen = false }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }
    var selectedKeys by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    val inSelectionMode = selectedKeys.isNotEmpty()
    BackHandler(enabled = activeTab == 2 && !inSelectionMode) { activeTab = previousPrimaryTab }
    BackHandler(enabled = activeTab == 1 && onlineDownloads && !inSelectionMode) { showDownloadsPage(0) }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); onMessageShown() }
    }

    // Keep selection valid against disappearing/deleted items
    LaunchedEffect(state.library, inSelectionMode) {
        if (!inSelectionMode) return@LaunchedEffect
        val currentKeys = state.library.map { it.key }.toSet()
        if (selectedKeys.any { it !in currentKeys }) {
            selectedKeys = selectedKeys.filter { it in currentKeys }.toSet()
        }
    }

    val colors = MaterialTheme.colorScheme
    // Progress-only updates keep the existing row order for Recent and Name.
    val library = state.library
    val order = remember { LibraryOrder() }
    val snapshot by produceState(LibraryRows(library), library, sort, filter, query) {
        val selectedSort = sort
        val selectedFilter = filter
        val term = query
        value = withContext(Dispatchers.Default) {
            val searched = library.filterLibrary(term)
            val counts = LibraryFilter.entries.associateWith { kind ->
                if (kind == LibraryFilter.ALL) searched.size else searched.count { it.matchesFilter(kind) }
            }
            LibraryRows(order.sorted(searched.applyFilter(selectedFilter), selectedSort),
                counts, libraryActivityLine(library))
        }
    }
    val filterCounts = snapshot.counts
    val visible = snapshot.entries
    val activityLine = snapshot.activity
    val hazeState = remember { HazeState() }
    val liveBackdrop = rememberLiveGlassBackdrop()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    CompactDensity {
    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (inSelectionMode) {
                TopAppBar(
                    title = {
                        Text(
                            "${selectedKeys.size} selected",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { selectedKeys = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                onPauseBatch?.invoke(selectedKeys)
                                selectedKeys = emptySet()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("Pause", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        TextButton(
                            onClick = {
                                onResumeBatch?.invoke(selectedKeys)
                                selectedKeys = emptySet()
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("Resume", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        IconButton(onClick = { showBatchDeleteDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete selected")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.primaryContainer,
                        titleContentColor = colors.onPrimaryContainer,
                        actionIconContentColor = colors.onPrimaryContainer,
                        navigationIconContentColor = colors.onPrimaryContainer,
                    ),
                )
            } else {
                TopAppBar(
                    // Logo + name, like YouTube's header.
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(R.drawable.ic_cinetor_glass),
                                contentDescription = null,
                                // The icon art fills the middle 60%; zoom past the padding.
                                modifier = Modifier.size(24.dp).scale(1.7f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Cine",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 19.sp,
                                        letterSpacing = (-0.6).sp,
                                    ),
                                )
                                Text(
                                    "Tor",
                                    color = Color(0xFF8B5CF6),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 19.sp,
                                        letterSpacing = (-0.6).sp,
                                    ),
                                )
                            }
                        }
                    },
                    actions = {
                        if (activeTab == 2) {
                            OnlineOptionsButton(onClick = { onlineOptionsOpen = true })
                        }
                        if (activeTab == 1 && !onlineDownloads) {
                        val layout = state.homeLayout
                        IconButton(
                            onClick = {
                                onHomeLayout(
                                    if (layout == HomeLayout.Big) HomeLayout.Small else HomeLayout.Big,
                                )
                            },
                        ) {
                            if (layout == HomeLayout.Big) {
                                Icon(
                                    Icons.Filled.ViewAgenda,
                                    contentDescription = "Switch to small cards",
                                )
                            } else {
                                Icon(
                                    Icons.Filled.ViewModule,
                                    contentDescription = "Switch to big cards",
                                )
                            }
                        }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                        titleContentColor = colors.onBackground,
                        actionIconContentColor = colors.onBackground,
                    ),
                )
            }
        },
        floatingActionButton = {
            if (!inSelectionMode && activeTab == 1 && !onlineDownloads && state.library.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    modifier = Modifier.padding(bottom = 78.dp + miniInset),
                    onClick = onAdd,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = {
                        Text(
                            "Add download",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                    },
                    containerColor = Color(0xFF7C4DFF),
                    contentColor = Color.White,
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (liveBackdrop == null) Modifier.haze(state = hazeState) else Modifier.captureGlassBackdrop(liveBackdrop))
                    .padding(top = padding.calculateTopPadding()),
            ) {
            if (activeTab == 1 && !inSelectionMode) {
                DownloadLibraryTabs(downloadPager.currentPage, ::showDownloadsPage)
            }
            if (activeTab == 0 && !inSelectionMode) {
                SearchTabContent(
                    streamMode = streamMode,
                    onToggleStreamMode = { enabled ->
                        streamMode = enabled
                        streamPrefs.edit().putBoolean("stream_mode", enabled).apply()
                    },
                    onSelectMagnet = { magnet ->
                        if (streamMode && state.library.isNotEmpty()) {
                            onDeleteBatch?.invoke(state.library.map { it.key }.toSet(), true)
                        }
                        activeTab = 1
                        onSelectMagnet(magnet)
                    },
                    modifier = Modifier.fillMaxSize(),
                    bottomContentPadding = 112.dp + miniInset + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                )
            } else if (activeTab == 2 && !inSelectionMode) {
                onlineStateHolder.SaveableStateProvider("online-media") {
                    OnlineMediaContent(
                        modifier = Modifier.fillMaxSize(),
                        bottomContentPadding = 112.dp + miniInset + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                        optionsOpen = onlineOptionsOpen,
                        onDismissOptions = { onlineOptionsOpen = false },
                    )
                }
            } else {
        val torrentsContent: @Composable () -> Unit = {
        val smallLayout = state.homeLayout == HomeLayout.Small
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (smallLayout) 12.dp else 16.dp,
                end = if (smallLayout) 12.dp else 16.dp,
                top = 8.dp,
                bottom = if (inSelectionMode) 8.dp else 112.dp + miniInset + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(if (smallLayout) 6.dp else 10.dp),
        ) {
            if (!state.engineReady || state.restoring) item { LibraryNotice(state.statusLine) }
            state.error?.takeIf { !state.addSheetOpen }?.let { item { LibraryNotice(it, true) } }
            state.loadWarning?.let { item { LibraryNotice(it, true) } }
            activityLine?.let { line ->
                item {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // A short list needs no search box or filters.
            if (state.library.size >= 4 || query.isNotEmpty() || filter != LibraryFilter.ALL) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = {
                            Text(
                                "Search downloads",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Default.Clear,
                                    contentDescription = "Clear search",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }) else null,
                        shape = RoundedCornerShape(12.dp),
                    )

                    // Filters and Sorting controls
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LibraryFilter.entries.forEach { kind ->
                                FilterChip(
                                    selected = filter == kind,
                                    onClick = { filter = kind },
                                    label = {
                                        Text(
                                            "${kind.label()} ${filterCounts[kind] ?: 0}",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        Box {
                            TextButton(onClick = { sortMenuOpen = true }) {
                                Text(
                                    "Sort: ${sort.label()}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                            ) {
                                LibrarySort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label()) },
                                        onClick = {
                                            sort = s
                                            sortMenuOpen = false
                                        },
                                        leadingIcon = if (sort == s) {
                                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        } else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Distinct empty states
            if (visible.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 72.dp, start = 16.dp, end = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when {
                                state.library.isEmpty() -> {
                                    val dark = colors.background.luminance() < 0.5f
                                    val purple = Color(0xFF8B5CF6)
                                    val accent = if (dark) Color(0xFFC4B5FD)
                                        else Color(0xFF6D28D9)
                                    val reduced = LocalReducedEffects.current
                                    val iconShape = RoundedCornerShape(32.dp)

                                    Box(
                                        modifier = Modifier
                                            .size(152.dp)
                                            .background(
                                                Brush.radialGradient(
                                                    listOf(
                                                        purple.copy(alpha = 0.26f),
                                                        Color.Transparent,
                                                    )
                                                )
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(102.dp)
                                                .then(
                                                    if (!reduced) Modifier.shadow(
                                                        elevation = 16.dp,
                                                        shape = iconShape,
                                                        ambientColor = purple,
                                                        spotColor = purple,
                                                    ) else Modifier
                                                )
                                                .clip(iconShape)
                                                .background(
                                                    Brush.verticalGradient(
                                                        if (dark) listOf(
                                                            Color.White.copy(alpha = 0.18f),
                                                            purple.copy(alpha = 0.08f),
                                                        ) else listOf(
                                                            Color.White.copy(alpha = 0.92f),
                                                            purple.copy(alpha = 0.12f),
                                                        )
                                                    )
                                                )
                                                .border(
                                                    1.dp,
                                                    Brush.linearGradient(
                                                        listOf(
                                                            Color.White.copy(alpha = 0.65f),
                                                            purple.copy(alpha = 0.32f),
                                                        )
                                                    ),
                                                    iconShape,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Default.VideoLibrary,
                                                contentDescription = null,
                                                tint = accent,
                                                modifier = Modifier.size(48.dp),
                                            )
                                        }
                                    }

                                    Text(
                                        text = "Your cinema awaits",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (dark) Color(0xFFF5F0FF)
                                            else Color(0xFF251B39),
                                        textAlign = TextAlign.Center,
                                    )

                                    Text(
                                        text = "Build your personal movie collection. Add a torrent to get started.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (dark) Color(0xFFBDB0D5)
                                            else Color(0xFF665978),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp),
                                    )

                                    Spacer(Modifier.height(12.dp))

                                    Button(
                                        onClick = onAdd,
                                        enabled = state.engineReady,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp),
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF7C3AED),
                                            contentColor = Color.White,
                                        ),
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(19.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Paste a link")
                                    }

                                    if (onOpenFile != null) {
                                        OutlinedButton(
                                            onClick = onOpenFile,
                                            enabled = state.engineReady,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp),
                                            shape = CircleShape,
                                            border = BorderStroke(
                                                1.dp,
                                                purple.copy(alpha = 0.35f),
                                            ),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = purple.copy(alpha = 0.08f),
                                                contentColor = accent,
                                            ),
                                        ) {
                                            Text("Open torrent file")
                                        }
                                    }
                                }
                                query.isNotBlank() -> {
                                    Text(
                                        text = "No matching downloads",
                                        style = MaterialTheme.typography.titleMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = "No items match '$query'. Try another search term.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                else -> {
                                    Text(
                                        text = filter.emptyTitle(),
                                        style = MaterialTheme.typography.titleMedium,
                                        textAlign = TextAlign.Center,
                                    )
                                    Text(
                                        text = "There are no downloads matching this filter.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(visible, key = { it.key }) { entry ->
                val isSelected = entry.key in selectedKeys
                TorrentRow(
                    entry = entry,
                    layout = state.homeLayout,
                    isSelected = isSelected,
                    inSelectionMode = inSelectionMode,
                    onToggleSelect = {
                        selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                    },
                    onPause = { onPause(entry) },
                    onResume = { onResume(entry) },
                    onPlay = {
                        val selectedVideos = entry.files.count {
                            it.index in entry.selected && (it.name.isVideoName() || it.path.isVideoName())
                        }
                        onPlay(entry, if (selectedVideos > 1) seriesResumeIndex(entry) else null)
                    },
                    onOpen = {
                        if (inSelectionMode) {
                            selectedKeys = if (isSelected) selectedKeys - entry.key else selectedKeys + entry.key
                        } else {
                            onOpen(entry)
                        }
                    },
                    onDelete = { onDelete(entry) },
                    onRetry = { onRetry(entry) },
                )
            }
        }
        }
        if (activeTab == 1 && !inSelectionMode) {
            HorizontalPager(
                state = downloadPager,
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                if (page == 0) torrentsContent()
                else onlineStateHolder.SaveableStateProvider("online-downloads") {
                    OnlineDownloadsPanel(
                        modifier = Modifier.fillMaxSize(),
                        bottomContentPadding = 112.dp + miniInset + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    )
                }
            }
        } else torrentsContent()
            }
        }
            if (!inSelectionMode) {
                val purple = Color(0xFF8B5CF6)
                val reducedEffects = LocalReducedEffects.current

                val pillTint = if (isDark)
                    Color(0xFF201631).copy(alpha = 0.30f)
                else Color(0xFFF5EEFF).copy(alpha = 0.42f)

                val pillBorder = Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(
                            Color.White.copy(alpha = 0.38f),
                            purple.copy(alpha = 0.22f),
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.98f),
                            purple.copy(alpha = 0.24f),
                        )
                    },
                )

                val activeBrush = Brush.horizontalGradient(
                    listOf(Color(0xFF7C3AED), Color(0xFFA855F7))
                )

                val activeBorder = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.55f),
                        Color(0xFFD8B4FE).copy(alpha = 0.28f),
                    )
                )

                val inactiveContent = if (isDark)
                    Color(0xFFD8CFF0)
                else Color(0xFF59476F)

                if (mini != null) OnlineMiniPlayer(mini, Modifier.align(Alignment.BottomCenter)
                    .navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 96.dp)
                    .widthIn(max = 520.dp).fillMaxWidth())

                BoxWithConstraints(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (reducedEffects) 0.dp else 16.dp,
                            shape = CircleShape,
                            ambientColor = purple,
                            spotColor = purple,
                        )
                        .clip(CircleShape)
                        .then(
                            if (reducedEffects) Modifier.background(
                                if (isDark) Color(0xFF201631)
                                else Color(0xFFF5EEFF)
                            ) else if (liveBackdrop != null) Modifier.liveGlassSurface(liveBackdrop, radiusDp = 999f) else Modifier.hazeChild(
                                state = hazeState,
                                style = HazeStyle(
                                    backgroundColor = MaterialTheme.colorScheme.background,
                                    tint = HazeTint(pillTint),
                                    blurRadius = 32.dp,
                                    noiseFactor = 0.015f,
                                ),
                            )
                        )
                        .drawBehind {
                            if (!reducedEffects) drawRect(Brush.verticalGradient(
                                0f to Color.White.copy(alpha = if (isDark) 0.20f else 0.55f),
                                0.40f to Color.Transparent,
                                1f to purple.copy(alpha = 0.09f),
                            ))
                        }
                        .border(BorderStroke(1.dp, pillBorder), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val tabWidth = ((maxWidth - 18.dp) / 4f).coerceAtLeast(0.dp)
                    val targetOffset = (tabWidth + 6.dp) * activeTab.coerceIn(0, 3).toFloat()

                    val animatedOffset by animateDpAsState(
                        targetValue = targetOffset,
                        animationSpec = if (reducedEffects) {
                            tween(durationMillis = 0)
                        } else {
                            spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            )
                        },
                        label = "dockIndicatorOffset",
                    )

                    Box(
                        modifier = Modifier
                            .offset(x = animatedOffset)
                            .width(tabWidth)
                            .height(54.dp)
                            .shadow(
                                elevation = if (reducedEffects) 0.dp else 10.dp,
                                shape = CircleShape,
                                ambientColor = purple,
                                spotColor = purple,
                            )
                            .clip(CircleShape)
                            .then(if (liveBackdrop != null) Modifier.liveGlassSurface(liveBackdrop, radiusDp = 999f, selected = true)
                                else Modifier.background(activeBrush, CircleShape))
                            .border(1.dp, activeBorder, CircleShape),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                    val items = listOf(
                        Triple(0, "Search", Icons.Default.Search),
                        Triple(1, "Library", Icons.Default.VideoLibrary),
                        Triple(2, "Online", Icons.Default.PlayCircleOutline),
                        Triple(3, "Settings", Icons.Default.Settings),
                    )

                    items.forEach { (idx, label, icon) ->
                        val selected = idx == activeTab
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()

                        val scale by animateFloatAsState(
                            targetValue = if (pressed && !reducedEffects) 0.92f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "dockScale",
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .clip(CircleShape)
                                .selectable(
                                    selected = selected,
                                    interactionSource = interaction,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = {
                                        tabFeedback()
                                        if (idx == 3) {
                                            onSettings()
                                        } else {
                                            if (idx == 2 && activeTab != 2) previousPrimaryTab = activeTab
                                            activeTab = idx
                                        }
                                    },
                                )
                                .padding(horizontal = 2.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) Color.White else inactiveContent,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else inactiveContent,
                                maxLines = 1,
                            )
                        }
                    }
                    }
                }
            }
        }
    }

    if (showBatchDeleteDialog && selectedKeys.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text("Delete ${selectedKeys.size} downloads?") },
            text = { Text("Permanently erase downloaded files from your device, or remove from the library while keeping files?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val keys = selectedKeys
                        selectedKeys = emptySet()
                        showBatchDeleteDialog = false
                        onDeleteBatch?.invoke(keys, true)
                    },
                ) {
                    Text("Delete files", color = colors.error)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showBatchDeleteDialog = false }) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = {
                            val keys = selectedKeys
                            selectedKeys = emptySet()
                            showBatchDeleteDialog = false
                            onDeleteBatch?.invoke(keys, false)
                        },
                    ) {
                        Text("Keep files")
                    }
                }
            },
        )
    }
    }
}

@Composable
private fun LibraryNotice(message: String, error: Boolean = false) = Text(
    message,
    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.padding(vertical = 10.dp),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TorrentRow(
    entry: DownloadEntry,
    layout: HomeLayout,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val busy = entry.controlsBusy()
    val progress by animateFloatAsState(entry.progress, tween(200), label = "downloadProgress")
    // Tap the picture to watch (YouTube style); the rest of the card opens details.
    val selectedVideos = entry.files.filter { it.index in entry.selected && (it.name.isVideoName() || it.path.isVideoName()) }
    val isMultiVideo = selectedVideos.size > 1
    val resumeIndex = if (isMultiVideo) seriesContinueIndex(entry) else null
    val canPlay = entry.canPlay()
    val playIndex = resumeIndex ?: pickPlayIndex(entry)
    val playEnabled = !inSelectionMode && !busy && (canPlay || entry.complete) &&
        (!entry.checking || completedPlayFile(entry, playIndex) != null)
    val watch = when {
        resumeIndex != null -> onPlay
        isMultiVideo -> onOpen
        canPlay -> onPlay
        else -> onOpen
    }
    val hasVideoPreview = entry.files.any { it.index in entry.selected && it.name.isVideoName() }

    ThemedCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = onToggleSelect,
            ),
        shape = RoundedCornerShape(20.dp),
        color = if (isSelected) colors.primaryContainer else colors.surfaceContainer,
        border = if (isSelected) BorderStroke(2.dp, Color(0xFF8B5CF6)) else null,
    ) {
        when (layout) {
            HomeLayout.Small -> SmallTorrentRowBody(
                entry = entry,
                busy = busy,
                progress = progress,
                hasVideoPreview = hasVideoPreview,
                playEnabled = playEnabled,
                watch = watch,
                isSelected = isSelected,
                inSelectionMode = inSelectionMode,
                onToggleSelect = onToggleSelect,
                onPause = onPause,
                onResume = onResume,
                onDelete = onDelete,
                onRetry = onRetry,
            )
            HomeLayout.Big -> BigTorrentRowBody(
                entry = entry,
                busy = busy,
                progress = progress,
                hasVideoPreview = hasVideoPreview,
                playEnabled = playEnabled,
                watch = watch,
                isSelected = isSelected,
                inSelectionMode = inSelectionMode,
                onToggleSelect = onToggleSelect,
                onPause = onPause,
                onResume = onResume,
                onDelete = onDelete,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun BigTorrentRowBody(
    entry: DownloadEntry,
    busy: Boolean,
    progress: Float,
    hasVideoPreview: Boolean,
    playEnabled: Boolean,
    watch: () -> Unit,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // YouTube style: wide picture on top, red watched line along its bottom.
        if (hasVideoPreview) {
            EpisodeVideoPreview(
                entry = entry,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .then(if (playEnabled) Modifier.clickable(onClick = watch) else Modifier),
                large = true,
            ) {
                val file = entry.resumeFile()
                val watched = file?.takeIf { showsPlaybackBar(it.playbackPositionMs, it.playbackDurationMs) }
                    ?.let { playbackFraction(it.playbackPositionMs, it.playbackDurationMs) }
                watched?.let { fraction ->
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                            .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
                            .background(Color.White.copy(alpha = 0.3f)),
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color(0xFFE53935)))
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (inSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF8B5CF6),
                        checkmarkColor = Color.White,
                    ),
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StatusMark(entry)
                    // Material 3 tonal icon button, pill shaped: dark grey with a white icon.
                    if (!inSelectionMode) FilledTonalIconButton(
                        onClick = onDelete,
                        enabled = !busy,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color(0xFF8B5CF6).copy(alpha = 0.12f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Remove download", modifier = Modifier.size(19.dp))
                    }
                }
                Text(
                    text = entryTelemetry(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                entry.leftOffCaption()?.let { caption ->
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!entry.complete && !entry.directPlay) {
            Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Download progress",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (
                            MaterialTheme.colorScheme.background.luminance() < 0.5f
                        ) Color(0xFFC4B5FD) else Color(0xFF7C3AED),
                    )
                }

                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = Color(0xFF8B5CF6),
                    trackColor = Color(0xFF8B5CF6).copy(alpha = 0.15f),
                )
            }
        }
        entry.error?.let {
            Text(
                text = it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // Direct Play has no buttons: it streams while you watch and pauses when you leave.
        if (!inSelectionMode && !entry.directPlay) {
            TorrentRowActions(
                entry = entry,
                busy = busy,
                onPause = onPause,
                onResume = onResume,
                onRetry = onRetry,
            )
        }
    }
}

@Composable
private fun SmallTorrentRowBody(
    entry: DownloadEntry,
    busy: Boolean,
    progress: Float,
    hasVideoPreview: Boolean,
    playEnabled: Boolean,
    watch: () -> Unit,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (inSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF8B5CF6),
                        checkmarkColor = Color.White,
                    ),
            )
        }
        if (hasVideoPreview) {
            EpisodeVideoPreview(
                entry = entry,
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (playEnabled) Modifier.clickable(onClick = watch) else Modifier),
                large = false,
            )
        } else {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    entry.title.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusMark(entry)
                Text(
                    text = entryTelemetry(entry),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (!entry.complete && !entry.directPlay) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = Color(0xFF8B5CF6),
                    trackColor = Color(0xFF8B5CF6).copy(alpha = 0.13f),
                )
            }
            entry.error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!inSelectionMode && !entry.directPlay) {
                TorrentRowActions(
                    entry = entry,
                    busy = busy,
                    onPause = onPause,
                    onResume = onResume,
                    onRetry = onRetry,
                    compact = true,
                )
            }
        }
        if (!inSelectionMode) {
            IconButton(
                onClick = onDelete,
                enabled = !busy,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = "Remove download",
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TorrentRowActions(
    entry: DownloadEntry,
    busy: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    compact: Boolean = false,
) {
    val pad = if (compact) PaddingValues(horizontal = 10.dp, vertical = 0.dp) else PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    val height = if (compact) 28.dp else 32.dp
    val mod = Modifier.height(height)
    val labelStyle = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    when {
        busy -> OutlinedButton(onClick = {}, enabled = false, contentPadding = pad, modifier = mod,
            shape = CircleShape,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0xFF8B5CF6).copy(alpha = 0.09f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.28f))) {
            Text(entry.stateLabel(), style = labelStyle)
        }
        entry.error != null -> OutlinedButton(onClick = onRetry, contentPadding = pad, modifier = mod,
            shape = CircleShape,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0xFF8B5CF6).copy(alpha = 0.09f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.28f))) {
            Text("Retry", style = labelStyle)
        }
        entry.complete -> Unit
        entry.paused || (entry.engineId == null && entry.lifecycleState != EntryLifecycleState.DOWNLOADING) -> {
            val hasAnyUri = entry.files.any { it.index in entry.selected && !it.uri.isNullOrBlank() }
            OutlinedButton(onClick = onResume, contentPadding = pad, modifier = mod,
            shape = CircleShape,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0xFF8B5CF6).copy(alpha = 0.09f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.28f))) {
                Text(if (!hasAnyUri) "Download" else "Resume", style = labelStyle)
            }
        }
        else -> OutlinedButton(onClick = onPause, contentPadding = pad, modifier = mod,
            shape = CircleShape,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0xFF8B5CF6).copy(alpha = 0.09f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            border = BorderStroke(1.dp, Color(0xFF8B5CF6).copy(alpha = 0.28f))) {
            Text("Pause", style = labelStyle)
        }
    }
}

@Composable
fun VideoPreviewPager(
    entry: DownloadEntry,
    frames: List<android.graphics.Bitmap>?,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    val shape = RoundedCornerShape(if (large) 12.dp else 8.dp)
    val ready = frames.orEmpty()
    if (ready.isEmpty()) {
        val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val preparing = entry.metadataReady && entry.engineId != null && !entry.paused
        var slowPreview by remember(entry.key, preparing) { mutableStateOf(false) }
        LaunchedEffect(entry.key, preparing) {
            if (preparing) {
                delay(12_000)
                slowPreview = true
            }
        }
        val context = LocalContext.current
        val artworkUrl by produceState("", entry.title, slowPreview) {
            value = ""
            if (slowPreview) value = cachedMovieArtwork(context, entry.title).orEmpty()
        }
        val artwork = rememberCineArtwork(artworkUrl)
        val reduced = LocalReducedEffects.current
        val purple = Color(0xFF8B5CF6)

        val shimmer = if (preparing && !slowPreview && !reduced) {
            rememberInfiniteTransition(label = "previewShimmer").animateFloat(
                initialValue = -1f,
                targetValue = 2f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1800, easing = LinearEasing),
                ),
                label = "shimmerPosition",
            )
        } else null

        val previewBrush = Brush.verticalGradient(
            if (dark) listOf(Color(0xFF302343), Color(0xFF171326))
            else listOf(Color(0xFFE7DEFF), Color(0xFFF5F2FF))
        )

        BoxWithConstraints(
            modifier = modifier
                .clip(shape)
                .background(previewBrush)
                .drawBehind {
                    if (shimmer != null && size.width > 0f) {
                        val x = size.width * shimmer.value
                        drawRect(
                            Brush.linearGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = if (dark) 0.12f else 0.5f),
                                    Color.Transparent,
                                ),
                                start = Offset(x - size.width * 0.3f, 0f),
                                end = Offset(x + size.width * 0.3f, size.height),
                            )
                        )
                    }
                }
                .border(1.dp, purple.copy(alpha = 0.24f), shape),
            contentAlignment = Alignment.Center,
        ) {
            val artworkBitmap = artwork.bitmap
            if (artworkBitmap != null) {
                Image(artworkBitmap.asImageBitmap(), contentDescription = "Movie artwork, not a video frame",
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Text("Movie artwork · preview pending",
                    modifier = Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = 0.65f)).padding(5.dp),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
            } else {
            val showIcon = maxHeight >= 100.dp
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showIcon) {
                    Icon(
                        Icons.Default.VideoLibrary,
                        contentDescription = null,
                        tint = if (dark) Color(0xFFC4B5FD) else Color(0xFF7C3AED),
                        modifier = Modifier.size(36.dp),
                    )
                }
                Text(
                    if (!entry.metadataReady) "Waiting for file information"
                    else if (preparing && slowPreview) "Preview not ready · still trying"
                    else if (preparing) "Preparing preview…"
                    else "No preview yet",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (dark) Color(0xFFD8CFF0) else Color(0xFF66528C),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            }
        }
        return
    }
    val pager = rememberPagerState(pageCount = { ready.size })
    // Always start at the first picture; swipe right for the later ones.
    Box(modifier = modifier.clip(shape)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            Image(
                ready[page].asImageBitmap(),
                contentDescription = "${entry.title}, preview ${page + 1} of ${ready.size}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (ready.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (large) 8.dp else 4.dp)
                    .background(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(100),
                    )
                    .padding(PaddingValues(horizontal = 6.dp, vertical = 3.dp)),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(ready.size) { index ->
                    val isSelected = pager.currentPage == index
                    val dotWidth by animateDpAsState(
                        targetValue = if (isSelected) (if (large) 14.dp else 10.dp) else 4.dp,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "dotWidth",
                    )
                    Box(
                        modifier = Modifier
                            .size(width = dotWidth, height = 4.dp)
                            .background(
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusMark(entry: DownloadEntry) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val purple = Color(0xFF8B5CF6)
    val purpleText = if (isDark)
        Color(0xFFD8B4FE) else Color(0xFF6D28D9)
    val isPaused = entry.paused || entry.lifecycleState == EntryLifecycleState.PAUSED ||
        (entry.metadataReady && (entry.lifecycleState == EntryLifecycleState.STOPPED || entry.engineId == null))
    val (label, bg, fg) = when {
        entry.error != null -> Triple("Needs attention", colors.errorContainer, colors.onErrorContainer)
        // Direct Play is just "Direct Play": it streams while you watch, rests otherwise.
        entry.directPlay && !entry.isDeleting -> Triple("Direct Play", purple.copy(alpha = 0.16f), purpleText)
        entry.complete -> Triple("Complete", Color(0xFF22C55E).copy(alpha = 0.16f), if (isDark) Color(0xFF86EFAC) else Color(0xFF166534))
        isPaused -> Triple(entry.stateLabel(), colors.tertiaryContainer, colors.onTertiaryContainer)
        entry.controlsBusy() -> Triple(entry.stateLabel(), colors.tertiaryContainer, colors.onTertiaryContainer)
        else -> Triple(entry.stateLabel(), purple.copy(alpha = 0.14f), purpleText)
    }
    Text(
        text = label,
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.18f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = fg,
    )
}

@Composable
private fun DownloadLibraryTabs(selected: Int, onSelect: (Int) -> Unit) {
    val feedback = rememberSettingsFeedback()
    val purple = Color(0xFF8B5CF6)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val shape = RoundedCornerShape(22.dp)
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(shape).background(MaterialTheme.colorScheme.surface.copy(alpha = if (dark) .36f else .52f))
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .65f), purple.copy(alpha = .22f))), shape)
            .padding(4.dp)
    ) {
        val half = maxWidth / 2
        val offset by animateDpAsState(if (selected == 0) 0.dp else half, spring(dampingRatio = Spring.DampingRatioNoBouncy), label = "download-tab")
        Box(Modifier.offset(x = offset).width(half).height(46.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7)))))
        Row(Modifier.fillMaxWidth().height(46.dp)) {
            listOf("Torrents", "Online downloads").forEachIndexed { index, label ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                    .selectable(selected == index, role = Role.Tab, onClick = { feedback(); onSelect(index) }),
                    contentAlignment = Alignment.Center) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected == index) Color.White else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private data class LibraryRows(
    val entries: List<DownloadEntry>,
    val counts: Map<LibraryFilter, Int> = emptyMap(),
    val activity: String? = null,
)

// Cache indices only, so an older row never replaces a current progress value.
private class LibraryOrder {
    private data class Key(val id: String, val added: Long, val name: String?)
    private var keys = emptyList<Key>()
    private var indices = emptyList<Int>()

    @Synchronized
    fun sorted(rows: List<DownloadEntry>, sort: LibrarySort): List<DownloadEntry> {
        if (sort == LibrarySort.PROGRESS || sort == LibrarySort.STATUS) return rows.stableLibrarySort(sort)
        val next = rows.map { Key(it.key, it.addedAt, if (sort == LibrarySort.NAME) it.title else null) }
        if (keys != next) {
            val byId = rows.indices.associateBy { rows[it].key }
            indices = rows.stableLibrarySort(sort).map { byId.getValue(it.key) }
            keys = next
        }
        return indices.map { rows[it] }
    }
}
