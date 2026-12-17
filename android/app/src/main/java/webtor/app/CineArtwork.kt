package webtor.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class CineArtwork(val bitmap: Bitmap? = null, val loading: Boolean = false)

internal object CineArtworkCache {
    private val loads = Array(64) { kotlinx.coroutines.sync.Mutex() }
    private val slots = kotlinx.coroutines.sync.Semaphore(4)
    fun releaseMemory() = memory.evictAll()

    // Guarded by lock. Rescan only at the high-water mark, then reserve headroom.
    private var diskBytes = -1L
    private const val MAX_DISK = 64L * 1024 * 1024
    private const val MAX_IMAGE = 5 * 1024 * 1024
    private val lock = Any()
    private val memory = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun cached(url: String): Bitmap? = memory.get(url)

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    suspend fun load(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        memory.get(url)?.let { return it }
        return loads[url.hashCode() and 63].withLock {
            memory.get(url) ?: slots.withPermit { fetch(context, url) }
        }
    }

    private suspend fun fetch(context: Context, url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        memory.get(url)?.let { return@withContext it }
        try {
            val dir = File(context.cacheDir, "cine_artwork_v1")
            val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            val file = File(dir, "$key.img")
            val cachedBytes = synchronized(lock) {
                if (file.isFile && file.length() in 1L..MAX_IMAGE.toLong()) file.readBytes() else null
            }
            if (cachedBytes != null) {
                val bitmap = decode(cachedBytes)
                if (bitmap != null) {
                    file.setLastModified(System.currentTimeMillis())
                    memory.put(url, bitmap)
                    return@withContext bitmap
                }
                synchronized(lock) { file.delete() }
            }
            val uri = URL(url)
            if (uri.protocol != "https") return@withContext null
            val connection = if (TmdbDns.allows(uri)) TmdbDns.open(uri, TmdbDns.mode(context)) else AppDns.open(uri)
            val bytes = try {
                connection.connectTimeout = 5000
                connection.readTimeout = 8000
                connection.instanceFollowRedirects = false
                if (connection.responseCode !in 200..299 || connection.contentLength > MAX_IMAGE) return@withContext null
                connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > MAX_IMAGE) return@withContext null
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            } finally {
                connection.disconnect()
            }
            val bitmap = decode(bytes) ?: return@withContext null
            memory.put(url, bitmap)
            // A disk failure must not discard a valid downloaded image.
            try {
                synchronized(lock) {
                    if (dir.isDirectory || dir.mkdirs()) {
                        val temp = File.createTempFile("art", ".tmp", dir)
                        try {
                            temp.writeBytes(bytes)
                            if (temp.renameTo(file)) {
                                if (diskBytes >= 0L) diskBytes += bytes.size
                                if (diskBytes < 0L || diskBytes > MAX_DISK) {
                                    val entries = dir.listFiles { f -> f.extension == "img" }
                                    diskBytes = entries?.sumOf { it.length() } ?: -1L
                                    if (entries != null && diskBytes > MAX_DISK) {
                                        for (entry in entries.sortedBy { it.lastModified() }) {
                                            if (diskBytes <= MAX_DISK * 7 / 8) break
                                            val size = entry.length()
                                            if (entry.delete()) diskBytes -= size
                                        }
                                    }
                                }
                            }
                        } finally {
                            temp.delete()
                        }
                    }
                }
            } catch (_: java.io.IOException) {}
            bitmap
        } catch (_: java.io.IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

@Composable
internal fun rememberCineArtwork(url: String): CineArtwork {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val dnsRevision by AppDns.revision.collectAsState()
    val tmdbRevision by TmdbDns.revision.collectAsState()
    val tmdb = remember(url) { runCatching { TmdbDns.allows(URL(url)) }.getOrDefault(false) }
    val scopedRevision = if (tmdb) tmdbRevision else 0L
    var state by remember(url, dnsRevision, scopedRevision) {
        val cached = CineArtworkCache.cached(url)
        mutableStateOf(CineArtwork(cached, cached == null && url.isNotBlank()))
    }
    LaunchedEffect(url, dnsRevision, scopedRevision) {
        if (state.loading) state = CineArtwork(CineArtworkCache.load(context, url), false)
    }
    return state
}

@Composable
internal fun ArtworkShimmer(modifier: Modifier = Modifier) {
    val reduced = LocalReducedEffects.current
    if (reduced) return
    val phase by rememberInfiniteTransition(label = "artworkShimmer").animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "artworkShimmerPosition",
    )
    Box(modifier.drawBehind {
        if (size.width > 0f) {
            val x = size.width * phase
            drawRect(Brush.linearGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.20f), Color.Transparent),
                start = Offset(x - size.width * 0.3f, 0f),
                end = Offset(x + size.width * 0.3f, size.height),
            ))
        }
    })
}
