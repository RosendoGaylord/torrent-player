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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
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
private val CardDark = Color(0xFF161024)
private val HealthGreen = Color(0xFF22C55E)
private val HealthYellow = Color(0xFFEAB308)
private val HealthRed = Color(0xFFEF4444)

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

private data class TrendingMovie(
    val title: String,
    val posterUrl: String,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onSelectMagnet: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Search Torrents", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.Close, contentDescription = "Close search")
                    }
                },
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
    var trending by remember { mutableStateOf<List<TrendingMovie>>(emptyList()) }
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

    LaunchedEffect(Unit) {
        try {
            trending = fetchTrendingMovies()
        } catch (_: Exception) {
            // Silently skip if offline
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
            .background(Brush.verticalGradient(listOf(BgTop, BgBottom)))
            .padding(horizontal = 16.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!searchedOnce && !loading) {
                Spacer(Modifier.weight(0.16f))
            } else {
                Spacer(Modifier.height(10.dp))
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                placeholder = { Text("Search movies, shows to stream...", color = Color(0xFF9E94B8)) },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFFB7A6E8))
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentPurple,
                    unfocusedBorderColor = AccentPurple.copy(alpha = 0.65f),
                    focusedContainerColor = CardDark.copy(alpha = 0.7f),
                    unfocusedContainerColor = CardDark.copy(alpha = 0.55f),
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
                            Icon(Icons.Default.Clear, contentDescription = "Clear", tint = Color(0xFFB7A6E8))
                        }
                    }
                },
            )

            if (!searchedOnce && !loading) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = streamMode,
                        onClick = { onToggleStreamMode(!streamMode) },
                        leadingIcon = if (streamMode) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = {
                            Text(
                                if (streamMode) "Stream Mode: Auto-Clean ON" else "Stream Mode: Auto-Clean OFF",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }

                if (recentSearches.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Recent Searches :",
                        color = AccentPurple.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelLarge.copy(fontStyle = FontStyle.Italic),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recentSearches) { item ->
                            AssistChip(
                                onClick = { runSearch(searchTerm = item) },
                                label = { Text(item, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }

                if (trending.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Trending Movies",
                        color = Color(0xFFD8CCFA),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(trending, key = { it.title }) { movie ->
                            MoviePosterTile(
                                movie = movie,
                                onClick = { runSearch(searchTerm = movie.title) },
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(0.50f))
            } else {
                Spacer(Modifier.height(8.dp))

                // Source + Sort row
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SearchSource.entries) { item ->
                        FilterChip(
                            selected = source == item,
                            onClick = {
                                if (source != item) {
                                    source = item
                                    if (query.isNotBlank()) runSearch(activeSource = item)
                                }
                            },
                            label = { Text(item.label) },
                        )
                    }
                    item {
                        AssistChip(
                            onClick = {
                                sortBy = if (sortBy == SearchSort.SEEDERS) SearchSort.SIZE else SearchSort.SEEDERS
                            },
                            label = { Text("Sort: ${sortBy.label}") },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Quality & Language quick filter row
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(QualityFilter.entries) { qf ->
                        FilterChip(
                            selected = qualityFilter == qf,
                            onClick = { qualityFilter = qf },
                            label = { Text(qf.label, style = MaterialTheme.typography.labelSmall) },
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
                            contentPadding = PaddingValues(bottom = 88.dp),
                        ) {
                            items(displayedResults, key = { it.infoHash.lowercase() }) { item ->
                                val healthColor = when {
                                    item.seeders >= 50 -> HealthGreen
                                    item.seeders >= 10 -> HealthYellow
                                    else -> HealthRed
                                }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = CardDark),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectMagnet(item.toMagnet()) },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(healthColor),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            val sourceTag = if (item.tracker.isNotBlank()) "  •  ${item.tracker}" else ""
                                            Text(
                                                text = "${formatSearchSize(item.sizeBytes)}  •  S: ${item.seeders}  •  L: ${item.leechers}$sourceTag",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        IconButton(onClick = { onSelectMagnet(item.toMagnet()) }) {
                                            Icon(
                                                Icons.Filled.PlayArrow,
                                                contentDescription = "Stream",
                                                tint = AccentPurple,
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
}

@Composable
private fun MoviePosterTile(
    movie: TrendingMovie,
    onClick: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, movie.posterUrl) {
        value = withContext(Dispatchers.IO) {
            try {
                URL(movie.posterUrl).openStream().use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) {
                null
            }
        }
    }

    Column(
        modifier = Modifier
            .width(92.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(width = 92.dp, height = 132.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CardDark),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = movie.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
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
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFD8CCFA),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private suspend fun fetchTrendingMovies(): List<TrendingMovie> = withContext(Dispatchers.IO) {
    val conn = (URL("https://itunes.apple.com/in/rss/topmovies/limit=15/json").openConnection() as HttpURLConnection).apply {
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
                    add(TrendingMovie(title = title, posterUrl = poster))
                }
            }
        }
    } finally {
        conn.disconnect()
    }
}

private suspend fun fetchEmberglow(query: String): List<TorrentSearchResult> = withContext(Dispatchers.IO) {
    val encoded = URLEncoder.encode(query, "UTF-8")
    val conn = (URL("https://search.emberglow.tech/search?q=$encoded&limit=100").openConnection() as HttpURLConnection).apply {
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
    val conn = (URL("https://apibay.org/q.php?q=$encoded").openConnection() as HttpURLConnection).apply {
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
