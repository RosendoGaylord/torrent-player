package webtor.app

internal enum class DownloadFormat(val extension: String) {
    MP4("mp4"), WEBM("webm"), M4A("m4a"), WEBM_AUDIO("webm"), MP3("mp3"), OGG("ogg"), OPUS("opus")
}
internal enum class DownloadTrackKind { MUXED, VIDEO, AUDIO }

/** Stable metadata, not an expiring media URL. */
internal data class DownloadTrackKey(
    val id: String, val kind: DownloadTrackKind, val format: DownloadFormat,
    val codec: String, val height: Int = 0, val fps: Int = 0,
    val bitrate: Int = 0, val audioId: String = "", val language: String = "", val audioType: String = "",
)
internal class DownloadTrack(val key: DownloadTrackKey, val url: String, val lengthHint: Long? = null)
internal data class DownloadChoice(val primary: DownloadTrackKey, val secondary: DownloadTrackKey? = null)
internal class OnlineDownloadCatalog(val page: String, val title: String, tracks: List<DownloadTrack>) {
    // Never resolve an ambiguous representation by picking the first result.
    private val unique = tracks.filter { isOnlineMediaUrl(it.url) }
        .groupBy { it.key }.mapNotNull { (key, variants) ->
            variants.first().takeIf { variants.all { v -> v.url == it.url } }?.let { key to it }
        }.toMap()
    val audio: List<DownloadTrackKey> = unique.keys.filter { it.kind == DownloadTrackKind.AUDIO }
        .sortedByDescending { it.bitrate }
    val video: List<DownloadTrackKey> = unique.keys.filter {
        it.kind != DownloadTrackKind.AUDIO && (it.kind == DownloadTrackKind.MUXED || compatibleAudio(it).isNotEmpty())
    }.sortedWith(compareByDescending<DownloadTrackKey> { it.height }.thenByDescending { it.fps })

    fun compatibleAudio(video: DownloadTrackKey): List<DownloadTrackKey> = if (video.kind != DownloadTrackKind.VIDEO) emptyList() else
        audio.filter { (video.format == DownloadFormat.MP4 && it.format == DownloadFormat.M4A) ||
            (video.format == DownloadFormat.WEBM && it.format == DownloadFormat.WEBM_AUDIO) }

    // Dialog-only lookup uses the same unambiguous representation as download resolution.
    fun trackForSize(key: DownloadTrackKey): DownloadTrack? = unique[key]

    fun resolve(choice: DownloadChoice): List<DownloadTrack>? {
        val primary = unique[choice.primary] ?: return null
        if (primary.key.kind != DownloadTrackKind.VIDEO)
            return if (choice.secondary == null) listOf(primary) else null
        val secondary = choice.secondary?.let(unique::get) ?: return null
        return if (secondary.key in compatibleAudio(primary.key)) listOf(primary, secondary) else null
    }
}
