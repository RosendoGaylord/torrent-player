package webtor.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local, bounded metadata only; no stream URLs or media files. */
internal object OnlineRecentHistory {
    private const val PREF = "online_recent_history"
    @Synchronized fun read(context: Context): List<OnlineResult> {
        return try {
            val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("items", "[]") ?: "[]"
            if (raw.length > 300_000) return emptyList()
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until minOf(array.length(), OnlineDiscoveryPolicy.MAX_HISTORY)) {
                    val x = array.optJSONObject(i) ?: continue
                    val page = x.optString("page")
                    if (OnlineService.fromPage(page) == null) continue
                    add(OnlineResult(page, x.optString("title").take(500), x.optString("uploader").take(250),
                        x.optLong("duration").coerceAtLeast(0L)))
                }
            }
        } catch (_: Exception) { emptyList() }
    }
    @Synchronized fun record(context: Context, item: OnlineResult) {
        try {
            val rows = OnlineDiscoveryPolicy.recent(read(context), item)
            val array = JSONArray()
            rows.forEach { x -> array.put(JSONObject().put("page",x.page).put("title",x.title)
                .put("uploader",x.uploader).put("duration",x.duration)) }
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("items",array.toString()).apply()
        } catch (_: Exception) { /* history must never interrupt playback */ }
    }
}
