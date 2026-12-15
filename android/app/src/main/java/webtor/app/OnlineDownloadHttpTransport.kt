package webtor.app

import java.io.IOException
import java.io.InputStream
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.EventListener
import okhttp3.Call
import okhttp3.Request

/** One transfer owner. Cancellation does not touch playback calls. */
internal class OnlineDownloadHttpTransport(
    private val client: () -> OkHttpClient = { AppDns.onlineClient() },
    private val limitBytes: () -> Long = { 0L },
    private val allowed: () -> Boolean = { true },
) : DownloadTransport {
    // OkHttp Address equality includes the DNS object. Rebuilding AppDns.onlineClient
    // for each block creates distinct wrappers and defeats pooled connection reuse.
    // Aggregate timings only. Never log endpoints, request fields or validator values.
    val received = AtomicLong()
    private val stats = LongArray(9)
    private val protocols = mutableSetOf<String>()
    private val clock = { System.nanoTime() }
    private fun add(index: Int, value: Long = 1) = synchronized(stats) { stats[index] += value }
    private inner class Timings : EventListener() {
        private var dns = 0L
        private var tls = 0L
        override fun dnsStart(call: Call, domainName: String) { dns = clock() }
        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<java.net.InetAddress>) {
            add(0); add(1, clock() - dns)
        }
        override fun secureConnectStart(call: Call) { tls = clock() }
        override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) {
            add(2); add(3, clock() - tls)
        }
        override fun connectionAcquired(call: Call, connection: okhttp3.Connection) {
            add(4)
            synchronized(stats) { protocols.add(connection.protocol().toString()) }
        }
    }
    fun summary() = synchronized(stats) {
        "protocols=$protocols requests=${stats[5]} peakCalls=${stats[6]} acquisitions=${stats[4]} " +
            "dns=${stats[0]} dnsMs=${stats[1]/1000000} tls=${stats[2]} tlsMs=${stats[3]/1000000} " +
            "headersMs=${stats[7]/1000000} bodyReadMs=${stats[8]/1000000} bodyBytes=${received.get()}"
    }

    private var cached: OkHttpClient? = null
    private var revision = -1L
    @Synchronized private fun currentClient(): OkHttpClient {
        val now = AppDns.revision.value
        if (revision == now) cached?.let { return it }
        return client().newBuilder().eventListenerFactory { Timings() }.build().also { cached = it; revision = now }
    }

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
            add(8, clock() - start)
            if (n > 0) received.addAndGet(n.toLong())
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
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .apply {
                if (range != null) {
                    val tag = OnlineDownloadPolicy.storedValidator(etag)
                    if (tag == null && (range.first != 0L || etag != null)) throw IOException("Missing resume validator")
                    header("Range", "bytes=${range.first}-${range.last}")
                    if (tag != null) header("If-Range", tag)
                }
            }.get().build()
        val call = currentClient().newCall(request)
        synchronized(current) {
            if (cancelled.get()) throw DownloadPaused()
            if (current.size >= OnlineDownloadPolicy.MAX_CONNECTIONS) throw IOException("Transfer connection limit")
            current.add(call)
            add(5)
            synchronized(stats) { stats[6] = maxOf(stats[6], current.size.toLong()) }
        }
        if (cancelled.get()) call.cancel()
        try {
            val started = System.nanoTime()
            val response = call.execute()
            val elapsed = System.nanoTime() - started
            add(7, elapsed)
            val responseBody = response.body
            if (responseBody == null) {
                response.close()
                throw IOException("Empty download response")
            }
            return object : DownloadResponse {
                override val representation = response.headers.values("Repr-Digest").singleOrNull()
                    ?.let(OnlineDownloadPolicy::representationHash)
                override val code = response.code
                override val protocol = response.protocol.toString()
                override val headerNanos = elapsed
                // Exclude DNS, TCP and TLS setup from the estimate for a reused socket.
                override val exchangeNanos = ((response.receivedResponseAtMillis - response.sentRequestAtMillis)
                    .coerceIn(0L, elapsed / 1_000_000L)) * 1_000_000L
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
