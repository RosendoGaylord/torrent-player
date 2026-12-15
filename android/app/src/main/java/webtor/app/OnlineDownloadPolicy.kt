package webtor.app

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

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

    // Accept a single canonical SHA-256 dictionary member. Ambiguous or
    // unsupported values simply cannot authorize cross-URL continuity.
    fun representationHash(header: String): String? {
        if (!Regex("sha-256=:[A-Za-z0-9+/]{43}=:").matches(header)) return null
        val encoded = header.substring(9, header.length - 1)
        val bytes = java.util.Base64.getDecoder().decode(encoded)
        return bytes.takeIf { java.util.Base64.getEncoder().encodeToString(it) == encoded }?.hex()
    }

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

    // RFC 9110 8.8.2.2 / 13.1.5. Use a conservative 60-second clock margin.
    // Only IMF-fixdate is accepted; no weak ETag, ambiguous date or client clock.
    private val httpDate = DateTimeFormatter.ofPattern("EEE, dd MMM uuuu HH:mm:ss 'GMT'", Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)
    private fun dateSeconds(value: String?): Long? {
        if (value == null || value.length != 29) return null
        return try { LocalDateTime.parse(value, httpDate).toEpochSecond(ZoneOffset.UTC) }
        catch (_: java.time.DateTimeException) { null }
    }

    fun responseValidator(etag: String?, lastModified: String?, date: String?): String? {
        if (etag != null) return strongEtag(etag)
        val modified = dateSeconds(lastModified) ?: return null
        val responseTime = dateSeconds(date) ?: return null
        return lastModified?.takeIf { responseTime - modified >= 60L }
    }

    // Persisted tokens come only from responseValidator, or legacy strong ETags.
    // An HTTP date token cannot be mistaken for a quoted entity tag.
    fun storedValidator(value: String?): String? =
        strongEtag(value) ?: value?.takeIf { dateSeconds(it) != null }

    fun validatorKind(value: String?): String = when {
        strongEtag(value) != null -> "etag"
        dateSeconds(value) != null -> "last-modified"
        else -> "none"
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
        val tag = storedValidator(savedEtag) ?: return Decision.RESTART
        if (storedValidator(receivedEtag) != tag) return Decision.RESTART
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
