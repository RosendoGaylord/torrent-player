package webtor.app

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

private enum class DiscoveryCategory(val title: String, val query: String) {
    POPULAR("Popular music", "popular music videos"),
    BENGALI("Bengali music", "Bengali official music videos"),
    BOLLYWOOD("Bollywood music", "Hindi Bollywood official songs"),
    NEW("New releases", "new official music releases"),
    INTERNATIONAL("International music", "international English official music videos");
    fun searchTerm(): String = if (this == NEW)
        "$query ${Calendar.getInstance().get(Calendar.YEAR)}" else query
}

/** Main-thread-only in-memory cache. A failed refresh preserves the last successful result. */
private object DiscoveryCache {
    data class Entry(val items: List<OnlineResult>, val attemptedAt: Long, val failed: Boolean)
    val rows = mutableStateMapOf<DiscoveryCategory, Entry>()
}

@Composable
internal fun OnlineDiscoveryHome(
    modifier: Modifier = Modifier,
    bottomPadding: Dp,
    active: Boolean,
    onPlay: (OnlineResult, List<OnlineResult>) -> Unit,
    onSave: (OnlineResult) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var refresh by remember { mutableIntStateOf(0) }
    var handledRefresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }

    LaunchedEffect(resumed, active, refresh) {
        if (!resumed || !active) return@LaunchedEffect
        try {
            history = withContext(Dispatchers.IO) { OnlineRecentHistory.read(context) }
            var force = refresh != handledRefresh
            handledRefresh = refresh
            while (true) {
                for (category in DiscoveryCategory.entries) {
                    // Do not contend with an active online audio/video session for extractor access.
                    if (OnlinePlaybackOwner.active?.wantsPlayback == true) break
                    val old = DiscoveryCache.rows[category]
                    val now = SystemClock.elapsedRealtime()
                    val ttl = if (old?.failed == true) OnlineDiscoveryPolicy.RETRY_MS else OnlineDiscoveryPolicy.REFRESH_MS
                    if (!force && old != null && now - old.attemptedAt < ttl) continue
                    loading = true
                    try {
                        val items = NewPipeMediaProvider.discovery(category.searchTerm()) ?: break
                        val found = OnlineDiscoveryPolicy.row(items)
                        DiscoveryCache.rows[category] = DiscoveryCache.Entry(
                            if (found.isNotEmpty()) found else old?.items.orEmpty(),
                            SystemClock.elapsedRealtime(), found.isEmpty())
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        DiscoveryCache.rows[category] = DiscoveryCache.Entry(old?.items.orEmpty(), SystemClock.elapsedRealtime(), true)
                    } catch (_: LinkageError) {
                        DiscoveryCache.rows[category] = DiscoveryCache.Entry(old?.items.orEmpty(), SystemClock.elapsedRealtime(), true)
                    }
                    // Yield the extractor mutex between small category requests.
                    delay(350L)
                }
                force = false
                loading = false
                delay(OnlineDiscoveryPolicy.RETRY_MS)
            }
        } finally { loading = false }
    }
    val featured = DiscoveryCache.rows[DiscoveryCategory.POPULAR]?.items.orEmpty().take(6)
    val failures = DiscoveryCache.rows.values.any { it.failed }
    val hasContent = DiscoveryCache.rows.values.any { it.items.isNotEmpty() }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = bottomPadding)) {
        item(key = "discovery_header") {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Discover YouTube", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    IconButton(enabled = !loading, onClick = { refresh++ }) {
                        Icon(Icons.Default.Refresh, "Refresh discovery")
                    }
                }
                Text("Search-based suggestions · not official charts",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                if (failures) Text(
                    if (hasContent) "Some sections could not refresh. Showing available results."
                    else "Discovery unavailable. Tap refresh or use search.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item(key = "featured") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Featured videos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (featured.isNotEmpty()) FeaturedOnlineVideos(featured, active && resumed, onPlay)
                else {
                    val pending = DiscoveryCache.rows[DiscoveryCategory.POPULAR]?.failed != true
                    DiscoveryFeaturedPlaceholder(active && resumed && pending && loading)
                }
            }
        }
        if (history.isNotEmpty()) item(key = "recent") {
            DiscoveryRail("Recently played", history, onPlay, onSave)
        }
        DiscoveryCategory.entries.forEach { category ->
            val items = DiscoveryCache.rows[category]?.items.orEmpty()
            item(key = category.name) {
                if (items.isNotEmpty()) DiscoveryRail(category.title, items, onPlay, onSave)
                else DiscoveryPlaceholderRail(category.title,
                    active && resumed && loading && DiscoveryCache.rows[category]?.failed != true)
            }
        }

    }
}

@Composable
private fun FeaturedOnlineVideos(items: List<OnlineResult>, active: Boolean,
    onPlay: (OnlineResult, List<OnlineResult>) -> Unit) {
    val pager = rememberPagerState(pageCount = { items.size })
    val reduced = LocalReducedEffects.current
    LaunchedEffect(active, reduced, items) {
        if (active && !reduced && items.size > 1) {
            while (true) {
                delay(6500)
                if (!pager.isScrollInProgress) {
                    pager.animateScrollToPage((pager.currentPage + 1) % items.size)
                }
            }
        }
    }
    HorizontalPager(state = pager, pageSpacing = 10.dp, modifier = Modifier.fillMaxWidth()) { index ->
        val item = items.getOrNull(index) ?: return@HorizontalPager
        val shape = RoundedCornerShape(22.dp)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape)
            .background(Color(0xFF211637)).border(1.dp, Color.White.copy(alpha = 0.3f), shape)
            .clickable { onPlay(item, items) }) {
            OnlineDiscoveryImage(item, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            Column(Modifier.align(Alignment.BottomStart).padding(15.dp)) {
                Text(item.title, color = Color.White, style = MaterialTheme.typography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                Text(item.uploader, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayArrow, null, tint = Color.White)
                    Text("Watch now", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        repeat(items.size) { index ->
            Box(Modifier.size(width = if (pager.currentPage == index) 18.dp else 6.dp, height = 6.dp)
                .clip(CircleShape).background(if (pager.currentPage == index) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)))
        }
    }
}

@Composable
private fun DiscoveryRail(title: String, items: List<OnlineResult>,
    onPlay: (OnlineResult, List<OnlineResult>) -> Unit, onSave: (OnlineResult) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items, key = { it.page }) { item ->
                val shape = RoundedCornerShape(16.dp)
                ThemedCard(modifier = Modifier.width(168.dp).clip(shape).clickable { onPlay(item, items) }, shape = shape) {
                    Column {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))) {
                            OnlineDiscoveryImage(item, Modifier.fillMaxSize())
                            if (item.duration > 0) Text(playbackTime(item.duration * 1000L),
                                Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(5.dp))
                                    .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 4.dp, vertical = 2.dp),
                                color = Color.White, style = MaterialTheme.typography.labelSmall)
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(item.uploader, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { onSave(item) }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Default.PlaylistAdd, "Save to playlist", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnlineDiscoveryImage(item: OnlineResult, modifier: Modifier) {
    val artwork = rememberOnlineThumbnail(item.page)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val bitmap = artwork.bitmap
        if (bitmap != null) Image(bitmap.asImageBitmap(), null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else {
            if (artwork.loading) ArtworkShimmer(Modifier.fillMaxSize())
            Icon(Icons.Default.PlayArrow, null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), modifier = Modifier.size(38.dp))
        }
    }
}

/** Match the torrent discovery artwork treatment without fake playable entries. */
@Composable
private fun DiscoveryFeaturedPlaceholder(animate: Boolean) {
    val shape = RoundedCornerShape(22.dp)
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape)
        .background(Brush.verticalGradient(listOf(Color(0xFF302343), Color(0xFF171326))))
        .border(1.dp, Color.White.copy(alpha = 0.25f), shape)) {
        if (animate) ArtworkShimmer(Modifier.fillMaxSize())
        Icon(Icons.Default.PlayArrow, null, tint = Color.White.copy(alpha = 0.35f),
            modifier = Modifier.align(Alignment.Center).size(48.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.7f).height(18.dp).clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.15f)))
            Box(Modifier.fillMaxWidth(0.35f).height(10.dp).clip(RoundedCornerShape(5.dp))
                .background(Color.White.copy(alpha = 0.12f)))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        repeat(6) { Box(Modifier.size(6.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f))) }
    }
}

@Composable
private fun DiscoveryPlaceholderRail(title: String, animate: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(4) {
                val shape = RoundedCornerShape(16.dp)
                ThemedCard(modifier = Modifier.width(168.dp).clip(shape), shape = shape) {
                    Column {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center) {
                            if (animate) ArtworkShimmer(Modifier.fillMaxSize())
                            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(30.dp),
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                        }
                        Column(Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.fillMaxWidth(0.9f).height(10.dp).clip(RoundedCornerShape(5.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)))
                            Box(Modifier.fillMaxWidth(0.55f).height(8.dp).clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)))
                        }
                    }
                }
            }
        }
    }
}
