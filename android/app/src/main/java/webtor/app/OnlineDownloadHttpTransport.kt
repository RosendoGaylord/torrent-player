package webtor.app

import java.io.IOException
import java.io.InputStream
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call
import okhttp3.Request

/** One transfer owner. Cancellation does not touch playback calls. */
internal class OnlineDownloadHttpTransport(
    private val client: () -> OkHttpClient = { AppDns.onlineClient() },
    private val limitBytes: () -> Long = { 0L },
    private val allowed: () -> Boolean = { true },
) : DownloadTransport {
    private val cancelled = AtomicBoolean(false)
    private val current = LinkedHashSet<Call>()

    private fun release(call: Call) { synchronized(current) { current.remove(call) } }

    fun cancel() {
        cancelled.set(true)
        val calls = synchronized(current) { current.toList() }
        calls.forEach { it.cancel() }
    }

    private fun checkActive() {
        if (cancelled.get() || !allowed()) throw DownloadPaused()
    }
    private fun pace(bytes: Int, started: Long) {
        if (bytes <= 0) return
        while (true) {
            checkActive()
            val remaining = OnlineDownloadRate.remainingNanos(bytes, (System.nanoTime() - started).coerceAtLeast(0), limitBytes())
            if (remaining == 0L) return
            try { Thread.sleep(minOf(100L, (remaining + 999999) / 1000000)) }
            catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw DownloadPaused() }
        }
    }
    private fun paced(source: InputStream): InputStream = object : InputStream() {
        override fun read(): Int {
            checkActive()
            val start = System.nanoTime()
            val value = source.read()
            if (value >= 0) pace(1, start)
            checkActive()
            return value
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            checkActive()
            val start = System.nanoTime()
            val n = source.read(b, off, minOf(len, OnlineDownloadPolicy.BUFFER_BYTES))
            pace(n, start)
            checkActive()
            return n
        }
        override fun close() = source.close()
    }

    override fun open(url: String, range: OnlineDownloadPolicy.ByteRange?, etag: String?): DownloadResponse {
        require(isOnlineMediaUrl(url))
        checkActive()
        val request = Request.Builder().url(url)
            .header("User-Agent", ONLINE_USER_AGENT)
            .header("Accept-Encoding", "identity")
            .apply {
                if (range != null) {
                    val tag = OnlineDownloadPolicy.storedValidator(etag)
                    if (tag == null && (range.first != 0L || etag != null)) throw IOException("Missing resume validator")
                    header("Range", "bytes=${range.first}-${range.last}")
                    if (tag != null) header("If-Range", tag)
                }
            }.get().build()
        val call = client().newCall(request)
        synchronized(current) {
            if (cancelled.get()) throw DownloadPaused()
            if (current.size >= OnlineDownloadPolicy.MAX_CONNECTIONS) throw IOException("Transfer connection limit")
            current.add(call)
        }
        if (cancelled.get()) call.cancel()
        try {
            val response = call.execute()
            val responseBody = response.body
            if (responseBody == null) {
                response.close()
                throw IOException("Empty download response")
            }
            return object : DownloadResponse {
                override val code = response.code
                override val resource = response.request.url.toString()
                override val etag = response.header("ETag")
                override val lastModified = response.header("Last-Modified")
                override val date = response.header("Date")
                override val contentRange = response.header("Content-Range")
                override val length = responseBody.contentLength().takeIf { it >= 0 }
                override val encoding = response.header("Content-Encoding")
                override val body: InputStream = paced(responseBody.byteStream())
                override fun close() {
                    try { response.close() }
                    finally { release(call) }
                }
            }
        } catch (e: IOException) {
            release(call)
            if (cancelled.get()) throw DownloadPaused()
            throw e
        } catch (e: RuntimeException) {
            release(call)
            throw e
        }
    }
}
