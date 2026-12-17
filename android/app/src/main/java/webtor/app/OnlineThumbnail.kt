package webtor.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** Isolated memory cache, fixed public host, no redirects or arbitrary extractor image URLs. */
internal object OnlineThumbnailCache {
    private val loads = Array(64) { kotlinx.coroutines.sync.Mutex() }
    fun releaseMemory() = memory.evictAll()
    private const val MAX_BYTES = 1024 * 1024
    private val permits = Semaphore(3)
    private val memory = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    fun cached(url: String) = memory.get(url)
    suspend fun load(url: String): Bitmap? = loads[url.hashCode() and 63].withLock {
        memory.get(url) ?: fetch(url)
    }
    private suspend fun fetch(url: String): Bitmap? = withContext(Dispatchers.IO) {
        permits.withPermit {
            memory.get(url)?.let { return@withPermit it }
            try {
                val client = AppDns.onlineClient().newBuilder().followRedirects(false).followSslRedirects(false)
                    .connectTimeout(5,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS)
                    .callTimeout(12,TimeUnit.SECONDS).build()
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body ?: return@withPermit null
                    if (!response.isSuccessful || body.contentLength() > MAX_BYTES) return@withPermit null
                    val bytes = body.byteStream().use { input ->
                        val out = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        while (true) {
                            val n = input.read(chunk)
                            if (n < 0) break
                            if (out.size() + n > MAX_BYTES) return@withPermit null
                            out.write(chunk,0,n)
                        }
                        out.toByteArray()
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                    if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return@withPermit null
                    var sample = 1
                    while (bounds.outWidth / sample > 768 || bounds.outHeight / sample > 768) sample *= 2
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply {
                        inSampleSize = sample
                    })?.also { memory.put(url,it) }
                }
            } catch (_: java.io.IOException) { null }
            catch (_: IllegalArgumentException) { null }
        }
    }
}
@Composable
internal fun rememberOnlineThumbnail(page: String): CineArtwork {
    val url = remember(page) { OnlineDiscoveryPolicy.thumbnail(page) }
    val dnsRevision by AppDns.revision.collectAsState()
    var state by remember(url,dnsRevision) {
        val cached = url?.let { OnlineThumbnailCache.cached(it) }
        mutableStateOf(CineArtwork(cached, cached == null && url != null))
    }
    LaunchedEffect(url,dnsRevision) {
        if (url != null && state.bitmap == null) {
            state = CineArtwork(OnlineThumbnailCache.load(url), false)
        }
    }
    return state
}

/** Memory-only lookup for active download cards: no new network traffic. */
internal fun cachedOnlineDownloadThumbnail(page: String): Bitmap? =
    OnlineDiscoveryPolicy.thumbnail(page)?.let { OnlineThumbnailCache.cached(it) }
