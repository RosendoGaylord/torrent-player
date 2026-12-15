package webtor.app

import java.io.EOFException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ProtocolException
import java.security.MessageDigest
import us.shandian.giga.get.CineTorDownloadMission
import us.shandian.giga.get.CineTorDownloadRunnable

/** NewPipe-derived continuous block workers; only validated contiguous bytes are checkpointed. */
internal class OnlineDownloadParallel(private val transport: DownloadTransport, private val diagnostic: (String) -> Unit = {}) {
    private fun digest(url: String) = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun tryRun(url: String, store: DownloadCheckpointStore, maxBytes: Long,
        active: () -> Boolean, progress: (Long, Long) -> Unit, saved: DownloadCheckpoint? = null): java.io.File? {
        fun checkActive() { if (!active() || Thread.currentThread().isInterrupted) throw DownloadPaused() }
        checkActive()
        val start = saved?.bytes ?: 0L
        val end = if (saved == null) OnlineDownloadPolicy.BLOCK_BYTES - 1 else
            minOf(saved.total - 1, (start / OnlineDownloadPolicy.BLOCK_BYTES + 1) * OnlineDownloadPolicy.BLOCK_BYTES - 1)
        val probe = OnlineDownloadPolicy.ByteRange(start, end)
        val initial = transport.open(url, probe, saved?.etag).use { response ->
            diagnostic("probe response=" + response.code + " validator=" + OnlineDownloadPolicy.validatorKind(response.validator) +
                " resume=" + (saved != null))
            if (response.code in setOf(200, 412, 416)) return null
            if (response.code != 206) throw DownloadHttpFailure(response.code)
            val parsed = OnlineDownloadPolicy.parseRange(response.contentRange) ?: return null
            val tag = response.validator ?: return null
            if (parsed.total > maxBytes || !isOnlineMediaUrl(response.resource)) return null
            if (saved != null && (saved.resource != digest(response.resource) || saved.etag != tag ||
                saved.total != parsed.total)) {
                diagnostic("probe identity mismatch resource=" + (saved.resource != digest(response.resource)) +
                    " validator=" + (saved.etag != tag) + " total=" + (saved.total != parsed.total))
                return null
            }
            if (parsed.total <= start) return null
            val expected = OnlineDownloadPolicy.ByteRange(start, minOf(probe.last, parsed.total - 1))
            if (OnlineDownloadPolicy.validateResume(expected, parsed.total, tag, response.code,
                    response.contentRange, response.validator, response.length, response.encoding) != OnlineDownloadPolicy.Decision.ACCEPT) return null
            Pair(DownloadCheckpoint(digest(response.resource), tag, parsed.total, 0, false),
                readExact(response, expected.length.toInt(), active))
        }
        val checkpoint = initial.first
        val total = checkpoint.total
        checkActive()
        if (saved == null) store.reset()
        RandomAccessFile(store.partial, "rw").use { file ->
            checkActive()
            file.seek(start)
            file.write(initial.second)
            var firstBytes = start + initial.second.size
            val priorBlocks = saved?.blocks.orEmpty()
            var consumed = 0
            // The probe filled the first gap; coalesce any following saved blocks.
            while (consumed < priorBlocks.size && priorBlocks[consumed].toLong() * OnlineDownloadPolicy.BLOCK_BYTES == firstBytes) {
                firstBytes += minOf(OnlineDownloadPolicy.BLOCK_BYTES, total - firstBytes)
                consumed++
            }
            val remaining = priorBlocks.drop(consumed)
            if (firstBytes == total) file.setLength(total)
            file.fd.sync()
            val first = checkpoint.copy(bytes = firstBytes, complete = firstBytes == total, blocks = remaining)
            store.write(first)
            progress(first.savedBytes, total)
            if (firstBytes == total) return store.partial

            var committed = first.savedBytes
            var lastCheckpoint = System.nanoTime()
            val isTransferActive = active
            val reportProgress = progress
            lateinit var mission: CineTorDownloadMission
            mission = CineTorDownloadMission(total, OnlineDownloadPolicy.BLOCK_BYTES.toInt(), firstBytes, remaining.toIntArray(),
                object : CineTorDownloadMission.Transfer {
                    override fun active(): Boolean = isTransferActive()
                    override fun fetch(first: Long, last: Long): ByteArray {
                        checkActive()
                        val range = OnlineDownloadPolicy.ByteRange(first, last)
                        return transport.open(url, range, checkpoint.etag).use { response ->
                            if (response.code != 206) throw DownloadHttpFailure(response.code)
                            if (!isOnlineMediaUrl(response.resource) || digest(response.resource) != checkpoint.resource ||
                                OnlineDownloadPolicy.validateResume(range, total, checkpoint.etag, response.code,
                                    response.contentRange, response.validator, response.length, response.encoding) != OnlineDownloadPolicy.Decision.ACCEPT)
                                throw IOException("Range representation changed")
                            readExact(response, range.length.toInt(), isTransferActive)
                        }
                    }
                    override fun write(offset: Long, data: ByteArray) {
                        // Mission serializes writes; only synced verified blocks enter the checkpoint.
                        file.seek(offset)
                        file.write(data)
                    }
                    override fun progress(contiguousBytes: Long) {
                        val downloaded = mission.downloadedBytes()
                        if (downloaded - committed >= 4L * 1024 * 1024 ||
                            (downloaded > committed && System.nanoTime() - lastCheckpoint >= 2_000_000_000L)) {
                            file.fd.sync()
                            store.write(checkpoint.copy(bytes = contiguousBytes, complete = false,
                                blocks = mission.completedBlocks().toList()))
                            committed = downloaded
                            lastCheckpoint = System.nanoTime()
                        }
                        reportProgress(downloaded, total)
                    }
                })
            val workers = List(OnlineDownloadPolicy.MAX_CONNECTIONS) { CineTorDownloadRunnable(mission, it + 1) }
            var interrupted = false
            val started = ArrayList<Thread>()
            try {
                for (worker in workers) {
                    worker.start()
                    started.add(worker)
                }
            } finally {
                // No new transfer or cleanup may race an active worker.
                if (started.size != workers.size) {
                    mission.stop()
                    started.forEach { it.interrupt() }
                }
                for (worker in started) {
                    while (worker.isAlive) {
                        try { worker.join() }
                        catch (_: InterruptedException) {
                            interrupted = true
                            mission.stop()
                            started.forEach { it.interrupt() }
                        }
                    }
                }
                val prefix = mission.contiguousBytes()
                if (prefix == total) file.setLength(total)
                file.fd.sync()
                store.write(checkpoint.copy(bytes = prefix, complete = prefix == total,
                    blocks = mission.completedBlocks().toList()))
                if (interrupted) Thread.currentThread().interrupt()
            }
            if (interrupted || !active()) throw DownloadPaused()
            val failures = mission.failures()
            // Explicit refusal wins over a simultaneous transient socket failure.
            val failure = failures.firstOrNull { it is DownloadHttpFailure }
                ?: failures.firstOrNull { it !is DownloadPaused } ?: failures.firstOrNull()
            failure?.let { throw it }
            if (mission.contiguousBytes() != total) throw IOException("Incomplete range mission")
        }
        return store.partial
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
