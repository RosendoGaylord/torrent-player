package webtor.app

import java.net.URI

/** Only fixed YouTube image URLs are generated; extractor-controlled image URLs are ignored. */
internal object OnlineDiscoveryPolicy {
    const val REFRESH_MS = 30 * 60 * 1000L
    const val RETRY_MS = 2 * 60 * 1000L
    const val MAX_ROW = 12
    const val MAX_HISTORY = 30
    fun thumbnail(page: String): String? {
        if (OnlineService.fromPage(page) != OnlineService.YouTube) return null
        val uri = runCatching { URI(page.trim()) }.getOrNull() ?: return null
        val id = when {
            uri.host.equals("youtu.be", true) -> uri.path.trim('/').takeIf { '/' !in it }
            uri.path == "/watch" -> uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.substringAfter('=')
            uri.path.startsWith("/shorts/") -> uri.path.removePrefix("/shorts/")
            else -> null
        }
        return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
    }
    fun row(items: List<OnlineResult>): List<OnlineResult> = items.asSequence()
        .filter { OnlineService.fromPage(it.page) == OnlineService.YouTube && it.title.isNotBlank() }
        .distinctBy { it.page }.take(MAX_ROW).toList()
    fun recent(items: List<OnlineResult>, item: OnlineResult): List<OnlineResult> {
        if (OnlineService.fromPage(item.page) == null || item.title.isBlank()) return items
        return (listOf(item.copy(title = item.title.take(500), uploader = item.uploader.take(250),
            duration = item.duration.coerceAtLeast(0L), thumbnail = null)) + items.filter { it.page != item.page })
            .take(MAX_HISTORY)
    }
}
