package webtor.app

import java.io.EOFException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ProtocolException
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Download-only bounded range batches. Only the coordinator writes durable contiguous data. */
internal class OnlineDownloadParallel(private val transport: DownloadTransport) {
    private fun digest(url: String) = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun tryRun(url: String, store: DownloadCheckpointStore, maxBytes: Long,
        active: () -> Boolean, progress: (Long, Long) -> Unit): java.io.File? {
        fun checkActive() { if (!active() || Thread.currentThread().isInterrupted) throw DownloadPaused() }
        checkActive()
        val probe = OnlineDownloadPolicy.ByteRange(0, OnlineDownloadPolicy.BLOCK_BYTES - 1)
        val initial = transport.open(url, probe, null).use { response ->
            if (response.code == 200 || response.code == 416) return null
            if (response.code != 206) throw DownloadHttpFailure(response.code)
            val parsed = OnlineDownloadPolicy.parseRange(response.contentRange) ?: return null
            val tag = OnlineDownloadPolicy.strongEtag(response.etag) ?: return null
            if (parsed.total > maxBytes || !isOnlineMediaUrl(response.resource)) return null
            val expected = OnlineDownloadPolicy.ByteRange(0, minOf(probe.last, parsed.total - 1))
            if (OnlineDownloadPolicy.validateResume(expected, parsed.total, tag, response.code,
                    response.contentRange, response.etag, response.length, response.encoding) != OnlineDownloadPolicy.Decision.ACCEPT) return null
            Pair(DownloadCheckpoint(digest(response.resource), tag, parsed.total, 0, false),
                readExact(response, expected.length.toInt(), active))
        }
        val checkpoint = initial.first
        val total = checkpoint.total
        val pool = Executors.newFixedThreadPool(OnlineDownloadPolicy.MAX_CONNECTIONS)
        try {
            store.reset()
            RandomAccessFile(store.partial, "rw").use { file ->
                var written = 0L
                fun commit(parts: List<ByteArray>) {
                    checkActive()
                    for (part in parts) { file.write(part); written += part.size }
                    file.fd.sync()
                    store.write(checkpoint.copy(bytes = written, complete = written == total))
                    progress(written, total)
                }
                commit(listOf(initial.second))
                while (written < total) {
                    checkActive()
                    val firstBlock = written / OnlineDownloadPolicy.BLOCK_BYTES
                    val ranges = (0 until OnlineDownloadPolicy.MAX_CONNECTIONS).mapNotNull {
                        OnlineDownloadPolicy.block(total, firstBlock + it)
                    }
                    val futures = ranges.map { range -> pool.submit(Callable {
                        checkActive()
                        transport.open(url, range, checkpoint.etag).use { response ->
                            if (response.code != 206) throw DownloadHttpFailure(response.code)
                            if (!isOnlineMediaUrl(response.resource) || digest(response.resource) != checkpoint.resource ||
                                OnlineDownloadPolicy.validateResume(range, total, checkpoint.etag, response.code,
                                    response.contentRange, response.etag, response.length, response.encoding) != OnlineDownloadPolicy.Decision.ACCEPT)
                                throw IOException("Range representation changed")
                            readExact(response, range.length.toInt(), active)
                        }
                    }) }
                    // Drain all workers before returning or retrying, including after a failed block.
                    val parts = ArrayList<ByteArray>()
                    var failure: Throwable? = null
                    for (future in futures) {
                        try { parts.add(future.get()) }
                        catch (e: ExecutionException) {
                            val cause = e.cause ?: e
                            // Do not retry another worker's transient failure if the server refused a range.
                            if (failure == null || cause is DownloadHttpFailure) failure = cause
                        }
                    }
                    failure?.let { throw it }
                    commit(parts)
                }
            }
            return store.partial
        } finally { pool.shutdownNow() }
    }

    private fun readExact(response: DownloadResponse, size: Int, active: () -> Boolean): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            if (!active() || Thread.currentThread().isInterrupted) throw DownloadPaused()
            val n = try { response.body.read(bytes, offset, minOf(OnlineDownloadPolicy.BUFFER_BYTES, size - offset)) }
            catch (e: ProtocolException) { throw EOFException("Interrupted range body").apply { initCause(e) } }
            if (n < 0) throw EOFException("Truncated range")
            if (n == 0) throw IOException("Empty range read")
            offset += n
        }
        if (!active()) throw DownloadPaused()
        if (response.body.read() != -1) throw IOException("Oversized range")
        return bytes
    }
}
