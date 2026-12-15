package webtor.app

import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.EOFException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** One owner per app-private track directory. No signed URLs stored on disk. */
internal data class DownloadCheckpoint(val resource: String, val etag: String?, val total: Long,
    val bytes: Long, val complete: Boolean, val blocks: List<Int> = emptyList()) {
    // etag is the legacy field name for a validated If-Range token (ETag or HTTP date).
    // bytes is the verified contiguous prefix; blocks are durable non-contiguous full blocks.
    val savedBytes: Long get() = bytes + blocks.sumOf { index ->
        minOf(OnlineDownloadPolicy.BLOCK_BYTES, total - index.toLong() * OnlineDownloadPolicy.BLOCK_BYTES)
    }
}
internal class DownloadCheckpointStore(private val directory: File) {
    val partial = File(directory, "track.part")
    private val state = File(directory, "checkpoint")
    private val next = File(directory, "checkpoint.tmp")
    init { require(directory.isDirectory || directory.mkdirs()) }
    fun read(): DownloadCheckpoint? = try {
        DataInputStream(FileInputStream(state)).use { input ->
            val version = input.readInt()
            if (version !in 1..3) throw IOException("Unknown checkpoint")
            val key = input.readUTF()
            val etag = input.readUTF().ifEmpty { null }
            val total = input.readLong()
            val bytes = input.readLong()
            val done = input.readBoolean()
            val blocks = if (version >= 2) {
                val count = input.readInt()
                if (count !in 0..65536) throw IOException("Invalid block count")
                List(count) { input.readInt() }
            } else emptyList()
            DownloadCheckpoint(key, etag, total, bytes, done, blocks).takeIf {
                key.matches(Regex("[0-9a-f]{64}")) && (etag == null || (if (version == 3) OnlineDownloadPolicy.storedValidator(etag) else OnlineDownloadPolicy.strongEtag(etag)) == etag) &&
                    total >= -1 && bytes >= 0 && (total == -1L || bytes <= total) &&
                    (!done || total == bytes) && input.read() == -1 && partial.isFile && partial.length() >= bytes &&
                    validBlocks(it, partial.length())
            }
        }
    } catch (_: IOException) { null }
    private fun validBlocks(value: DownloadCheckpoint, fileLength: Long): Boolean {
        if (value.blocks.isEmpty()) return true
        if (value.complete || value.etag == null || value.total !in 1L..(32L * 1024 * 1024 * 1024) ||
            value.bytes >= value.total || value.blocks.size > 65536) return false
        var previous = -1
        for (index in value.blocks) {
            if (index <= previous || index < 0) return false
            val range = OnlineDownloadPolicy.block(value.total, index.toLong()) ?: return false
            if (range.first <= value.bytes || range.last >= fileLength) return false
            previous = index
        }
        return value.savedBytes <= value.total
    }
    fun write(value: DownloadCheckpoint) {
        require(validBlocks(value, partial.length()))
        FileOutputStream(next).use { file ->
            val out = DataOutputStream(file)
            val version = if (OnlineDownloadPolicy.validatorKind(value.etag) == "last-modified") 3 else if (value.blocks.isEmpty()) 1 else 2
            out.writeInt(version); out.writeUTF(value.resource); out.writeUTF(value.etag.orEmpty())
            out.writeLong(value.total); out.writeLong(value.bytes); out.writeBoolean(value.complete)
            if (version >= 2) {
                out.writeInt(value.blocks.size)
                value.blocks.forEach { out.writeInt(it) }
            }
            out.flush(); file.fd.sync()
        }
        Files.move(next.toPath(), state.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
    fun reset() {
        // Invalidate the checkpoint before removing or truncating bytes.
        Files.deleteIfExists(state.toPath())
        Files.deleteIfExists(next.toPath())
        RandomAccessFile(partial, "rw").use { it.setLength(0); it.fd.sync() }
    }
}

internal interface DownloadResponse : Closeable {
    val code: Int
    val resource: String // exact final HTTPS URL, memory only
    val etag: String?
    val lastModified: String? get() = null
    val date: String? get() = null
    val validator: String? get() = OnlineDownloadPolicy.responseValidator(etag, lastModified, date)
    val contentRange: String?
    val length: Long?
    val encoding: String?
    val body: InputStream
}
internal fun interface DownloadTransport {
    fun open(url: String, range: OnlineDownloadPolicy.ByteRange?, etag: String?): DownloadResponse
}
internal class DownloadHttpFailure(val status: Int) : IOException("Download HTTP $status")
internal class DownloadPaused : IOException("Download paused")

/** A bounded sequential worker. Higher-level scheduling and cancellation of blocked calls are separate. */
internal class OnlineDownloadTransfer(private val transport: DownloadTransport,
    private val parallel: Boolean = false, private val diagnostic: (String) -> Unit = {}) {
    private fun digest(url: String) = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun run(url: String, store: DownloadCheckpointStore, maxBytes: Long,
        active: () -> Boolean = { true }, progress: (Long, Long) -> Unit = { _, _ -> }): File {
        require(isOnlineMediaUrl(url) && maxBytes > 0)
        var attempt = 0
        while (true) {
            try { return runOnce(url, store, maxBytes, active, progress) }
            catch (e: IOException) {
                if (!active()) throw DownloadPaused()
                if (!transient(e) || attempt >= 2) throw e
                attempt++
                diagnostic("retry=$attempt category=" + e.javaClass.simpleName)
                // Bounded retry for transport interruption only, never HTTP refusal or TLS failure.
                repeat(attempt * 5) {
                    if (!active()) throw DownloadPaused()
                    try { Thread.sleep(100) }
                    catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw DownloadPaused() }
                }
            }
        }
    }

    private fun transient(e: IOException) = e is SocketTimeoutException || e is SocketException || e is EOFException

    private fun runOnce(url: String, store: DownloadCheckpointStore, maxBytes: Long,
        active: () -> Boolean, progress: (Long, Long) -> Unit): File {
        fun checkActive() { if (!active()) throw DownloadPaused() }
        checkActive()
        val saved = store.read()
        diagnostic("checkpoint bytes=" + (saved?.savedBytes ?: 0L) + " total=" + (saved?.total ?: -1L) +
            " validator=" + OnlineDownloadPolicy.validatorKind(saved?.etag) + " parallel=" + parallel)
        // A completed private track belongs to its job's immutable selected identity.
        if (saved?.complete == true && saved.bytes in 1..maxBytes && store.partial.length() == saved.bytes) return store.partial
        if (parallel && saved != null && saved.savedBytes > 0 && !saved.complete &&
            saved.total <= maxBytes && saved.etag != null) {
            diagnostic("mode=verified-block-resume")
            OnlineDownloadParallel(transport, diagnostic).tryRun(url, store, maxBytes, active, progress, saved)?.let { return it }
            // Changed or unavailable representation: do not reuse sparse blocks.
        }
        if (saved != null && saved.bytes > 0 && saved.bytes < saved.total && saved.total <= maxBytes && saved.etag != null) {
            val range = OnlineDownloadPolicy.ByteRange(saved.bytes, saved.total - 1)
            transport.open(url, range, saved.etag).use { response ->
                val decision = OnlineDownloadPolicy.validateResume(range, saved.total, saved.etag, response.code,
                    response.contentRange, response.validator, response.length, response.encoding)
                val sameResource = isOnlineMediaUrl(response.resource) && digest(response.resource) == saved.resource
                diagnostic("resume response=" + response.code + " decision=" + decision + " sameResource=" + sameResource +
                    " validator=" + OnlineDownloadPolicy.validatorKind(response.validator))
                if (decision == OnlineDownloadPolicy.Decision.ACCEPT && sameResource) {
                    diagnostic("mode=verified-resume")
                    val prefixOnly = saved.copy(blocks = emptyList())
                    // Invalidate sparse metadata before truncation, including on process death.
                    if (saved.blocks.isNotEmpty()) store.write(prefixOnly)
                    return copy(response, store, prefixOnly, maxBytes, active, progress)
                }
                if (decision == OnlineDownloadPolicy.Decision.REJECT) throw DownloadHttpFailure(response.code)
                // A changed resource or a non-resumable response must never be appended.
            }
        }
        checkActive()
        if (parallel && (saved == null || saved.savedBytes == 0L || saved.etag == null)) {
            diagnostic("mode=range-probe")
            OnlineDownloadParallel(transport, diagnostic).tryRun(url, store, maxBytes, active, progress)?.let {
                diagnostic("mode=verified-newpipe-workers completed")
                return it
            }
            diagnostic("mode=range-probe fallback")
        }
        checkActive()
        diagnostic("mode=sequential")
        transport.open(url, null, null).use { response ->
            if (response.code != 200) throw DownloadHttpFailure(response.code)
            if (!isOnlineMediaUrl(response.resource) || (!response.encoding.isNullOrBlank() && !response.encoding.equals("identity", true)))
                throw IOException("Unexpected download representation")
            val total = response.length ?: -1L
            if (total == 0L || total < -1 || total > maxBytes) throw IOException("Invalid or excessive file size")
            if (saved != null && saved.savedBytes > 0L) diagnostic("restart bytes=" + saved.savedBytes +
                " reason=" + if (saved.etag == null) "no-strong-validator" else "representation-not-verified")
            diagnostic("full response=" + response.code + " validator=" + OnlineDownloadPolicy.validatorKind(response.validator) + " total=" + total)
            store.reset()
            val initial = DownloadCheckpoint(digest(response.resource), response.validator, total, 0, false)
            store.write(initial)
            progress(0, total)
            return copy(response, store, initial, maxBytes, active, progress)
        }
    }

    private fun copy(response: DownloadResponse, store: DownloadCheckpointStore, initial: DownloadCheckpoint,
        maxBytes: Long, active: () -> Boolean, progress: (Long, Long) -> Unit): File {
        RandomAccessFile(store.partial, "rw").use { file ->
            file.setLength(initial.bytes); file.seek(initial.bytes)
            var written = initial.bytes
            progress(written, initial.total)
            var committed = written
            var lastCheckpoint = System.nanoTime()
            var readNanos = 0L
            var writeNanos = 0L
            var checkpointNanos = 0L
            val buffer = ByteArray(OnlineDownloadPolicy.BUFFER_BYTES)
            fun checkpoint() {
                val t = System.nanoTime()
                file.fd.sync()
                store.write(initial.copy(bytes = written))
                checkpointNanos += System.nanoTime() - t
                committed = written
                lastCheckpoint = System.nanoTime()
            }
            try {
                while (true) {
                    if (!active()) throw DownloadPaused()
                    val readStart = System.nanoTime()
                    val n = try { response.body.read(buffer) }
                    catch (e: ProtocolException) { throw EOFException("Interrupted response body").apply { initCause(e) } }
                    finally { readNanos += System.nanoTime() - readStart }
                    if (n == -1) break
                    if (n == 0) throw IOException("Empty read")
                    if (n.toLong() > maxBytes - written || (initial.total >= 0 && n.toLong() > initial.total - written))
                        throw IOException("Response exceeds expected size")
                    val writeStart = System.nanoTime()
                    file.write(buffer, 0, n); written += n
                    writeNanos += System.nanoTime() - writeStart
                    // Bound crash rollback without forcing an fsync on every 512 KiB at high rates.
                    if (written - committed >= 4L * 1024 * 1024 ||
                        System.nanoTime() - lastCheckpoint >= 2_000_000_000L) checkpoint()
                    progress(written, initial.total)
                }
                if (!active()) throw DownloadPaused()
                if (written == 0L || (initial.total >= 0 && written != initial.total)) throw EOFException("Incomplete download")
                val t = System.nanoTime()
                file.fd.sync()
                store.write(initial.copy(total = written, bytes = written, complete = true))
                checkpointNanos += System.nanoTime() - t
            } catch (e: IOException) {
                if ((e is DownloadPaused || transient(e) || !active()) && written > committed &&
                    (initial.total < 0 || written < initial.total)) checkpoint()
                throw e
            } finally {
                diagnostic("bytes=" + (written - initial.bytes) + " readMs=" + readNanos / 1_000_000 +
                    " writeMs=" + writeNanos / 1_000_000 + " checkpointMs=" + checkpointNanos / 1_000_000)
            }
        }
        return store.partial
    }
}
