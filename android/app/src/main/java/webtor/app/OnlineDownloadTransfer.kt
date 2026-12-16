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
    val bytes: Long, val complete: Boolean, val blocks: List<Int> = emptyList(), val representation: String? = null) {
    // etag is the legacy field name for a validated If-Range token (ETag or HTTP date).
    // bytes is the verified contiguous prefix; blocks are durable non-contiguous full blocks.
    val savedBytes: Long get() = bytes + blocks.sumOf { index ->
        minOf(OnlineDownloadPolicy.BLOCK_BYTES, total - index.toLong() * OnlineDownloadPolicy.BLOCK_BYTES)
    }
}
// Chain complete blocks so periodic checkpoints never rehash the full prefix.
// Only the transfer owner verifies data. Library metadata reads stay constant I/O.
private class TrackProof {
    private var prefix = 0L
    private var chain = ByteArray(32)
    private val sparse = HashMap<Int, ByteArray>()
    private val buffer by lazy { ByteArray(OnlineDownloadPolicy.BUFFER_BYTES) }

    fun calculate(file: File, cp: DownloadCheckpoint, active: () -> Boolean): ByteArray {
        val size = OnlineDownloadPolicy.BLOCK_BYTES
        val hash = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { input ->
            fun block(offset: Long, length: Long): ByteArray {
                input.seek(offset)
                var left = length
                while (left > 0) {
                    if (!active()) throw DownloadPaused()
                    val n = minOf(left, buffer.size.toLong()).toInt()
                    input.readFully(buffer, 0, n)
                    hash.update(buffer, 0, n)
                    left -= n
                }
                return hash.digest()
            }
            while (prefix + size <= cp.bytes) {
                val next = sparse.remove((prefix / size).toInt()) ?: block(prefix, size)
                hash.update(chain)
                chain = hash.digest(next)
                prefix += size
            }
            val result = MessageDigest.getInstance("SHA-256")
            result.update(chain)
            result.update(block(prefix, cp.bytes - prefix))
            for (index in cp.blocks) {
                val pos = index * size
                result.update(sparse.getOrPut(index) { block(pos, minOf(size, cp.total - pos)) })
            }
            return result.digest()
        }
    }
}

internal class DownloadCheckpointStore(private val directory: File, private var alternate: Boolean = false) {
    private var proof = TrackProof()
    private var expected: ByteArray? = null
    val partial get() = File(directory, if (alternate) "track.alt" else "track.part")
    private val state = File(directory, "checkpoint")
    private val next = File(directory, "checkpoint.tmp")
    init { require(directory.isDirectory || directory.mkdirs()) }
    fun read(): DownloadCheckpoint? = try {
        DataInputStream(FileInputStream(state)).use { input ->
            val version = input.readInt()
            if (version !in 1..4) throw IOException("Unknown checkpoint")
            alternate = version >= 4 && input.readBoolean()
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
            val representation = if (version >= 4) input.readUTF().ifEmpty { null } else null
            expected = if (version >= 4) ByteArray(32).also { input.readFully(it) } else null
            DownloadCheckpoint(key, etag, total, bytes, done, blocks, representation).takeIf {
                (representation == null || representation.matches(Regex("[0-9a-f]{64}"))) &&
                    key.matches(Regex("[0-9a-f]{64}")) && (etag == null || (if (version >= 3) OnlineDownloadPolicy.storedValidator(etag) else OnlineDownloadPolicy.strongEtag(etag)) == etag) &&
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
    private fun fingerprint(value: DownloadCheckpoint, active: () -> Boolean): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("${value.resource}:${value.representation}:${value.total}:${value.bytes}:${value.complete}:${value.blocks}:${value.etag.orEmpty()}"
            .toByteArray(Charsets.UTF_8))
        return digest.digest(proof.calculate(partial, value, active))
    }

    fun verified(active: () -> Boolean): DownloadCheckpoint? {
        proof = TrackProof()
        val saved = read() ?: return null
        val recorded = expected ?: return saved // legacy v1–v3
        if (!recorded.contentEquals(fingerprint(saved, active))) {
            proof = TrackProof()
            return null
        }
        return saved
    }

    fun write(value: DownloadCheckpoint) {
        require(validBlocks(value, partial.length()))
        FileOutputStream(next).use { file ->
            val out = DataOutputStream(file)
            out.writeInt(4)
            out.writeBoolean(alternate)
            out.writeUTF(value.resource); out.writeUTF(value.etag.orEmpty())
            out.writeLong(value.total); out.writeLong(value.bytes); out.writeBoolean(value.complete)
            out.writeInt(value.blocks.size)
            value.blocks.forEach { out.writeInt(it) }
            out.writeUTF(value.representation.orEmpty())
            out.write(fingerprint(value) { true })
            out.flush(); file.fd.sync()
        }
        Files.move(next.toPath(), state.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
    fun replacement() = DownloadCheckpointStore(File(directory, "replacement"))

    fun adopt(other: DownloadCheckpointStore, old: DownloadCheckpoint) {
        val value = other.read() ?: return
        if (!value.complete && (value.etag == null || value.total <= 0 || value.savedBytes <= old.savedBytes)) {
            other.reset()
            return
        }
        // The old state points to the old file until the atomic metadata swap.
        val previous = partial
        val destination = DownloadCheckpointStore(directory, !alternate)
        Files.move(other.partial.toPath(), destination.partial.toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        destination.proof = other.proof
        destination.write(value)
        alternate = destination.alternate
        proof = destination.proof
        previous.delete()
        other.state.delete()
    }

    fun reset() {
        proof = TrackProof()
        // Invalidate the checkpoint before removing or truncating bytes.
        Files.deleteIfExists(state.toPath())
        Files.deleteIfExists(next.toPath())
        RandomAccessFile(partial, "rw").use { it.setLength(0); it.fd.sync() }
    }
}

internal interface DownloadResponse : Closeable {
    // RFC 9530 Repr-Digest is over the entire representation, unlike Content-Digest.
    val representation: String? get() = null
    val protocol: String get() = "unknown"
    val headerNanos: Long get() = 0L
    val exchangeNanos: Long get() = 0L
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
internal fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }

internal fun DownloadCheckpoint.matchesResource(resourceHash: String, response: DownloadResponse): Boolean {
    if (!isOnlineMediaUrl(response.resource)) return false
    if (representation != null && response.representation != null && representation != response.representation) return false
    // Identical tags on unrelated URLs are insufficient. A renewed URL needs
    // the same whole-representation digest AND all ordinary If-Range checks.
    return resource == resourceHash || (representation != null && representation == response.representation)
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
        // One retry budget per track, shared by all workers and outer recovery.
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        fun recover(e: IOException, block: Boolean): Boolean {
            if (!active()) throw DownloadPaused()
            if (!transient(e)) return false
            val attempt = attempts.incrementAndGet()
            if (attempt > 2) return false
            diagnostic("retry=$attempt block=$block category=" + e.javaClass.simpleName)
            repeat(attempt * 5) {
                if (!active()) throw DownloadPaused()
                try { Thread.sleep(100) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw DownloadPaused() }
            }
            return true
        }
        while (true) {
            try {
                val result = runOnce(url, store, maxBytes, active, progress, attempts.get()) { recover(it, true) }
                verifyRepresentation(store, result, active)
                return result
            }
            catch (e: IOException) {
                if (!recover(e, false)) throw e
            }
        }
    }

    private fun verifyRepresentation(store: DownloadCheckpointStore, result: File, active: () -> Boolean) {
        val expected = store.read()?.representation ?: return
        val hash = MessageDigest.getInstance("SHA-256")
        result.inputStream().use { input ->
            val buf = ByteArray(OnlineDownloadPolicy.BUFFER_BYTES)
            while (true) {
                if (!active()) throw DownloadPaused()
                val n = input.read(buf)
                if (n < 0) break
                hash.update(buf, 0, n)
            }
        }
        if (hash.digest().hex() != expected) {
            store.reset()
            throw IOException("Representation digest mismatch")
        }
    }

    private fun transient(e: IOException) = e is SocketTimeoutException || e is SocketException ||
        e is EOFException || e is java.net.UnknownHostException

    private fun runOnce(url: String, store: DownloadCheckpointStore, maxBytes: Long,
        active: () -> Boolean, progress: (Long, Long) -> Unit, retries: Int,
        retryBlock: (IOException) -> Boolean): File {
        val workers = if (parallel) (OnlineDownloadPolicy.MAX_CONNECTIONS - retries).coerceAtLeast(1) else 1
        fun checkActive() { if (!active()) throw DownloadPaused() }
        checkActive()
        val saved = store.verified(active)
        if (saved == null && store.partial.length() > 0) diagnostic("restart bytes=${store.partial.length()} reason=invalid-checkpoint")
        if (saved != null && (saved.total > maxBytes || saved.savedBytes > maxBytes))
            throw IOException("Insufficient transfer budget")
        diagnostic("checkpoint bytes=" + (saved?.savedBytes ?: 0L) + " total=" + (saved?.total ?: -1L) +
            " validator=" + OnlineDownloadPolicy.validatorKind(saved?.etag) + " parallel=" + parallel)
        // A completed private track belongs to its job's immutable selected identity.
        if (saved?.complete == true && saved.bytes in 1..maxBytes && store.partial.length() == saved.bytes) return store.partial
        fun tail(prefix: DownloadCheckpoint, target: DownloadCheckpointStore = store): File? {
            checkActive()
            require(prefix.blocks.isEmpty())
            val range = OnlineDownloadPolicy.ByteRange(prefix.bytes, prefix.total - 1)
            transport.open(url, range, prefix.etag).use { response ->
                if (response.code == 200) return receiveFull(response, target, prefix, maxBytes, active, progress)
                val decision = OnlineDownloadPolicy.validateResume(range, prefix.total, prefix.etag, response.code,
                    response.contentRange, response.validator, response.length, response.encoding)
                val sameResource = prefix.matchesResource(digest(response.resource), response)
                diagnostic("resume response=" + response.code + " decision=" + decision + " sameResource=" + sameResource +
                    " validator=" + OnlineDownloadPolicy.validatorKind(response.validator))
                if (decision == OnlineDownloadPolicy.Decision.ACCEPT && sameResource) {
                    diagnostic("mode=verified-resume")
                    return copy(response, target, prefix.copy(resource = digest(response.resource)), maxBytes, active, progress)
                }
                if (decision == OnlineDownloadPolicy.Decision.REJECT) throw DownloadHttpFailure(response.code)
                // A changed resource or a non-resumable response must never be appended.
            }
            return null
        }
        fun measuredTail(prefix: DownloadCheckpoint): File =
            tail(prefix) ?: throw IOException("Range representation changed")
        if (saved != null && (parallel || saved.blocks.isNotEmpty()) && saved.savedBytes > 0 && saved.bytes < saved.total &&
            saved.total <= maxBytes && saved.etag != null) {
            diagnostic("mode=verified-block-resume digestAvailable=${saved.representation != null}")
            OnlineDownloadParallel(transport, diagnostic, workers, retryBlock)
                .tryRun(url, store, maxBytes, active, progress, saved, tail = ::measuredTail,
                    full = if (parallel) null else { response ->
                        receiveFull(response, store, saved, maxBytes, active, progress)
                    })?.let { return it }
            // Changed or unavailable representation: do not reuse sparse blocks.
        }
        else if (saved != null && saved.bytes > 0 && saved.bytes < saved.total && saved.total <= maxBytes && saved.etag != null) {
            tail(saved)?.let { return it }
        }
        checkActive()
        if (parallel) {
            // A rejected If-Range says nothing about support for fresh byte ranges.
            // Probe once in a separate generation so no old bytes can leak into it.
            val replacing = saved != null && saved.savedBytes > 0
            val target = if (replacing) store.replacement() else store
            if (replacing) target.reset()
            diagnostic("mode=range-probe replacement=$replacing")
            try {
                val result = OnlineDownloadParallel(transport, diagnostic, workers, retryBlock)
                    .tryRun(url, target, maxBytes, active, progress, tail = { prefix ->
                        tail(prefix, target) ?: throw IOException("Range representation changed")
                    }, full = { response ->
                        diagnostic("mode=sequential reason=range-ignored")
                        receiveFull(response, target, null, maxBytes, active, progress)
                    })
                if (result != null) {
                    if (!replacing) return result
                    if (target.read()?.complete != true) throw IOException("Incomplete replacement")
                    verifyRepresentation(target, result, active)
                    store.adopt(target, requireNotNull(saved))
                    if (store.read()?.complete != true) throw IOException("Replacement not committed")
                    return store.partial
                }
            } catch (failure: IOException) {
                if (replacing && target.read()?.complete == false &&
                    (failure is DownloadPaused || transient(failure) || !active())) {
                    store.adopt(target, requireNotNull(saved))
                }
                throw failure
            }
            diagnostic("mode=range-probe fallback")
        }
        checkActive()
        diagnostic("mode=sequential")
        transport.open(url, null, null).use { response ->
            return receiveFull(response, store, saved, maxBytes, active, progress)
        }
    }

    private fun receiveFull(response: DownloadResponse, store: DownloadCheckpointStore,
        saved: DownloadCheckpoint?, maxBytes: Long, active: () -> Boolean,
        progress: (Long, Long) -> Unit): File {
        if (response.code != 200) throw DownloadHttpFailure(response.code)
        if (response.contentRange != null || !isOnlineMediaUrl(response.resource) || (!response.encoding.isNullOrBlank() && !response.encoding.equals("identity", true)))
            throw IOException("Unexpected download representation")
        val total = response.length ?: -1L
        if (total == 0L || total < -1 || total > maxBytes) throw IOException("Invalid or excessive file size")
        if (saved != null && saved.savedBytes > 0L) diagnostic("restart bytes=" + saved.savedBytes +
            " reason=" + if (saved.etag == null) "no-strong-validator" else "representation-not-verified")
        diagnostic("full response=" + response.code + " validator=" + OnlineDownloadPolicy.validatorKind(response.validator) + " total=" + total)
        // A fresh body cannot be combined with saved ranges. Leave the old
        // generation intact until its replacement is durable.
        val target = if (saved != null && saved.savedBytes > 0) store.replacement() else store
        target.reset()
        val initial = DownloadCheckpoint(digest(response.resource), response.validator, total, 0, false, representation = response.representation)
        target.write(initial)
        try {
            copy(response, target, initial, maxBytes, active, progress)
        } finally {
            if (target !== store) {
                if (target.read()?.complete == true) verifyRepresentation(target, target.partial, active)
                store.adopt(target, requireNotNull(saved))
            }
        }
        return store.partial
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
                    if (written != initial.total && (written - committed >= 4L * 1024 * 1024 ||
                        System.nanoTime() - lastCheckpoint >= 2_000_000_000L)) checkpoint()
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
