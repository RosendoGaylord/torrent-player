package webtor.app

import java.net.URI
import java.util.Locale

/** Stable application-owned boundary. Extractor objects never escape the adapter. */
internal enum class OnlineService(val label: String, val serviceId: Int) {
    YouTube("YouTube", 0), MediaCCC("media.ccc.de", 2);

    companion object {
        fun fromPage(raw: String): OnlineService? {
            if (raw.length > 4096) return null
            val uri = try { URI(raw.trim()) } catch (_: Exception) { return null }
            if (!validOnlineUrl(uri)) return null
            val host = uri.host.lowercase(Locale.ROOT)
            fun under(domain: String) = host == domain || host.endsWith(".$domain")
            return when {
                under("youtube.com") || host == "youtu.be" -> YouTube
                host == "media.ccc.de" -> MediaCCC
                else -> null
            }
        }
    }
}

private fun validOnlineUrl(uri: URI): Boolean =
    uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
        uri.rawUserInfo == null && (uri.port == -1 || uri.port == 443)

/** Read-only compatibility for saved queues created before v165; not a playable provider. */
internal fun isRetiredOnlinePage(raw: String): Boolean {
    if (raw.length > 4096) return false
    val uri = try { URI(raw.trim()) } catch (_: Exception) { return false }
    if (!validOnlineUrl(uri)) return false
    val host = uri.host.lowercase(Locale.ROOT)
    return host == "soundcloud.com" || host.endsWith(".soundcloud.com") ||
        host == "bandcamp.com" || host.endsWith(".bandcamp.com")
}

internal fun isOnlineMediaUrl(raw: String?): Boolean {
    if (raw.isNullOrBlank() || raw.length > 32_768) return false
    return try { validOnlineUrl(URI(raw)) } catch (_: Exception) { false }
}

internal data class OnlineResult(val page: String, val title: String, val uploader: String, val duration: Long, val thumbnail: String? = null)
internal enum class OnlineDelivery { Progressive, Hls, Dash }
internal data class OnlineTrack(val url: String, val delivery: OnlineDelivery, val height: Int = 0,
    val bitrate: Int = 0, val codec: String = "", val segmentedManifest: String? = null)
internal data class OnlineCandidate(val video: OnlineTrack, val audio: OnlineTrack? = null)
internal data class OnlineResolved(
    val title: String, val live: Boolean, val candidates: List<OnlineCandidate>,
    val qualityCandidates: List<OnlineCandidate> = candidates, val audioOnly: Boolean = false,
    val related: List<OnlineResult> = emptyList(), val canonicalPage: String? = null,
    val backgroundAudio: OnlineTrack? = null,
)

/** Manual switching is exact for direct files; manifest tracks are selected by Media3. */
internal fun onlineQualityQueue(result: OnlineResolved, height: Int): List<OnlineCandidate> {
    if (height <= 0 || result.audioOnly) return result.candidates
    val exact = result.qualityCandidates.filter { it.video.height == height }
    return (exact.ifEmpty {
        result.qualityCandidates.filter { it.video.height == 0 && it.video.delivery != OnlineDelivery.Progressive }
    }).take(6)
}

/** Prefer resolution within the user's cap, then compatible AVC/AAC where
 * available; keep a few fallbacks. Do not pair separate manifest periods. */
internal fun onlineCandidates(muxed: List<OnlineTrack>, videoOnly: List<OnlineTrack>,
    audio: List<OnlineTrack>, manifests: List<OnlineTrack>, audioOnly: Boolean,
    live: Boolean, maxHeight: Int, limit: Int = 6): List<OnlineCandidate> {
    fun usable(t: OnlineTrack) = isOnlineMediaUrl(t.url)
    val progressiveAudio = audio.filter { usable(it) && it.delivery == OnlineDelivery.Progressive }
        .sortedWith(compareByDescending<OnlineTrack> { it.codec.startsWith("mp4a", true) }
            .thenByDescending { it.bitrate })
    val manifestChoices = manifests.filter(::usable).distinctBy { it.url }.map { OnlineCandidate(it) }
    if (audioOnly) return (manifestChoices + audio.filter(::usable).sortedByDescending { it.bitrate }
        .map { OnlineCandidate(it) }).distinctBy { it.video.url }.take(6)
    val choices = (muxed.filter(::usable).map { OnlineCandidate(it) } +
        videoOnly.filter { usable(it) && it.delivery == OnlineDelivery.Progressive }.mapNotNull { v ->
            progressiveAudio.firstOrNull()?.let { OnlineCandidate(v, it) }
        }).filter { it.video.height <= maxHeight }
        .sortedWith(compareByDescending<OnlineCandidate> { it.video.height }
            .thenByDescending { it.video.codec.startsWith("avc", true) }
            .thenByDescending { it.audio == null }
            .thenByDescending { it.video.bitrate })
    // Keep at least one lower-resolution candidate rather than filling the
    // retry budget with near-identical representations of the top resolution.
    val primary = choices.distinctBy { it.video.height }
    val alternate = choices.filterNot { it in primary }
    val ordered = if (live) manifestChoices + primary + alternate else primary + manifestChoices + alternate
    return ordered.distinctBy { it.video.url to it.audio?.url }.take(limit.coerceAtLeast(1))
}
