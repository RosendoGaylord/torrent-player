package webtor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val AccentPurple = Color(0xFF8B5CF6)
private val BgTop = Color(0xFF120A22)
private val BgBottom = Color(0xFF07050C)
private val CardDark = Color(0x5518122B)
private val HealthGreen = Color(0xFF22C55E)
private val HealthYellow = Color(0xFFEAB308)
private val HealthRed = Color(0xFFEF4444)

// Bound decoded poster memory rather than the number of images.

private enum class SearchSource(val label: String) {
    EMBERGLOW("All Sites"),
    TPB("Pirate Bay"),
}

private enum class QualityFilter(val label: String) {
    ALL("All"),
    Q1080("1080p"),
    Q720("720p"),
    Q4K("4K"),
    HINDI("Hindi / Dual"),
}

private enum class SearchSort(val label: String) {
    SEEDERS("Most Seeders"),
    SIZE("Smallest Size"),
}

private data class DiscoverItem(
    val title: String,
    val posterUrl: String,
    val backdropUrl: String = "",
    val year: String = "",
    val rating: Double = 0.0,
    val overview: String = "",
)

private data class DiscoverSection(
    val title: String,
    val items: List<DiscoverItem>,
    val tmdbPath: String? = null,
    val currentPage: Int = 1,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = tmdbPath != null,
)

data class TorrentSearchResult(
    val name: String,
    val infoHash: String,
    val sizeBytes: Long,
    val seeders: Int,
    val leechers: Int,
    val tracker: String = "",
    val magnet: String = "",
) {
    fun toMagnet(): String {
        if (magnet.startsWith("magnet:")) return magnet
        val encodedName = URLEncoder.encode(name, "UTF-8")
        val trackers = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
        ).joinToString("") { "&tr=${URLEncoder.encode(it, "UTF-8")}" }
        return "magnet:?xt=urn:btih:$infoHash&dn=$encodedName$trackers"
    }
}

private fun cleanSearchTitle(raw: String): String {
    return raw
        .replace(Regex("\\s*[(\\[].*?[)\\]]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifEmpty { raw.trim() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onSelectMagnet: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Search Torrents", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.Close, contentDescription = "Close search")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
    ) { padding ->
        SearchTabContent(
            onSelectMagnet = onSelectMagnet,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        )
    }
}

@Composable
fun SearchTabContent(
    onSelectMagnet: (String) -> Unit,
    streamMode: Boolean = false,
    onToggleStreamMode: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    bottomContentPadding: Dp = 28.dp,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("torrent_search_prefs", Context.MODE_PRIVATE) }

    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf(SearchSource.EMBERGLOW) }
    var qualityFilter by rememberSaveable { mutableStateOf(QualityFilter.ALL) }
    var sortBy by rememberSaveable { mutableStateOf(SearchSort.SEEDERS) }
    var results by remember { mutableStateOf<List<TorrentSearchResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searchedOnce by rememberSaveable { mutableStateOf(false) }

    var tmdbKey by remember { mutableStateOf(prefs.getString("tmdb_key", "")?.trim() ?: "") }
    val tmdbDnsRevision by TmdbDns.revision.collectAsState()
    val tmdbResolver = remember(tmdbDnsRevision) { TmdbDns.mode(context) }
    var show18Plus by remember { mutableStateOf(prefs.getBoolean("show_18_plus", false)) }
    var showTmdbDialog by remember { mutableStateOf(false) }
    var selectedMovie by remember { mutableStateOf<DiscoverItem?>(null) }
    var autoCarousel by remember { mutableStateOf(prefs.getBoolean("auto_featured_carousel", true)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "auto_featured_carousel") autoCarousel = prefs.getBoolean(key, true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var sections by remember { mutableStateOf<List<DiscoverSection>>(emptyList()) }
    var loadingDiscover by remember { mutableStateOf(true) }
    var discoverError by remember { mutableStateOf<String?>(null) }
    var discoverReload by remember { mutableStateOf(0) }
    val dnsRevision by AppDns.revision.collectAsState()

    var recentSearches by remember {
        mutableStateOf(
            prefs.getString("recent", "")
                ?.split("|")
                ?.filter { it.isNotBlank() }
                ?: emptyList(),
        )
    }
    val scope = rememberCoroutineScope()

    val displayedResults = remember(results, qualityFilter, sortBy) {
        val filtered = results.filter { item ->
            val lower = item.name.lowercase()
            when (qualityFilter) {
                QualityFilter.ALL -> true
                QualityFilter.Q1080 -> lower.contains("1080p")
                QualityFilter.Q720 -> lower.contains("720p")
                QualityFilter.Q4K -> lower.contains("2160p") || lower.contains("4k") || lower.contains("uhd")
                QualityFilter.HINDI -> lower.contains("hindi") || lower.contains("dual") || lower.contains("hin")
            }
        }
        when (sortBy) {
            SearchSort.SEEDERS -> filtered.sortedByDescending { it.seeders }
            SearchSort.SIZE -> filtered.sortedBy { if (it.sizeBytes > 0L) it.sizeBytes else Long.MAX_VALUE }
        }
    }

    fun loadNextPage(sectionTitle: String) {
        val current = sections.find { it.title == sectionTitle } ?: return
        val path = current.tmdbPath ?: return
        if (tmdbKey.isBlank() || current.isLoadingMore || !current.hasMore || current.currentPage >= 5) return
        val nextPage = current.currentPage + 1
        sections = sections.map {
            if (it.title == sectionTitle) it.copy(isLoadingMore = true) else it
        }
        scope.launch {
            val sep = if ('?' in path) "&" else "?"
            val requestedResolver = tmdbResolver
            val requestedKey = tmdbKey
            val more = runCatching { fetchTmdb("$path${sep}page=$nextPage", requestedKey, requestedResolver) }.getOrDefault(emptyList())
            if (TmdbDns.mode(context) != requestedResolver || tmdbKey != requestedKey) return@launch
            sections = sections.map { sec ->
                if (sec.title != sectionTitle) sec
                else {
                    val merged = (sec.items + more).distinctBy { it.title to it.posterUrl }
                    sec.copy(
                        items = merged,
                        currentPage = nextPage,
                        isLoadingMore = false,
                        hasMore = more.isNotEmpty() && nextPage < 5,
                    )
                }
            }
        }
    }

    LaunchedEffect(tmdbKey, show18Plus, discoverReload, dnsRevision, tmdbResolver) {
        val cacheSig = "v5_${tmdbKey.hashCode()}_${show18Plus}_${tmdbResolver.name}_${AppDns.cacheSignature()}"
        val cacheAgeMs = System.currentTimeMillis() - prefs.getLong("discover_cache_ts", 0L)
        val canUseCache = discoverReload == 0 &&
            prefs.getString("discover_cache_sig", "") == cacheSig &&
            cacheAgeMs in 0L..(if (tmdbKey.isNotBlank()) 15L * 60L * 1000L else 12L * 60L * 60L * 1000L)

        if (canUseCache) {
            val cached = readDiscoverCache(prefs.getString("discover_cache_json", null))
            if (cached.isNotEmpty()) {
                sections = cached
                loadingDiscover = false
                discoverError = null
                return@LaunchedEffect
            }
        }

        if (sections.isEmpty()) loadingDiscover = true
        discoverError = null
        try {
            val loaded = loadDiscoverSectionsProgressive(tmdbKey, show18Plus, tmdbResolver) { updated ->
                sections = updated
            }
            if (loaded.isEmpty()) {
                discoverError = "Could not load catalog. Check connection or TMDB key."
            } else if (tmdbKey.isBlank() || loaded.any { it.tmdbPath != null }) {
                prefs.edit()
                    .putString("discover_cache_json", writeDiscoverCache(loaded))
                    .putString("discover_cache_sig", cacheSig)
                    .putLong("discover_cache_ts", System.currentTimeMillis())
                    .apply()
            }
        } catch (e: Exception) {
            discoverError = e.message ?: "Failed to load catalog."
        } finally {
            loadingDiscover = false
        }
    }

    fun saveRecent(term: String) {
        val updated = (listOf(term) + recentSearches.filterNot { it.equals(term, ignoreCase = true) }).take(8)
        recentSearches = updated
        prefs.edit().putString("recent", updated.joinToString("|")).apply()
    }

    fun runSearch(searchTerm: String = query, activeSource: SearchSource = source) {
        val q = searchTerm.trim()
        if (q.isEmpty()) return
        query = q
        saveRecent(q)
        scope.launch {
            loading = true
            error = null
            searchedOnce = true
            try {
                results = when (activeSource) {
                    SearchSource.EMBERGLOW -> fetchEmberglow(q)
                    SearchSource.TPB -> fetchApiBay(q)
                }
            } catch (e: Exception) {
                error = e.message ?: "Search failed. Check your connection or switch source."
                results = emptyList()
            } finally {
                loading = false
            }
        }
    }

    Box(
        modifier = modifier
            .background(Color.Transparent)
            .padding(horizontal = 16.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(Modifier.height(10.dp))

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
                Brush.linearGradient(listOf(AccentPurple, Color(0xFFC084FC), AccentPurple.copy(alpha = 0.7f)))
            } else if (isDark) {
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.24f), AccentPurple.copy(alpha = 0.35f)))
            } else {
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.95f), AccentPurple.copy(alpha = 0.32f)))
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
                        ambientColor = AccentPurple.copy(alpha = if (isSearchFocused) 0.75f else 0.35f),
                        spotColor = AccentPurple.copy(alpha = if (isSearchFocused) 0.85f else 0.4f),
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
                            "Search movies, shows to stream...",
                            color = if (isDark) Color(0xFFA79CC4) else Color(0xFF6B5E8C),
                        )
                    },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = if (isSearchFocused) AccentPurple else if (isDark) Color(0xFFC4B5FD) else Color(0xFF7C3AED),
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        cursorColor = AccentPurple,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    query = ""
                                    searchedOnce = false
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

            if (!searchedOnce && !loading) {
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = bottomContentPadding),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlassSearchPill(
                                label = if (tmdbKey.isNotBlank()) "TMDB Configured" else "Add TMDB Key",
                                selected = tmdbKey.isNotBlank(),
                                onClick = { showTmdbDialog = true },
                                icon = if (tmdbKey.isNotBlank()) Icons.Default.Check else Icons.Default.Settings,
                            )
                            GlassSearchPill(
                                label = if (streamMode) "Auto-Clean ON" else "Auto-Clean OFF",
                                selected = streamMode,
                                onClick = { onToggleStreamMode(!streamMode) },
                                icon = if (streamMode) Icons.Default.Check else null,
                            )
                        }
                    }

                    if (recentSearches.isNotEmpty()) {
                        item {
                            Column {
                                Text(
                                    text = "Recent Searches :",
                                    color = AccentPurple.copy(alpha = 0.85f),
                                    style = MaterialTheme.typography.labelLarge.copy(fontStyle = FontStyle.Italic),
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(recentSearches) { item ->
                                        GlassSearchPill(
                                            label = item,
                                            selected = false,
                                            onClick = { runSearch(searchTerm = item) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val featured = sections.firstOrNull {
                        it.title == "Trending Movies" && it.items.isNotEmpty()
                    }
                    if (featured != null) {
                        item(key = "featured_movies") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Featured movies",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                                FeaturedMovieCarousel(
                                    movies = featured.items.distinctBy { it.posterUrl }.take(8),
                                    onMovie = { selectedMovie = it },
                                    autoAdvance = autoCarousel && selectedMovie == null && !showTmdbDialog,
                                )
                            }
                        }
                    }

                    if (loadingDiscover && sections.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = AccentPurple)
                            }
                        }
                    } else if (sections.isEmpty() && discoverError != null) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = discoverError!!,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(onClick = { discoverReload++ }) {
                                    Text("Retry")
                                }
                            }
                        }
                    } else {
                        items(sections, key = { it.title }) { section ->
                            val rowState = rememberLazyListState()
                            LaunchedEffect(rowState, section.items.size, section.isLoadingMore, section.hasMore) {
                                snapshotFlow { rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                                    .collect { lastVisible ->
                                        if (section.hasMore && !section.isLoadingMore && section.items.isNotEmpty() && lastVisible >= section.items.size - 4) {
                                            loadNextPage(section.title)
                                        }
                                    }
                            }
                            Column {
                                Text(
                                    text = section.title,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                LazyRow(
                                    state = rowState,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    items(section.items, key = { "${section.title}_${it.title}_${it.posterUrl}" }) { movie ->
                                        MoviePosterTile(
                                            movie = movie,
                                            onClick = { selectedMovie = movie },
                                        )
                                    }
                                    if (section.isLoadingMore) {
                                        item(key = "${section.title}_loading") {
                                            Box(
                                                modifier = Modifier
                                                    .width(64.dp)
                                                    .height(155.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(22.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchSource.entries) { item ->
                        GlassSearchPill(
                            label = item.label,
                            selected = source == item,
                            onClick = {
                                if (source != item) {
                                    source = item
                                    if (query.isNotBlank()) runSearch(activeSource = item)
                                }
                            },
                        )
                    }
                    item {
                        GlassSearchPill(
                            label = "Sort: ${sortBy.label}",
                            selected = false,
                            onClick = {
                                sortBy = if (sortBy == SearchSort.SEEDERS) SearchSort.SIZE else SearchSort.SEEDERS
                            },
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(QualityFilter.entries) { qf ->
                        GlassSearchPill(
                            label = qf.label,
                            selected = qualityFilter == qf,
                            onClick = { qualityFilter = qf },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                when {
                    loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AccentPurple)
                        }
                    }
                    error != null -> {
                        Text(
                            text = error!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    displayedResults.isEmpty() -> {
                        Text(
                            text = if (results.isEmpty()) "No results found." else "No results match '${qualityFilter.label}'.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = bottomContentPadding),
                        ) {
                            items(displayedResults, key = { it.infoHash.lowercase() }) { item ->
                                val healthColor = when {
                                    item.seeders >= 50 -> HealthGreen
                                    item.seeders >= 10 -> HealthYellow
                                    else -> HealthRed
                                }
                                val reduced = LocalReducedEffects.current
                                val interaction = remember { MutableInteractionSource() }
                                val pressed by interaction.collectIsPressedAsState()
                                val scale by animateFloatAsState(
                                    targetValue = if (pressed && !reduced) 0.98f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                    label = "resultScale",
                                )

                                val cardShape = RoundedCornerShape(20.dp)
                                val cardBg = Brush.verticalGradient(
                                    if (isDark) listOf(
                                        Color(0xFF302343).copy(alpha = 0.65f),
                                        Color(0xFF171326).copy(alpha = 0.55f),
                                    ) else listOf(
                                        Color.White.copy(alpha = 0.82f),
                                        Color(0xFFEDE5FF).copy(alpha = 0.62f),
                                    )
                                )
                                val cardBorder = Brush.linearGradient(
                                    listOf(
                                        Color.White.copy(alpha = if (isDark) 0.26f else 0.98f),
                                        AccentPurple.copy(alpha = 0.22f),
                                    )
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .clip(cardShape)
                                        .background(cardBg)
                                        .border(1.dp, cardBorder, cardShape)
                                        .clickable(
                                            interactionSource = interaction,
                                            indication = null,
                                            onClick = { onSelectMagnet(item.toMagnet()) },
                                        ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (isDark) Color(0xFFF5F0FF)
                                                    else Color(0xFF251B39),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )

                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                ResultMetaPill(
                                                    formatSearchSize(item.sizeBytes),
                                                    AccentPurple,
                                                )
                                                ResultMetaPill(
                                                    "S: ${item.seeders}",
                                                    healthColor,
                                                )
                                                ResultMetaPill(
                                                    "L: ${item.leechers}",
                                                    AccentPurple,
                                                )
                                            }

                                            if (item.tracker.isNotBlank()) {
                                                Text(
                                                    item.tracker,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isDark) Color(0xFFB6A7D0)
                                                        else Color(0xFF66528C),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }

                                        Spacer(Modifier.width(10.dp))

                                        IconButton(
                                            onClick = { onSelectMagnet(item.toMagnet()) },
                                            modifier = Modifier
                                                .size(48.dp)
                                                .padding(3.dp)
                                                .then(
                                                    if (!reduced) Modifier.shadow(
                                                        elevation = 8.dp,
                                                        shape = CircleShape,
                                                        ambientColor = AccentPurple,
                                                        spotColor = AccentPurple,
                                                    ) else Modifier
                                                )
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(
                                                            Color(0xFF7C3AED),
                                                            Color(0xFFA855F7),
                                                        )
                                                    )
                                                )
                                                .border(
                                                    1.dp,
                                                    Color.White.copy(alpha = 0.35f),
                                                    CircleShape,
                                                ),
                                        ) {
                                            Icon(
                                                Icons.Filled.PlayArrow,
                                                contentDescription = "Stream",
                                                tint = Color.White,
                                                modifier = Modifier.size(26.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedMovie?.let { movie ->
        MovieDetailsDialog(
            movie = movie,
            onDismiss = { selectedMovie = null },
            onSearch = {
                selectedMovie = null
                runSearch(searchTerm = cleanSearchTitle(movie.title))
            },
        )
    }

    if (showTmdbDialog) {
        var draftKey by remember(tmdbKey) { mutableStateOf(tmdbKey) }
        var reveal by remember { mutableStateOf(false) }
        var verifying by remember { mutableStateOf(false) }
        var validation by remember { mutableStateOf<TmdbKeyCheck?>(null) }
        var resolverMenu by remember { mutableStateOf(false) }
        val dialogScope = rememberCoroutineScope()
        val clipboard = LocalClipboardManager.current
        val links = LocalUriHandler.current
        fun verify(save: Boolean) {
            if (verifying || draftKey.isBlank()) return
            val candidate = draftKey.trim()
            verifying = true
            validation = null
            dialogScope.launch {
                try {
                    val result = checkTmdbKey(candidate, tmdbResolver)
                    validation = result
                    if (result == TmdbKeyCheck.Valid && save) {
                        tmdbKey = candidate
                        prefs.edit().putString("tmdb_key", candidate).apply()
                        discoverReload++
                        showTmdbDialog = false
                    }
                } finally { verifying = false }
            }
        }
        AlertDialog(
            onDismissRequest = { showTmdbDialog = false },
            title = { Text("TMDB API Key") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        "Get a TMDB developer API key or Read Access Token. Sign in on TMDB, request a key, then copy it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    SettingsOutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        links.openUri("https://www.themoviedb.org/settings/api")
                    }) { Text("Get API Key ↗") }
                    Text("If registration is difficult on mobile, use Desktop site in your browser.",
                        style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(
                        value = draftKey,
                        onValueChange = { draftKey = it; validation = null },
                        enabled = !verifying,
                        singleLine = true,
                        placeholder = { Text("API Key or Read Access Token") },
                        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SettingsTextButton(enabled = !verifying, onClick = {
                            clipboard.getText()?.text?.trim()?.let { draftKey = it; validation = null }
                        }) { Text("Paste") }
                        SettingsTextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Hide" else "Show") }
                        SettingsTextButton(enabled = !verifying && draftKey.isNotBlank(), onClick = { verify(false) }) { Text("Verify") }
                    }
                    if (verifying) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(if (verifying) "Checking TMDB…" else validation?.message
                        ?: if (tmdbKey.isNotBlank()) "Key saved · verify to check connection" else "No key configured",
                        color = if (validation == TmdbKeyCheck.Invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("TMDB DNS", style = MaterialTheme.typography.labelLarge)
                            Text("TMDB API & posters only", style = MaterialTheme.typography.labelSmall)
                        }
                        Box {
                            SettingsTextButton(enabled = !verifying, onClick = { resolverMenu = true },
                                contentPadding = PaddingValues(horizontal = 10.dp)) { Text(tmdbResolver.label + " ▾") }
                            DropdownMenu(expanded = resolverMenu, onDismissRequest = { resolverMenu = false }) {
                                TmdbResolver.entries.forEach { mode ->
                                    DropdownMenuItem(text = { Text(mode.label) }, onClick = {
                                        TmdbDns.select(context, mode)
                                        validation = null
                                        resolverMenu = false
                                    }, leadingIcon = if (mode == tmdbResolver) ({ Icon(Icons.Default.Check, null) }) else null)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "18+ Mature Row (R / A-Rated)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "Off by default. Requires TMDB key.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        SettingsSwitch(
                            checked = show18Plus,
                            onCheckedChange = { enabled ->
                                show18Plus = enabled
                                prefs.edit().putBoolean("show_18_plus", enabled).apply()
                            },
                        )
                    }
                }
            },
            confirmButton = {
                SettingsTextButton(
                    enabled = !verifying && draftKey.isNotBlank(),
                    onClick = { verify(true) },
                ) {
                    Text("Save & Verify")
                }
            },
            dismissButton = {
                Row {
                    if (tmdbKey.isNotBlank()) {
                        SettingsTextButton(
                            enabled = !verifying,
                            onClick = {
                                tmdbKey = ""
                                prefs.edit().remove("tmdb_key").apply()
                                showTmdbDialog = false
                            },
                        ) {
                            Text("Clear")
                        }
                    }
                    SettingsTextButton(onClick = { showTmdbDialog = false }) {
                        Text("Cancel")
                    }
                }
            },
        )
    }
}

@Composable
private fun FeaturedMovieCarousel(movies: List<DiscoverItem>, onMovie: (DiscoverItem) -> Unit, autoAdvance: Boolean) {
    val pager = rememberPagerState(pageCount = { movies.size })
    val reduced = LocalReducedEffects.current
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(autoAdvance, reduced, dragged, pager.isScrollInProgress, pager.currentPage, movies.size) {
        if (autoAdvance && !reduced && !dragged && !pager.isScrollInProgress && movies.size > 1) {
            delay(6_000)
            if (!pager.isScrollInProgress) {
                pager.animateScrollToPage((pager.currentPage + 1) % movies.size)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth(),
            pageSpacing = 12.dp,
        ) { page ->
            val movie = movies[page]
            val url = movie.backdropUrl.ifBlank { movie.posterUrl }
            val artwork = rememberCineArtwork(url)
            val shape = RoundedCornerShape(22.dp)
            Box(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .clip(shape)
                    .background(Brush.horizontalGradient(listOf(Color(0xFF19132F), Color(0xFF39265D))))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), shape)
                    .clickable { onMovie(movie) },
            ) {
                val bitmap = artwork.bitmap
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = movie.title,
                        contentScale = ContentScale.Crop,
                        modifier = if (movie.backdropUrl.isNotBlank()) Modifier.fillMaxSize()
                        else Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.48f),
                    )
                } else if (artwork.loading) ArtworkShimmer(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.94f)))
                ))
                Column(
                    Modifier.align(Alignment.BottomStart).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(movie.title, color = Color.White, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val metadata = listOfNotNull(
                        movie.year.takeIf { it.isNotBlank() },
                        movie.rating.takeIf { it > 0.0 }?.let { String.format(java.util.Locale.US, "★ %.1f / 10", it) },
                    ).joinToString("  ·  ")
                    if (metadata.isNotBlank()) Text(metadata, color = Color(0xFFE5DBFF), style = MaterialTheme.typography.labelMedium)
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                        Text("Movie details", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
            repeat(movies.size) { index ->
                val selected = pager.currentPage == index
                Box(Modifier.size(width = if (selected) 18.dp else 6.dp, height = 6.dp)
                    .background(if (selected) AccentPurple else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f), CircleShape))
            }
        }
    }
}

@Composable
private fun MovieDetailsDialog(movie: DiscoverItem, onDismiss: () -> Unit, onSearch: () -> Unit) {
    val artwork = rememberCineArtwork(movie.backdropUrl.ifBlank { movie.posterUrl })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(movie.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center) {
                    val bitmap = artwork.bitmap
                    if (bitmap != null) Image(bitmap.asImageBitmap(), movie.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = if (movie.backdropUrl.isNotBlank()) ContentScale.Crop else ContentScale.Fit)
                    else if (artwork.loading) ArtworkShimmer(Modifier.fillMaxSize())
                }
                val metadata = listOfNotNull(
                    movie.year.takeIf { it.isNotBlank() },
                    movie.rating.takeIf { it > 0.0 }?.let { String.format(java.util.Locale.US, "★ %.1f / 10", it) }
                ).joinToString("  ·  ")
                if (metadata.isNotBlank()) Text(metadata, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                Text("Overview", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Text(movie.overview.ifBlank { "No overview available from the current catalog." },
                    style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onSearch) { Text("Find torrents") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

// Only use existing catalog metadata with an exact title + year match.
// Never query TMDB with arbitrary torrent filenames.
internal fun cachedMovieArtwork(context: Context, title: String): String? {
    val match = Regex("""^(.+?)[ ._\-]+(19\d{2}|20\d{2})(?:[ ._\-\[(]|$)""").find(title) ?: return null
    fun normalized(value: String) = value.lowercase(java.util.Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
    val name = normalized(match.groupValues[1])
    val year = match.groupValues[2]
    val prefs = context.getSharedPreferences("torrent_search_prefs", Context.MODE_PRIVATE)
    val matches = readDiscoverCache(prefs.getString("discover_cache_json", null))
        .flatMap { it.items }.filter { it.year == year && normalized(it.title) == name && it.backdropUrl.isNotBlank() }
        .map { it.backdropUrl }.distinct()
    return matches.singleOrNull()
}

@Composable
private fun MoviePosterTile(
    movie: DiscoverItem,
    onClick: () -> Unit,
    featured: Boolean = false,
) {
    val artwork = rememberCineArtwork(movie.posterUrl)
    val bitmap = artwork.bitmap

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val reduced = LocalReducedEffects.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduced) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "posterScale",
    )
    val shape = RoundedCornerShape(if (featured) 18.dp else 12.dp)
    val posterWidth = if (featured) 146.dp else 92.dp
    val posterHeight = if (featured) 210.dp else 132.dp
    val imageAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduced) 0 else 240),
        label = "posterFade",
    )

    Column(
        modifier = Modifier
            .width(posterWidth)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .size(width = posterWidth, height = posterHeight)
                .clip(shape)
                .background(
                    if (dark) Color(0xFF251B39)
                    else Color(0xFFE9DFFF)
                )
                .border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.35f else 0.95f),
                            AccentPurple.copy(alpha = 0.26f),
                        )
                    ),
                    shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val loadedPoster = bitmap
            if (loadedPoster != null) {
                Image(
                    bitmap = loadedPoster.asImageBitmap(),
                    contentDescription = movie.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    alpha = imageAlpha,
                )
            } else {
                if (artwork.loading) ArtworkShimmer(Modifier.fillMaxSize())
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = AccentPurple.copy(alpha = 0.5f),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = movie.title,
            style = if (featured) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private suspend fun loadDiscoverSectionsProgressive(
    tmdbKey: String,
    show18Plus: Boolean = false,
    resolver: TmdbResolver = TmdbResolver.Cloudflare,
    onUpdate: (List<DiscoverSection>) -> Unit,
): List<DiscoverSection> = supervisorScope {
    val resultMap = LinkedHashMap<String, DiscoverSection>()

    suspend fun runTasks(
        tasks: List<Pair<String, suspend () -> List<DiscoverItem>>>,
        pathMap: Map<String, String> = emptyMap(),
    ): List<DiscoverSection> {
        val orderedTitles = tasks.map { it.first }
        val jobs = tasks.map { (title, fetcher) ->
            async {
                val items = withTimeoutOrNull(8_000L) {
                    runCatching { fetcher() }.getOrDefault(emptyList())
                } ?: emptyList()
                if (items.isNotEmpty()) {
                    synchronized(resultMap) {
                        resultMap[title] = DiscoverSection(title = title, items = items, tmdbPath = pathMap[title])
                        val snapshot = orderedTitles.mapNotNull { resultMap[it] }
                        onUpdate(snapshot)
                    }
                }
            }
        }
        jobs.awaitAll()
        return orderedTitles.mapNotNull { resultMap[it] }
    }

    if (tmdbKey.isNotBlank()) {
        val tmdbPaths = mutableListOf(
            "Trending Movies" to "/trending/movie/week",
            "Bollywood" to "/discover/movie?with_original_language=hi&sort_by=popularity.desc",
            "South Indian" to "/discover/movie?with_original_language=ta%7Cte%7Cml&sort_by=popularity.desc",
            "Hollywood" to "/discover/movie?with_original_language=en&sort_by=popularity.desc",
            "Web Series & TV" to "/trending/tv/week",
            "Anime" to "/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc",
            "K-Drama & Korean" to "/discover/tv?with_original_language=ko&sort_by=popularity.desc",
            "Action" to "/discover/movie?with_genres=28&sort_by=popularity.desc",
            "Sci-Fi" to "/discover/movie?with_genres=878&sort_by=popularity.desc",
            "Horror" to "/discover/movie?with_genres=27&sort_by=popularity.desc",
            "Thriller & Mystery" to "/discover/movie?with_genres=53%7C9648&sort_by=popularity.desc",
            "Comedy" to "/discover/movie?with_genres=35&sort_by=popularity.desc",
            "Crime" to "/discover/movie?with_genres=80&sort_by=popularity.desc",
            "Animation" to "/discover/movie?with_genres=16&sort_by=popularity.desc",
        )
        if (show18Plus) {
            tmdbPaths.add(
                "18+ Mature (R / A-Rated)" to "/discover/movie?certification_country=US&certification=R%7CNC-17&sort_by=popularity.desc",
            )
        }
        val pathMap = tmdbPaths.toMap()
        val tmdbTasks: List<Pair<String, suspend () -> List<DiscoverItem>>> = tmdbPaths.map { (title, path) ->
            title to { fetchTmdb(path, tmdbKey, resolver) }
        }
        val built = runTasks(tmdbTasks, pathMap)
        if (built.isNotEmpty()) return@supervisorScope built
    }

    resultMap.clear()
    val fallbackTasks: List<Pair<String, suspend () -> List<DiscoverItem>>> = listOf(
        "Trending Movies" to { fetchItunesRss("https://itunes.apple.com/in/rss/topmovies/limit=15/json") },
        "Hollywood" to { fetchItunesRss("https://itunes.apple.com/us/rss/topmovies/limit=15/json") },
        "Anime" to { fetchJikanAnime() },
        "Animation" to { fetchItunesRss("https://itunes.apple.com/us/rss/topmovies/limit=15/genre=4402/json") },
        "Sci-Fi" to { fetchItunesRss("https://itunes.apple.com/us/rss/topmovies/limit=15/genre=4413/json") },
        "Action" to { fetchItunesRss("https://itunes.apple.com/us/rss/topmovies/limit=15/genre=4401/json") },
    )
    runTasks(fallbackTasks)
}

private enum class TmdbKeyCheck(val message: String) {
    Valid("Connected · API credentials verified"),
    Invalid("Invalid or unauthorized API key / token"),
    RateLimited("TMDB rate limit reached. Try again later."),
    Unavailable("Could not connect to TMDB. Check internet and try again.")
}

private suspend fun checkTmdbKey(key: String, resolver: TmdbResolver): TmdbKeyCheck = withContext(Dispatchers.IO) {
    if (key.isBlank() || key.length > 4096 || key.any { it.isWhitespace() }) return@withContext TmdbKeyCheck.Invalid
    val bearer = key.startsWith("eyJ")
    val endpoint = "https://api.themoviedb.org/3/configuration" +
        if (bearer) "" else "?api_key=${URLEncoder.encode(key, "UTF-8")}"
    val connection = try { TmdbDns.open(URL(endpoint), resolver) } catch (_: java.io.IOException) { return@withContext TmdbKeyCheck.Unavailable }
    connection.apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/json")
        if (bearer) setRequestProperty("Authorization", "Bearer $key")
    }
    try {
        when (connection.responseCode) {
            200 -> TmdbKeyCheck.Valid
            401, 403 -> TmdbKeyCheck.Invalid
            429 -> TmdbKeyCheck.RateLimited
            else -> TmdbKeyCheck.Unavailable
        }
    } catch (e: java.io.IOException) { TmdbKeyCheck.Unavailable }
    finally { connection.disconnect() }
}

private suspend fun fetchTmdb(path: String, keyOrToken: String, resolver: TmdbResolver): List<DiscoverItem> = withContext(Dispatchers.IO) {
    val isBearer = keyOrToken.startsWith("eyJ")
    val urlStr = if (isBearer) {
        "https://api.themoviedb.org/3$path"
    } else {
        val sep = if (path.contains("?")) "&" else "?"
        "https://api.themoviedb.org/3$path${sep}api_key=${URLEncoder.encode(keyOrToken, "UTF-8")}"
    }
    val conn = TmdbDns.open(URL(urlStr), resolver).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", "TorrentPlayer/1.0")
        setRequestProperty("Accept", "application/json")
        if (isBearer) {
            setRequestProperty("Authorization", "Bearer $keyOrToken")
        }
    }
    try {
        if (conn.responseCode !in 200..299) return@withContext emptyList()
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title", "").ifBlank { obj.optString("name", "") }.trim()
                val posterPath = if (obj.isNull("poster_path")) "" else obj.optString("poster_path", "")
                if (title.isNotEmpty() && posterPath.startsWith("/")) {
                    val backdrop = if (obj.isNull("backdrop_path")) "" else obj.optString("backdrop_path", "")
                    val date = obj.optString("release_date", "").ifBlank { obj.optString("first_air_date", "") }
                    add(DiscoverItem(
                        title = title,
                        posterUrl = "https://image.tmdb.org/t/p/w342$posterPath",
                        backdropUrl = if (backdrop.startsWith("/")) "https://image.tmdb.org/t/p/w780$backdrop" else "",
                        year = date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty(),
                        rating = obj.optDouble("vote_average", 0.0).takeIf { it in 0.0..10.0 } ?: 0.0,
                        overview = obj.optString("overview", "").take(4000),
                    ))
                }
            }
        }.take(20)
    } finally {
        conn.disconnect()
    }
}

private suspend fun fetchJikanAnime(): List<DiscoverItem> = withContext(Dispatchers.IO) {
    val conn = AppDns.open(URL("https://api.jikan.moe/v4/top/anime?limit=15")).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", "TorrentPlayer/1.0")
    }
    try {
        if (conn.responseCode !in 200..299) return@withContext emptyList()
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONObject(body).optJSONArray("data") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title_english", "").takeIf { it.isNotBlank() && it != "null" }
                    ?: obj.optString("title", "")
                val poster = obj.optJSONObject("images")
                    ?.optJSONObject("jpg")
                    ?.optString("image_url", "") ?: ""
                if (title.isNotBlank() && poster.startsWith("http")) {
                    add(DiscoverItem(title = title.trim(), posterUrl = poster))
                }
            }
        }
    } finally {
        conn.disconnect()
    }
}

private suspend fun fetchItunesRss(url: String): List<DiscoverItem> = withContext(Dispatchers.IO) {
    val conn = AppDns.open(URL(url)).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", "TorrentPlayer/1.0")
    }
    try {
        if (conn.responseCode !in 200..299) return@withContext emptyList()
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val entries = JSONObject(body).optJSONObject("feed")?.optJSONArray("entry") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until entries.length()) {
                val obj = entries.getJSONObject(i)
                val title = obj.optJSONObject("im:name")?.optString("label", "")?.trim() ?: ""
                val images = obj.optJSONArray("im:image")
                val poster = if (images != null && images.length() > 0) {
                    images.getJSONObject(images.length() - 1).optString("label", "")
                } else {
                    ""
                }
                if (title.isNotEmpty() && poster.startsWith("http")) {
                    add(DiscoverItem(title = title, posterUrl = poster))
                }
            }
        }
    } finally {
        conn.disconnect()
    }
}

private suspend fun fetchEmberglow(query: String): List<TorrentSearchResult> = withContext(Dispatchers.IO) {
    val encoded = URLEncoder.encode(query, "UTF-8")
    val conn = AppDns.open(URL("https://search.emberglow.tech/search?q=$encoded&limit=100")).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "TorrentPlayer/1.0")
    }
    try {
        if (conn.responseCode !in 200..299) {
            throw RuntimeException("HTTP ${conn.responseCode}")
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val root = JSONObject(body)
        val arr = root.optJSONArray("results") ?: JSONArray()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val hash = if (obj.isNull("infohash")) "" else obj.optString("infohash", "")
                val magnet = if (obj.isNull("magnet")) "" else obj.optString("magnet", "")
                if (hash.length != 40 && !magnet.startsWith("magnet:")) continue
                val keyHash = hash.ifBlank { magnet }
                add(
                    TorrentSearchResult(
                        name = if (obj.isNull("title")) "Unknown" else obj.optString("title", "Unknown"),
                        infoHash = keyHash,
                        sizeBytes = obj.optLong("size", 0L),
                        seeders = obj.optInt("seeders", 0),
                        leechers = obj.optInt("peers", 0),
                        tracker = if (obj.isNull("tracker")) "" else obj.optString("tracker", ""),
                        magnet = magnet,
                    ),
                )
            }
        }.distinctBy { it.infoHash.lowercase() }.sortedByDescending { it.seeders }
    } finally {
        conn.disconnect()
    }
}

private suspend fun fetchApiBay(query: String): List<TorrentSearchResult> = withContext(Dispatchers.IO) {
    val encoded = URLEncoder.encode(query, "UTF-8")
    val conn = AppDns.open(URL("https://apibay.org/q.php?q=$encoded")).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", "TorrentPlayer/1.0")
    }
    try {
        if (conn.responseCode !in 200..299) {
            throw RuntimeException("HTTP ${conn.responseCode}")
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONArray(body)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val hash = obj.optString("info_hash", "")
                if (hash.length != 40 || hash.all { it == '0' }) continue
                add(
                    TorrentSearchResult(
                        name = obj.optString("name", "Unknown"),
                        infoHash = hash,
                        sizeBytes = obj.optString("size", "0").toLongOrNull() ?: 0L,
                        seeders = obj.optString("seeders", "0").toIntOrNull() ?: 0,
                        leechers = obj.optString("leechers", "0").toIntOrNull() ?: 0,
                        tracker = "TPB",
                    ),
                )
            }
        }.distinctBy { it.infoHash.lowercase() }.sortedByDescending { it.seeders }
    } finally {
        conn.disconnect()
    }
}

private fun formatSearchSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return String.format("%.2f %s", value, units[unit])
}


private fun writeDiscoverCache(sections: List<DiscoverSection>): String {
    val arr = JSONArray()
    for (sec in sections) {
        val obj = JSONObject()
        obj.put("title", sec.title)
        if (sec.tmdbPath != null) obj.put("path", sec.tmdbPath)
        val itemsArr = JSONArray()
        for (it in sec.items) {
            val io = JSONObject()
            io.put("t", it.title)
            io.put("p", it.posterUrl)
            io.put("b", it.backdropUrl)
            io.put("y", it.year)
            io.put("r", it.rating)
            io.put("o", it.overview)
            itemsArr.put(io)
        }
        obj.put("items", itemsArr)
        arr.put(obj)
    }
    return arr.toString()
}

private fun readDiscoverCache(raw: String?): List<DiscoverSection> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        val out = mutableListOf<DiscoverSection>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val title = obj.optString("title", "")
            val path = obj.optString("path", "").ifBlank { null }
            val itemsArr = obj.optJSONArray("items") ?: continue
            val items = mutableListOf<DiscoverItem>()
            for (j in 0 until itemsArr.length()) {
                val io = itemsArr.getJSONObject(j)
                items.add(DiscoverItem(
                    io.optString("t", ""), io.optString("p", ""),
                    io.optString("b", ""), io.optString("y", ""),
                    io.optDouble("r", 0.0), io.optString("o", ""),
                ))
            }
            if (title.isNotBlank() && items.isNotEmpty()) {
                out.add(DiscoverSection(title = title, items = items, tmdbPath = path))
            }
        }
        out
    }.getOrDefault(emptyList())
}


@Composable
internal fun GlassSearchPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pillScale",
    )
    val shape = RoundedCornerShape(50)
    val bgBrush = when {
        selected -> Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7)))
        isDark -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.05f)))
        else -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.88f), Color(0xFFF3EEFF).copy(alpha = 0.72f)))
    }
    val borderBrush = when {
        selected -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f), Color(0xFFD8B4FE).copy(alpha = 0.35f)))
        isDark -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f)))
        else -> Brush.linearGradient(listOf(Color.White, AccentPurple.copy(alpha = 0.22f)))
    }
    val contentColor = when {
        selected -> Color.White
        isDark -> Color(0xFFE5DEFF)
        else -> Color(0xFF2D2246)
    }

    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (selected) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = shape,
                        ambientColor = AccentPurple,
                        spotColor = AccentPurple,
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(bgBrush)
            .advancedGlassSurface(radiusDp = 999f, style = if (selected) 2f else 1f, interaction = interaction)
            .border(1.dp, borderBrush, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
        )
    }
}


@Composable
private fun ResultMetaPill(label: String, tint: Color) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val foreground = if (dark) {
        when (tint) {
            HealthGreen -> Color(0xFF86EFAC)
            HealthYellow -> Color(0xFFFDE68A)
            HealthRed -> Color(0xFFFCA5A5)
            else -> Color(0xFFD8B4FE)
        }
    } else {
        when (tint) {
            HealthGreen -> Color(0xFF166534)
            HealthYellow -> Color(0xFF854D0E)
            HealthRed -> Color(0xFFB91C1C)
            else -> Color(0xFF6D28D9)
        }
    }

    Text(
        text = label,
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.12f))
            .border(1.dp, tint.copy(alpha = 0.20f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
    )
}
