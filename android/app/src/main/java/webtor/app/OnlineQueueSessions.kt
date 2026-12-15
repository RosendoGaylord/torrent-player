package webtor.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One bounded, app-private active queue. Named playlists use separate storage in v150. */
internal object OnlineQueueSessions {
    private const val LIMIT = 1_500_000
    private data class Launch(val id: String, val item: OnlineResult, val tail: List<OnlineResult>, val playlist: Boolean)
    private var pending: Launch? = null
    fun prepare(item: OnlineResult, tail: List<OnlineResult>, playlist: Boolean = false): String {
        val id = UUID.randomUUID().toString()
        pending = Launch(id, item, tail.take(OnlineQueuePolicy.MAX_ENTRIES - 1), playlist)
        return id
    }
    fun consume(id: String?): OnlineQueueController? {
        val launch = pending?.takeIf { it.id == id } ?: return null
        pending = null
        return OnlineQueueController(launch.item, launch.tail, launch.playlist)
    }
    private fun prefs(context: Context) = context.getSharedPreferences("online_active_queue", Context.MODE_PRIVATE)
    data class Saved(val id: String, val queue: OnlineQueueController, val position: Long, val maxHeight: Int)
    fun clear(context: Context) { prefs(context).edit().remove("snapshot").apply() }
    fun save(context: Context, id: String, controller: OnlineQueueController, position: Long, maxHeight: Int): Boolean = try {
        val snapshot = controller.snapshot()
        val s = snapshot.state
        fun entry(e: QueueEntry) = JSONObject().put("id", e.id).put("key", e.mediaKey).put("origin", e.origin.name)
        fun entries(list: List<QueueEntry>) = JSONArray().apply { list.forEach { put(entry(it)) } }
        val json = JSONObject().put("version", 1).put("session", id).put("position", position.coerceAtLeast(0L))
            .put("cap", maxHeight).put("current", entry(s.current)).put("explicit", entries(s.explicit))
            .put("history", entries(s.history)).put("forward", entries(s.forward))
            .put("played", JSONArray(s.played.toList())).put("priority", JSONArray(s.priority))
            .put("visited", JSONArray(s.visited)).put("repeat", s.repeat.name)
            .put("autoplay", s.autoplay).put("ended", s.ended)
        s.shuffleSeed?.let { json.put("shuffle", it) }
        val metadata = JSONArray()
        snapshot.metadata.values.forEach { item ->
            metadata.put(JSONObject().put("page", item.page).put("title", item.title.take(500))
                .put("uploader", item.uploader.take(250)).put("duration", item.duration))
        }
        json.put("items", metadata)
        val encoded = json.toString()
        if (encoded.toByteArray(Charsets.UTF_8).size > LIMIT) false else {
            prefs(context).edit().putString("snapshot", encoded).apply()
            true
        }
    } catch (_: Exception) { false }
    fun load(context: Context, expectedId: String? = null): Saved? {
        return try {
            val raw = prefs(context).getString("snapshot", null) ?: return null
            if (raw.length > LIMIT) return null
            val json = JSONObject(raw)
            if (json.getInt("version") != 1) return null
            val id = json.getString("session")
            if (id.length > 64 || (expectedId != null && id != expectedId)) return null
            fun entry(o: JSONObject) = QueueEntry(o.getString("id"), o.getString("key"), QueueOrigin.valueOf(o.getString("origin")))
            fun entries(key: String): List<QueueEntry> {
                val arr = json.getJSONArray(key)
                require(arr.length() <= OnlineQueuePolicy.MAX_ENTRIES + 1)
                return List(arr.length()) { entry(arr.getJSONObject(it)) }
            }
            fun strings(key: String): List<String> {
                val arr = json.getJSONArray(key)
                require(arr.length() <= OnlineQueuePolicy.MAX_ENTRIES + 1)
                return List(arr.length()) { arr.getString(it) }
            }
            val items = json.getJSONArray("items")
            if (items.length() > OnlineQueuePolicy.MAX_ENTRIES + 1) return null
            val metadata = LinkedHashMap<String, OnlineResult>()
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val page = item.getString("page")
                if (OnlineService.fromPage(page) == null && !isRetiredOnlinePage(page)) return null
                metadata[page] = OnlineResult(page, item.getString("title").take(500), item.getString("uploader").take(250), item.getLong("duration"))
            }
            val state = OnlineQueueState(entry(json.getJSONObject("current")), entries("explicit"),
                strings("played").toSet(), priority = strings("priority"), history = entries("history"),
                visited = strings("visited"), forward = entries("forward"), repeat = QueueRepeat.valueOf(json.getString("repeat")),
                shuffleSeed = if (json.has("shuffle")) json.getLong("shuffle") else null,
                autoplay = json.getBoolean("autoplay"), foreground = false, ended = json.optBoolean("ended"))
            val controller = OnlineQueueController.restore(OnlineQueueSnapshot(state, metadata)) ?: return null
            Saved(id, controller, json.optLong("position").coerceAtLeast(0L), json.optInt("cap", 1080).coerceIn(360, 2160))
        } catch (_: Exception) { null }
    }
}
