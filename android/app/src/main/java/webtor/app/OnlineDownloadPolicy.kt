package webtor.app

/** Download-only policy. Never changes streaming buffers or player sources. */
internal object OnlineDownloadPolicy {
    const val BLOCK_BYTES = 512L * 1024
    const val MAX_CONNECTIONS = 3
    const val BUFFER_BYTES = 64 * 1024

    data class ByteRange(val first: Long, val last: Long) {
        init { require(first >= 0 && last >= first && last < Long.MAX_VALUE) }
        val length: Long get() = last - first + 1
    }
    data class RangeResponse(val range: ByteRange, val total: Long)
    enum class Decision { ACCEPT, RESTART, REJECT }

    private val contentRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)

    fun parseRange(header: String?): RangeResponse? {
        val match = contentRange.matchEntire(header?.trim().orEmpty()) ?: return null
        val first = match.groupValues[1].toLongOrNull() ?: return null
        val last = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (first < 0 || last < first || total <= last) return null
        return RangeResponse(ByteRange(first, last), total)
    }

    fun strongEtag(value: String?): String? = value?.trim()?.takeIf {
        it.length >= 2 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.length - 1).all { c -> c.code == 0x21 || c.code in 0x23..0x7e || c.code in 0x80..0xff }
    }

    /** Only reuse bytes when the server proves the same representation and exact range.
     * A missing/weak validator permits a fresh sequential download, not unsafe resume.
     * Callers must also count actual bytes and commit checkpoints after durable writes. */
    fun validateResume(request: ByteRange, total: Long, savedEtag: String?, code: Int,
        receivedRange: String?, receivedEtag: String?, receivedLength: Long?, encoding: String?): Decision {
        if (total <= request.last) return Decision.REJECT
        if (code == 200 || code == 412 || code == 416) return Decision.RESTART
        if (code != 206) return Decision.REJECT
        if (!encoding.isNullOrBlank() && !encoding.equals("identity", true)) return Decision.REJECT
        val tag = strongEtag(savedEtag) ?: return Decision.RESTART
        if (strongEtag(receivedEtag) != tag) return Decision.RESTART
        val parsed = parseRange(receivedRange) ?: return Decision.REJECT
        if (parsed.total != total) return Decision.RESTART
        if (parsed.range != request || (receivedLength != null && receivedLength != request.length)) return Decision.REJECT
        return Decision.ACCEPT
    }

    fun block(total: Long, index: Long): ByteRange? {
        if (total <= 0 || index < 0 || index > (total - 1) / BLOCK_BYTES) return null
        val start = index * BLOCK_BYTES
        return ByteRange(start, start + minOf(BLOCK_BYTES, total - start) - 1)
    }
}
