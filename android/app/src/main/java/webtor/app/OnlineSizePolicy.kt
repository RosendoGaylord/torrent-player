package webtor.app

/** Dialog-only transfer size; not a persisted length or download validator. */
internal data class OnlineTransferSize(val bytes: Long, val estimated: Boolean)

internal object OnlineSizePolicy {
    private const val MAX_TRACK = 32L * 1024 * 1024 * 1024
    fun hint(bytes: Long?): OnlineTransferSize? =
        bytes?.takeIf { it in 1L..MAX_TRACK }?.let { OnlineTransferSize(it, true) }

    fun head(code: Int, lengths: List<String>, encoding: String?, type: String?, range: String?): OnlineTransferSize? {
        if (code != 200 || range != null || (encoding != null && !encoding.equals("identity", true))) return null
        val mime = type?.substringBefore(';')?.trim()?.lowercase()
        if (mime != null && !(mime.startsWith("video/") || mime.startsWith("audio/") ||
                mime == "application/octet-stream" || mime == "binary/octet-stream" ||
                mime == "application/mp4")) return null
        if (lengths.size != 1) return null
        val raw = lengths.single().trim()
        if (raw.isEmpty() || raw.any { it !in '0'..'9' }) return null
        return raw.toLongOrNull()?.takeIf { it in 1L..MAX_TRACK }?.let { OnlineTransferSize(it, false) }
    }

    fun total(parts: List<OnlineTransferSize?>): OnlineTransferSize? {
        if (parts.isEmpty() || parts.any { it == null || it.bytes !in 1L..MAX_TRACK }) return null
        val values = parts.filterNotNull()
        if (values.size > 2) return null
        return OnlineTransferSize(values.sumOf { it.bytes }, values.any { it.estimated })
    }
}
