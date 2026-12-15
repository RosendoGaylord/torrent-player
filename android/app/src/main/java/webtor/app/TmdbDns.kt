package webtor.app

import android.content.Context
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class TmdbResolver(val label: String, val endpoint: String?) {
    Cloudflare("Cloudflare · DoH", "https://cloudflare-dns.com/dns-query"),
    Google("Google · DoH", "https://dns.google/resolve"),
    System("System DNS", null);
    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: Cloudflare
    }
}

/** Separate resolver and connection pools, scoped to two exact TMDB hosts.
 * No engine/global DNS settings, no TLS override or redirects, no credential in DNS requests. */
internal object TmdbDns {
    private val updates = MutableStateFlow(0L)
    val revision = updates.asStateFlow()
    private fun prefs(context: Context) = context.getSharedPreferences("torrent_search_prefs", Context.MODE_PRIVATE)
    fun mode(context: Context): TmdbResolver = TmdbResolver.parse(prefs(context).getString("tmdb_dns", null))
    fun select(context: Context, mode: TmdbResolver) {
        if (this.mode(context) == mode) return
        prefs(context).edit().putString("tmdb_dns", mode.name).apply()
        updates.value += 1
    }
    fun isHost(host: String): Boolean = host.lowercase(Locale.ROOT) in setOf("api.themoviedb.org", "image.tmdb.org")
    fun allows(url: URL): Boolean = url.protocol == "https" && isHost(url.host) &&
        url.userInfo == null && (url.port == -1 || url.port == 443)
    fun publicAddress(ip: InetAddress): Boolean = !(ip.isAnyLocalAddress || ip.isLoopbackAddress ||
        ip.isLinkLocalAddress || ip.isSiteLocalAddress || ip.isMulticastAddress ||
        (ip.address.size == 16 && (ip.address[0].toInt() and 0xfe) == 0xfc) ||
        (ip.address.size == 4 && (ip.address[0].toInt() and 255) == 100 &&
            (ip.address[1].toInt() and 255) in 64..127))
    // Use platform routing for the resolver itself (including system proxy/VPN).
    private val dohClient by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(4, TimeUnit.SECONDS).build()
    }
    private data class Cached(val addresses: List<InetAddress>, val until: Long)
    private class Resolver(private val mode: TmdbResolver) : Dns {
        private val locks = mapOf("api.themoviedb.org" to Any(), "image.tmdb.org" to Any())
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()
        override fun lookup(hostname: String): List<InetAddress> {
            val host = hostname.lowercase(Locale.ROOT)
            val lock = locks[host] ?: return Dns.SYSTEM.lookup(hostname) // proxy host, if configured
            if (mode.endpoint == null) return Dns.SYSTEM.lookup(hostname).filter(::publicAddress)
                .ifEmpty { throw UnknownHostException("TMDB public address required") }
            synchronized(lock) {
                cache[host]?.takeIf { System.nanoTime() < it.until }?.let { return it.addresses }
                val addresses = mutableListOf<InetAddress>()
                var ttl = 300L
                var lastError: Exception? = null
                for (type in listOf(1, 28)) {
                    try {
                        val url = mode.endpoint!!.toHttpUrl().newBuilder()
                            .addQueryParameter("name", host).addQueryParameter("type", type.toString()).build()
                        dohClient.newCall(Request.Builder().url(url).header("Accept", "application/dns-json").build())
                            .execute().use { response ->
                                if (!response.isSuccessful) throw IOException("DNS response unavailable")
                                val body = response.body ?: throw IOException("Empty DNS response")
                                val source = body.source()
                                source.request(65537L)
                                if (source.buffer.size > 65536L) throw IOException("DNS response too large")
                                val json = JSONObject(source.readUtf8())
                                if (json.optInt("Status", -1) != 0 || json.optBoolean("TC")) throw IOException("DNS lookup failed")
                                val question = json.optJSONArray("Question")?.optJSONObject(0)
                                if (question == null || !question.optString("name").trimEnd('.').equals(host, true) ||
                                    question.optInt("type") != type) throw IOException("DNS question mismatch")
                                val answers = json.optJSONArray("Answer") ?: return@use
                                // Accept only answers reachable through the queried name's CNAME chain.
                                val allowed = mutableSetOf(host)
                                repeat(8) {
                                    for (i in 0 until answers.length()) {
                                        val a = answers.optJSONObject(i) ?: continue
                                        if (a.optInt("type") == 5 && a.optString("name").trimEnd('.').lowercase(Locale.ROOT) in allowed) {
                                            allowed.add(a.optString("data").trimEnd('.').lowercase(Locale.ROOT))
                                            ttl = minOf(ttl, a.optLong("TTL", 0).coerceIn(0, 300))
                                        }
                                    }
                                }
                                for (i in 0 until answers.length()) {
                                    val a = answers.optJSONObject(i) ?: continue
                                    if (a.optInt("type") != type || a.optString("name").trimEnd('.').lowercase(Locale.ROOT) !in allowed) continue
                                    val value = a.optString("data")
                                    val ip = numericAddress(value, type) ?: continue
                                    if (!publicAddress(ip)) continue
                                    addresses.add(ip)
                                    ttl = minOf(ttl, a.optLong("TTL", 0).coerceIn(0, 300))
                                }
                            }
                    } catch (e: Exception) { lastError = e }
                }
                val result = addresses.distinct()
                if (result.isEmpty()) throw UnknownHostException("TMDB resolver unavailable").apply { lastError?.let { initCause(it) } }
                if (ttl > 0) cache[host] = Cached(result, System.nanoTime() + ttl * 1_000_000_000L)
                return result
            }
        }
    }
    internal fun numericAddress(value: String, type: Int): InetAddress? {
        return try {
            if (type == 1) {
                val parts = value.split('.')
                if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || !it.all(Char::isDigit) || (it.toIntOrNull() ?: -1) !in 0..255 }) return null
                InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
            } else if (type == 28 && ':' in value && value.length <= 45 && value.all { it in "0123456789abcdefABCDEF:." }) {
                InetAddress.getByName(value).takeIf { it.address.size == 16 }
            } else null
        } catch (_: Exception) { null }
    }
    private val clients by lazy {
        TmdbResolver.entries.associateWith { mode ->
            OkHttpClient.Builder().dns(Resolver(mode)).followRedirects(false).followSslRedirects(false)
                .connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
                .callTimeout(18, TimeUnit.SECONDS).build()
        }
    }
    fun open(url: URL, mode: TmdbResolver): HttpURLConnection {
        if (!allows(url)) throw IOException("Only TMDB HTTPS hosts are allowed")
        return ScopedGet(url, clients.getValue(mode)).apply { instanceFollowRedirects = false }
    }
}
