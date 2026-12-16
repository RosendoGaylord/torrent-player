package webtor.app

import java.io.EOFException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ProtocolException
import java.security.MessageDigest
import us.shandian.giga.get.CineTorDownloadMission
import us.shandian.giga.get.CineTorDownloadRunnable

/** NewPipe-derived continuous block workers; validated prefix and sparse blocks are checkpointed. */
internal class OnlineDownloadParallel(private val transport: DownloadTransport, private val diagnostic: (String) -> Unit = {},
    private val maxWorkers: Int = OnlineDownloadPolicy.MAX_CONNECTIONS,
    private val retryBlock: (IOException) -> Boolean = { false }) {
    private fun digest(url: String) = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }

    fun tryRun(url: String, store: DownloadCheckpointStore, maxBytes: Long,
        active: () -> Boolean, progress: (Long, Long) -> Unit, saved: DownloadCheckpoint? = null,
        tail: (DownloadCheckpoint) -> java.io.File,
        full: ((DownloadResponse) -> java.io.File)? = null): java.io.File? {
        fun checkActive() { if (!active() || Thread.currentThread().isInterrupted) throw DownloadPaused() }
        checkActive()
        val start = saved?.bytes ?: 0L
        val end = if (saved == null) OnlineDownloadPolicy.BLOCK_BYTES - 1 else
            minOf(saved.total - 1, (start / OnlineDownloadPolicy.BLOCK_BYTES + 1) * OnlineDownloadPolicy.BLOCK_BYTES - 1)
        val probe = OnlineDownloadPolicy.ByteRange(start, end)
        var span = 1
        var preferTail = false
        val initial = transport.open(url, probe, saved?.etag).use { response ->
            diagnostic("probe response=" + response.code + " validator=" + OnlineDownloadPolicy.validatorKind(response.validator) +
                " resume=" + (saved != null))
            if (response.code == 200 && full != null) return full(response)
            if (response.code in setOf(200, 412, 416)) return null
            if (response.code != 206) throw DownloadHttpFailure(response.code)
            val parsed = OnlineDownloadPolicy.parseRange(response.contentRange) ?: return null
            val tag = response.validator ?: run {
                diagnostic("fallback=no-strong-validator")
                return null
            }
            if (parsed.total > maxBytes || !isOnlineMediaUrl(response.resource)) return null
            if (saved != null && (!saved.matchesResource(digest(response.resource), response) || saved.etag != tag ||
                saved.total != parsed.total)) {
                diagnostic("probe identity mismatch resource=" + (saved.resource != digest(response.resource)) +
                    " validator=" + (saved.etag != tag) + " total=" + (saved.total != parsed.total))
                return null
            }
            if (parsed.total <= start) return null
            val expected = OnlineDownloadPolicy.ByteRange(start, minOf(probe.last, parsed.total - 1))
            if (OnlineDownloadPolicy.validateResume(expected, parsed.total, tag, response.code,
                    response.contentRange, response.validator, response.length, response.encoding) != OnlineDownloadPolicy.Decision.ACCEPT) return null
            val checkpoint = DownloadCheckpoint(digest(response.resource), tag, parsed.total, 0, false,
                representation = saved?.representation ?: response.representation)
            val readStart = System.nanoTime()
            var durable = 0
            var synced = readStart
            val bytes = readExact(response, expected.length.toInt(), active) { data, count, interrupted ->
                // Keep the slow first request recoverable before a worker can start.
                if (count > durable && count < expected.length &&
                    (interrupted || System.nanoTime() - synced >= 2_000_000_000L)) {
                    if (saved == null && durable == 0) store.reset()
                    RandomAccessFile(store.partial, "rw").use {
                        it.seek(start + durable)
                        it.write(data, durable, count - durable)
                        it.fd.sync()
                    }
                    val partial = checkpoint.copy(bytes = start + count, blocks = saved?.blocks.orEmpty())
                    store.write(partial)
                    durable = count
                    synced = System.nanoTime()
                    if (!interrupted) progress(partial.savedBytes, parsed.total)
                }
            }
            val readNs = System.nanoTime() - readStart
            // Amortize setup on fast bodies. Keep three independent work units
            // available and bound each worker's allocation to 2 MiB.
            val available = (parsed.total - expected.last - 1) / OnlineDownloadPolicy.BLOCK_BYTES
            if (response.headerNanos > readNs && expected.length == OnlineDownloadPolicy.BLOCK_BYTES)
                span = (available / OnlineDownloadPolicy.MAX_CONNECTIONS).coerceIn(1, 4).toInt()
            // Keep long validated transfers eligible for ongoing block adaptation.
            if (span > 1 && saved == null && parsed.total <= 16L * 1024 * 1024) {
                // Compare one streaming request with waves of grouped requests.
                // Assume perfect scaling across sockets, so ties keep parallelism.
                val blocks = (parsed.total - expected.last - 1).toDouble() / OnlineDownloadPolicy.BLOCK_BYTES
                val waves = kotlin.math.ceil(blocks / (span * maxWorkers))
                val latency = response.exchangeNanos
                preferTail = latency > 0 && readNs > 0 &&
                    latency + blocks * readNs < waves * (latency + span * readNs.toDouble())
            }
            diagnostic("protocol=${response.protocol} headersMs=${response.headerNanos / 1000000} probeReadMs=${readNs / 1000000}")
            Pair(checkpoint, bytes)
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

            if (preferTail && remaining.isEmpty()) {
                diagnostic("mode=verified-stream reason=request-latency")
                return tail(first)
            }
            var committed = first.savedBytes
            var lastCheckpoint = System.nanoTime()
            val isTransferActive = active
            val reportProgress = progress
            val window = RangeWindow(maxWorkers)
            val grouping = DownloadGrouping(span)
            lateinit var mission: CineTorDownloadMission
            mission = CineTorDownloadMission(total, OnlineDownloadPolicy.BLOCK_BYTES.toInt(), firstBytes, remaining.toIntArray(),
                object : CineTorDownloadMission.Transfer {
                    override fun active(): Boolean = isTransferActive()
                    override fun fetch(first: Long, last: Long): ByteArray {
                        checkActive()
                        val range = OnlineDownloadPolicy.ByteRange(first, last)
                        fun request(): ByteArray = window.read(::checkActive) {
                            if (mission.failures().isNotEmpty()) throw DownloadPaused()
                            transport.open(url, range, checkpoint.etag).use { response ->
                                if (response.code != 206) throw DownloadHttpFailure(response.code)
                                if (!checkpoint.matchesResource(digest(response.resource), response) ||
                                    OnlineDownloadPolicy.validateResume(range, total, checkpoint.etag, response.code,
                                        response.contentRange, response.validator, response.length, response.encoding) != OnlineDownloadPolicy.Decision.ACCEPT)
                                    throw IOException("Range representation changed")
                                readExact(response, range.length.toInt(), isTransferActive)
                            }
                        }
                        val began = System.nanoTime()
                        val payload = try { request() } catch (e: IOException) {
                            // Never replay a completed write or bypass the validator on retry.
                            if (mission.failures().isNotEmpty() || !retryBlock(e)) throw e
                            window.backOff()
                            diagnostic("rangeRetry workers=" + window.width)
                            checkActive()
                            if (mission.failures().isNotEmpty()) throw e
                            request()
                        }
                        return payload.also {
                            val elapsed = System.nanoTime() - began
                            mission.setRequestBlocks(grouping.observe(range.length, elapsed))
                            if (window.success(elapsed)) diagnostic("rangeRecovery workers=" + window.width)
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
            mission.setRequestBlocks(span)
            val count = minOf(maxWorkers.toLong(),
                (total - first.savedBytes - 1) / OnlineDownloadPolicy.BLOCK_BYTES + 1).toInt()
            diagnostic("mode=verified-ranges workers=$count blocksPerRequest=$span")
            val workers = List(count) { CineTorDownloadRunnable(mission, it + 1) }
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

    private fun readExact(response: DownloadResponse, size: Int, active: () -> Boolean,
        onPrefix: ((ByteArray, Int, Boolean) -> Unit)? = null): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        try {
            while (offset < size) {
                if (!active() || Thread.currentThread().isInterrupted) throw DownloadPaused()
                val n = try { response.body.read(bytes, offset, minOf(OnlineDownloadPolicy.BUFFER_BYTES, size - offset)) }
                catch (e: ProtocolException) { throw EOFException("Interrupted range body").apply { initCause(e) } }
                if (n < 0) throw EOFException("Truncated range")
                if (n == 0) throw IOException("Empty range read")
                offset += n
                onPrefix?.invoke(bytes, offset, false)
            }
        } catch (e: IOException) {
            if (e is DownloadPaused || !active() || e is EOFException || e is java.net.SocketException || e is java.net.SocketTimeoutException)
                onPrefix?.invoke(bytes, offset, true)
            throw e
        }
        if (!active()) throw DownloadPaused()
        if (response.body.read() != -1) throw IOException("Oversized range")
        return bytes
    }
}

/** Bound in-flight requests without cancelling another worker's verified reads. */
internal class RangeWindow(private val maximum: Int) {
    private class Permits(n: Int) : java.util.concurrent.Semaphore(n, true) {
        fun shrink() = reducePermits(1)
    }
    private val permits = Permits(maximum)
    @Volatile var width = maximum
        private set
    private var healthy = 0
    fun <T> read(check: () -> Unit, body: () -> T): T {
        try {
            while (!permits.tryAcquire(100, java.util.concurrent.TimeUnit.MILLISECONDS)) check()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw DownloadPaused()
        }
        try {
            check()
            return body()
        } finally { permits.release() }
    }
    @Synchronized fun backOff() {
        healthy = 0
        if (width > 1) {
            permits.shrink()
            width--
        }
    }
    @Synchronized fun success(elapsed: Long): Boolean {
        if (width == maximum || elapsed > 1_500_000_000L) {
            healthy = 0
            return false
        }
        if (++healthy < 4) return false
        healthy = 0
        width++
        permits.release()
        return true
    }
}
