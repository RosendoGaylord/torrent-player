package webtor.app

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

private const val HOST = "search.emberglow.tech"
private const val LIMIT = 500
private val hashPattern = Regex("[0-9a-fA-F]{40}")
private val magnetHash = Regex("""[?&]xt=urn:btih:([a-f0-9]{40}|[a-z2-7]{32})(?:&|$)""", RegexOption.IGNORE_CASE)

private fun JSONObject.field(key: String) = if (isNull(key)) "" else optString(key, "")

private fun resolver(link: String): HttpUrl? = link.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.host == HOST && it.port == 443 && it.username.isEmpty() &&
        it.password.isEmpty() && it.encodedPath.startsWith("/download/") && it.pathSegments.size == 2 &&
        it.pathSegments.last().isNotEmpty()
}

private fun validMagnet(value: String) = value.startsWith("magnet:?") && magnetHash.containsMatchIn(value)

// OkHttp owns the blocking reader. Cancelling collection closes even a stalled SSE socket.
private fun <T> request(url: String, stream: Boolean = false, parse: (ResponseBody, (T) -> Unit) -> Unit): Flow<T> =
    callbackFlow<T> {
        val client = AppDns.onlineClient().newBuilder()
            .followRedirects(false)
            .readTimeout(if (stream) 30L else 20L, TimeUnit.SECONDS)
            .callTimeout(if (stream) 38L else 25L, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder().url(url).header("User-Agent", "TorrentPlayer/1.0")
            .header("Accept", if (stream) "text/event-stream" else "application/json").build()
        val call = client.newCall(req)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close(e) }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) throw IOException("Search HTTP ${it.code}")
                        val body = it.body ?: throw IOException("Empty response")
                        if (stream && body.contentType()?.subtype != "event-stream") throw IOException("Stream unavailable")
                        parse(body) { value -> trySend(value) }
                    }
                    close()
                } catch (e: Exception) {
                    close(e)
                }
            }
        })
        awaitClose { call.cancel() }
    }.conflate()

private class EmberRows {
    private val rows = LinkedHashMap<String, TorrentSearchResult>()
    private val resolved = HashMap<String, String>()

    fun update(type: String, data: JSONObject) {
        if (type == "magnet") {
            val link = data.field("download")
            val magnet = data.field("magnet")
            if (link.isEmpty() || !validMagnet(magnet)) return
            resolved[link] = magnet
            val row = rows.remove(link) ?: return
            put(row.copy(infoHash = magnetHash.find(magnet)!!.groupValues[1].lowercase(), magnet = magnet, download = ""))
            return
        }
        val list = data.getJSONArray("results")
        if (type == "done") rows.clear()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            val link = obj.field("download")
            val magnet = (resolved[link] ?: obj.field("magnet")).takeIf(::validMagnet).orEmpty()
            val hash = magnetHash.find(magnet)?.groupValues?.get(1)
                ?: obj.field("infohash").takeIf { hashPattern.matches(it) && it.any { ch -> ch != '0' } }
            if (hash == null && resolver(link) == null) continue
            put(TorrentSearchResult(
                name = obj.field("title").ifBlank { "Unknown" },
                infoHash = hash?.lowercase() ?: link,
                sizeBytes = obj.optLong("size", 0L),
                seeders = obj.optInt("seeders", 0),
                leechers = obj.optInt("peers", 0),
                tracker = obj.field("tracker"),
                magnet = magnet,
                download = if (hash == null) link else "",
            ))
        }
    }

    private fun put(row: TorrentSearchResult) {
        val old = rows[row.infoHash]
        if (old == null || row.seeders > old.seeders) rows[row.infoHash] = row
    }

    fun snapshot() = rows.values.sortedByDescending { it.seeders }.take(LIMIT)
}

private fun readStream(body: ResponseBody, publish: (List<TorrentSearchResult>) -> Unit) {
    val rows = EmberRows()
    val reader = body.charStream().buffered()
    var event = ""
    val data = StringBuilder()
    var last = 0L
    while (true) {
        val line = reader.readLine() ?: throw IOException("Search stream interrupted")
        when {
            line.startsWith("event:") -> event = line.substringAfter(':').trim()
            line.startsWith("data:") -> data.appendLine(line.substringAfter(':').trimStart())
            line.isEmpty() -> {
                if (event == "error") throw IOException("Search backend unavailable")
                if (data.isNotEmpty() && (event == "indexer" || event == "magnet" || event == "done")) {
                    rows.update(event, JSONObject(data.toString()))
                    val now = System.nanoTime()
                    if (event == "done" || last == 0L || now - last >= 120_000_000L) {
                        val items = rows.snapshot()
                        if (items.isNotEmpty() || event == "done") {
                            publish(items)
                            last = now
                        }
                    }
                    if (event == "done") return
                }
                event = ""
                data.setLength(0)
            }
        }
    }
}

internal fun torrentResults(query: String, pirateBay: Boolean): Flow<List<TorrentSearchResult>> {
    val encoded = URLEncoder.encode(query, "UTF-8")
    if (pirateBay) return request("https://apibay.org/q.php?q=$encoded") { body, send ->
        send(parseApiBay(JSONArray(body.string())))
    }
    val base = "https://$HOST/search"
    val params = "?q=$encoded&limit=$LIMIT"
    return request("$base/stream$params&timeout=20", true, ::readStream).catch {
        if (it !is Exception || it is kotlinx.coroutines.CancellationException) throw it
        emitAll(request<List<TorrentSearchResult>>("$base$params") { body, send ->
            val rows = EmberRows()
            rows.update("done", JSONObject(body.string()))
            send(rows.snapshot())
        })
    }
}

internal suspend fun resolveSearchMagnet(item: TorrentSearchResult): String {
    if (item.download.isEmpty()) return item.toMagnet()
    val url = resolver(item.download)?.newBuilder()?.setQueryParameter("format", "json")?.build()
        ?: throw IOException("Invalid download link")
    return request<String>(url.toString()) { body, send ->
        val magnet = JSONObject(body.string()).field("magnet")
        if (!validMagnet(magnet)) throw IOException("Magnet unavailable")
        send(magnet)
    }.first()
}

private fun parseApiBay(arr: JSONArray): List<TorrentSearchResult> =
     buildList<TorrentSearchResult> {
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
