package webtor.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import webtor.core.EngineClient
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

enum class DnsScope {
    Trackers, EntireApp;
    companion object {
        fun parse(saved: String?): DnsScope = entries.firstOrNull { it.name == saved } ?: Trackers
    }
    fun customHttp(mode: TrackerDnsMode): Boolean = this == EntireApp && mode != TrackerDnsMode.System
}

/** Shares the Rust DNS resolver via in-process JNI. Only IP bytes cross the bridge.
 * TLS/SNI/hostname verification remain OkHttp defaults, never connect by IP URL.
 * Tracker-only and System DNS use the original platform HTTP implementation. */
internal object AppDns {
    private data class Config(
        val signature: String = "system", val customClient: OkHttpClient? = null,
        val pending: Boolean = false
    )
    @Volatile private var config = Config()
    private val updates = MutableStateFlow(0L)
    val revision = updates.asStateFlow()

    @Synchronized
    fun configure(engine: EngineClient, mode: TrackerDnsMode, custom: String, scope: DnsScope, ready: Boolean) {
        val useCustom = scope.customHttp(mode)
        val sig = if (useCustom) "${mode.id}:${custom.hashCode()}" else "system"
        val pending = useCustom && !ready
        val previous = config
        if (previous.signature == sig && previous.pending == pending &&
            (previous.customClient != null) == (useCustom && ready)) return
        val client = if (useCustom && ready) OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    try {
                        return engine.resolveDns(hostname).map { InetAddress.getByAddress(hostname, it) }
                            .ifEmpty { throw UnknownHostException(hostname) }
                    } catch (e: Exception) {
                        throw UnknownHostException("Configured DNS could not resolve hostname").apply { initCause(e) }
                    }
                }
            })
            .followSslRedirects(false)
            .build() else null
        config = Config(sig, client, pending)
        online = null
        previous.customClient?.connectionPool?.evictAll()
        updates.value += 1
    }

    fun cacheSignature(): String = config.signature

    private val onlineSystemClient by lazy { OkHttpClient.Builder().build() }

    /** Online extraction and media use HTTPS with normal certificate validation.
     * A pending custom resolver fails closed, like the existing GET adapter. */
    @Volatile private var online: Pair<Config, OkHttpClient>? = null

    fun onlineClient(): OkHttpClient {
        val current = config
        return online?.takeIf { it.first === current }?.second ?: buildOnlineClient()
    }

    @Synchronized
    private fun buildOnlineClient(): OkHttpClient {
        online?.takeIf { it.first === config }?.let { return it.second }
        val current = config
        if (current.pending) throw IOException("Custom DNS is waiting for the engine")
        val parent = current.customClient ?: onlineSystemClient
        return parent.newBuilder()
            .followSslRedirects(false)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return parent.dns.lookup(hostname).filterNot {
                        it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress ||
                            it.isSiteLocalAddress || it.isMulticastAddress ||
                            (it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc)
                    }.ifEmpty { throw UnknownHostException("Public online media address required") }
                }
            })
            .addInterceptor { chain ->
                if (!chain.request().url.isHttps) throw IOException("HTTPS required for online media")
                chain.proceed(chain.request())
            }
            .addNetworkInterceptor { chain ->
                if (!chain.request().url.isHttps) throw IOException("HTTPS required for online media")
                chain.proceed(chain.request())
            }
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build().also { online = current to it }
    }

    fun open(url: URL): HttpURLConnection {
        val current = config
        if (current.pending) throw IOException("Custom DNS is waiting for the engine")
        val client = current.customClient ?: return url.openConnection() as HttpURLConnection
        return ScopedGet(url, client)
    }
}

/** Small GET-only compatibility adapter for the existing bounded readers.
 * Redirects and timeouts remain caller-controlled. No auth headers are added
 * or logged. OkHttp strips Authorization on cross-origin redirects. */
internal class ScopedGet(url: URL, private val client: OkHttpClient) : HttpURLConnection(url) {
    private val headers = linkedMapOf<String, String>()
    private var response: Response? = null
    private var closed = false

    override fun setRequestProperty(key: String, value: String) {
        check(!connected)
        val previous = headers.keys.firstOrNull { it.equals(key, true) }
        if (previous != null) headers.remove(previous)
        headers[key] = value
    }
    override fun connect() {
        if (response != null) return
        if (closed) throw IOException("Connection closed")
        if (url.protocol != "https") throw IOException("HTTPS required")
        if (requestMethod != "GET") throw IOException("Only GET is supported")
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.get().build()
        val callClient = client.newBuilder()
            .connectTimeout(connectTimeout.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readTimeout.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(instanceFollowRedirects)
            .followSslRedirects(false)
            .build()
        val result = callClient.newCall(request).execute()
        response = result
        connected = true
    }
    private fun result(): Response { connect(); return response ?: throw IOException("No HTTP response") }
    override fun getResponseCode(): Int = result().code
    override fun getInputStream(): InputStream = result().body?.byteStream() ?: throw IOException("Empty HTTP response")
    override fun getHeaderField(name: String?): String? = if (name == null) null else result().header(name)
    override fun getContentLengthLong(): Long = result().body?.contentLength() ?: -1L
    override fun getContentLength(): Int = contentLengthLong.let { if (it in 0..Int.MAX_VALUE.toLong()) it.toInt() else -1 }
    override fun getContentType(): String? = getHeaderField("Content-Type")
    override fun disconnect() {
        closed = true
        response?.close()
        response = null
        connected = false
    }
    override fun usingProxy(): Boolean = false
}
