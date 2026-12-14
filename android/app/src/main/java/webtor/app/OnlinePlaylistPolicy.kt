package webtor.app

import java.net.URI

/** Metadata-only playlist rules; no extractor/network or Android dependencies. */
internal object OnlinePlaylistPolicy {
    const val MAX_LISTS = 100
    const val MAX_ENTRIES = 500
    const val FAVORITES = "favorites"
    fun name(raw: String): String = raw.trim().take(200).also { require(it.isNotBlank()) }
    fun youtubePlaylist(page: String): String? {
        if (OnlineService.fromPage(page) != OnlineService.YouTube) return null
        val query = runCatching { URI(page.trim()).rawQuery }.getOrNull() ?: return null
        val id = query.split('&').firstOrNull { it.startsWith("list=") }?.substringAfter('=') ?: return null
        return if (id.matches(Regex("[A-Za-z0-9_-]{2,150}"))) "https://www.youtube.com/playlist?list=$id" else null
    }
    fun moved(ids: List<String>, id: String, delta: Int): List<String> {
        val old = ids.indexOf(id)
        if (old < 0 || ids.isEmpty()) return ids
        val target = (old.toLong() + delta).coerceIn(0L, ids.lastIndex.toLong()).toInt()
        if (old == target) return ids
        return ids.toMutableList().apply { add(target, removeAt(old)) }
    }
}
