package webtor.app

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadParallelTest {
    private val url = "https://cdn.example.org/media"
    private val tag = "\"v1\""
    private val data = ByteArray(2_300_123) { (it % 251).toByte() }
    private class Response(override val code: Int, override val resource: String,
        override val etag: String?, override val contentRange: String?, override val length: Long?,
        override val body: InputStream, private val closed: () -> Unit = {}) : DownloadResponse {
        override val encoding: String? = null
        override fun close() { body.close(); closed() }
    }
    private fun response(range: OnlineDownloadPolicy.ByteRange?, validator: String? = tag,
        resource: String = url, bytes: ByteArray = data, onClose: () -> Unit = {}): DownloadResponse {
        if (range == null) return Response(200, resource, validator, null, bytes.size.toLong(), ByteArrayInputStream(bytes), onClose)
        val last = minOf(range.last, bytes.size.toLong() - 1)
        val part = bytes.copyOfRange(range.first.toInt(), last.toInt() + 1)
        return Response(206, resource, validator, "bytes ${range.first}-$last/${bytes.size}",
            part.size.toLong(), ByteArrayInputStream(part), onClose)
    }
    private fun withStore(test: (DownloadCheckpointStore) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try { test(DownloadCheckpointStore(dir)) } finally { dir.deleteRecursively() }
    }
    @Test fun retryKeepsCompletedBlocksAndNeverNeedsANewProbe() = withStore { store ->
        val probes = AtomicInteger()
        val lost = AtomicInteger()
        val recovered = java.util.concurrent.atomic.AtomicBoolean()
        val messages = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, validator ->
            val r = requireNotNull(range)
            if (r.first == 0L) probes.incrementAndGet() else assertEquals(tag, validator)
            if (r.first == OnlineDownloadPolicy.BLOCK_BYTES) {
                if (lost.getAndIncrement() == 0) throw SocketTimeoutException()
                recovered.set(true)
            }
            response(r)
        }, true) { messages.add(it) }
        assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
        assertEquals(1, probes.get())
        assertEquals(2, lost.get())
        assertTrue(recovered.get())
        assertTrue(messages.any { it.contains("block=true") })
        assertFalse(messages.any { it.contains(url) })
    }

    @Test fun adaptiveWindowRecoversAfterHealthyReads() {
        val window = RangeWindow(3)
        repeat(3) { window.backOff() }
        assertEquals(1, window.width)
        repeat(3) { assertFalse(window.success(200_000_000L)) }
        assertFalse(window.success(2_000_000_000L))
        repeat(8) { window.success(200_000_000L) }
        assertEquals(3, window.width)
        assertFalse(window.success(1L))
    }

    @Test fun failedResumeReprobesWithCleanRangesAndNoMixedBytes() = withStore { store ->
        val b = OnlineDownloadPolicy.BLOCK_BYTES
        val old = ByteArray(b.toInt()) { 77 }
        for (mode in listOf("changed", "ignored", "no-validator", "refused", "cancelled")) {
            store.reset()
            store.partial.writeBytes(old)
            val oldTag = if (mode == "no-validator") null else "\"old\""
            val original = DownloadCheckpoint("a".repeat(64), oldTag, data.size.toLong(), b, false)
            store.write(original)
            val fresh = AtomicInteger()
            val resumed = AtomicInteger()
            val blocks = AtomicInteger()
            val worker = OnlineDownloadTransfer(DownloadTransport { _, request, validator ->
                val r = requireNotNull(request)
                when {
                    validator == oldTag && oldTag != null -> {
                        assertEquals(b, r.first)
                        resumed.incrementAndGet()
                        when (mode) {
                            "ignored" -> response(null)
                            "refused" -> throw DownloadHttpFailure(429)
                            else -> response(r)
                        }
                    }
                    validator == null -> {
                        assertEquals(0L, r.first)
                        fresh.incrementAndGet()
                        if (mode == "cancelled") throw DownloadPaused()
                        response(r)
                    }
                    else -> {
                        assertEquals(tag, validator)
                        blocks.incrementAndGet()
                        response(r)
                    }
                }
            }, true)
            if (mode == "cancelled" || mode == "refused") {
                val error = runCatching { worker.run(url, store, 3_000_000) }.exceptionOrNull()
                if (mode == "cancelled") assertTrue(error is DownloadPaused)
                else assertEquals(429, (error as DownloadHttpFailure).status)
                assertEquals(original, store.verified { true })
                assertArrayEquals(old, store.partial.readBytes())
            } else {
                assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
                assertTrue(requireNotNull(store.verified { true }).complete)
                assertTrue(blocks.get() > 0)
            }
            assertEquals(if (oldTag == null) 0 else 1, resumed.get())
            assertEquals(if (mode == "refused") 0 else 1, fresh.get())
        }
    }

    @Test fun boundedParallelExactBytes() = withStore { store ->
        val concurrent = AtomicInteger()
        val peak = AtomicInteger()
        val gate = CountDownLatch(3)
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, etag ->
            val r = requireNotNull(range)
            if (r.first == 0L) { assertNull(etag); response(r) } else {
                assertEquals(tag, etag)
                val n = concurrent.incrementAndGet()
                peak.updateAndGet { maxOf(it, n) }
                if (r.first < 4 * OnlineDownloadPolicy.BLOCK_BYTES) {
                    gate.countDown(); assertTrue(gate.await(5, TimeUnit.SECONDS))
                }
                response(r, onClose = { concurrent.decrementAndGet() })
            }
        }, true)
        assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
        assertEquals(3, peak.get())
        assertTrue(requireNotNull(store.read()).complete)
    }
    @Test fun missingValidatorOrIgnoredRangeFallsBack() = withStore { store ->
        for (ignored in listOf(false, true)) {
            store.reset()
            var calls = 0
            val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ ->
                calls++; response(if (ignored) null else range, validator = null)
            }, true)
            assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
            assertEquals(if (ignored) 1 else 2, calls)
        }
    }
    @Test fun changedRepresentationRejectsBatch() = withStore { store ->
        for (changedUrl in listOf(false, true)) {
            store.reset()
            val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ ->
                val first = requireNotNull(range).first == 0L
                response(range, validator = if (first || changedUrl) tag else "\"v2\"",
                    resource = if (first || !changedUrl) url else "$url/different")
            }, true)
            try { worker.run(url, store, 3_000_000); fail("Expected representation rejection") }
            catch (_: IOException) {}
            assertEquals(OnlineDownloadPolicy.BLOCK_BYTES, requireNotNull(store.read()).bytes)
            assertEquals(OnlineDownloadPolicy.BLOCK_BYTES, store.partial.length())
            assertFalse(requireNotNull(store.read()).complete)
        }
    }
    @Test fun rateRefusalNotRetried() = withStore { store ->
        val calls = AtomicInteger()
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ ->
            calls.incrementAndGet()
            if (requireNotNull(range).first == 0L) response(range)
            else Response(429, url, tag, null, 0, ByteArrayInputStream(byteArrayOf()))
        }, true)
        try { worker.run(url, store, 3_000_000); fail("Expected refusal") }
        catch (e: DownloadHttpFailure) { assertEquals(429, e.status) }
        assertTrue(calls.get() in 2..4) // workers stop taking blocks on refusal
        assertEquals(OnlineDownloadPolicy.BLOCK_BYTES, requireNotNull(store.read()).bytes)
    }
    @Test fun truncatedParallelBatchRecoversVerifiedPrefix() = withStore { store ->
        val recovered = AtomicInteger()
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ ->
            val r = requireNotNull(range)
            if (r.first == OnlineDownloadPolicy.BLOCK_BYTES && recovered.getAndIncrement() == 0)
                Response(206, url, tag, "bytes ${r.first}-${r.last}/${data.size}", r.length, ByteArrayInputStream(ByteArray(12)))
            else response(r)
        }, true)
        assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
        assertEquals(2, recovered.get())
    }
    @Test fun sequentialTruncationRecoversAndTimeoutRetriesBounded() = withStore { store ->
        var attempts = 0
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ ->
            attempts++
            if (range == null) Response(200, url, tag, null, data.size.toLong(), ByteArrayInputStream(data.copyOf(900_000)))
            else { assertEquals(900_000L, range.first); response(range) }
        })
        assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
        assertEquals(2, attempts)
        store.reset(); attempts = 0
        val failed = OnlineDownloadTransfer(DownloadTransport { _, _, _ -> attempts++; throw SocketTimeoutException() })
        try { failed.run(url, store, 3_000_000); fail("Expected timeout") } catch (_: SocketTimeoutException) {}
        assertEquals(3, attempts)
        assertNull(store.read())
    }
    @Test fun smallFileFinalBlockExact() = withStore { store ->
        val small = data.copyOf(20_333)
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ -> response(range, bytes = small) }, true)
        assertArrayEquals(small, worker.run(url, store, 3_000_000).readBytes())
    }

    @Test fun persistedSparseBlocksAreNotDownloadedAgain() = sparseResume(true)
    @Test fun switchingToRateLimitKeepsSparseBlocks() = sparseResume(false)

    private fun sparseResume(parallel: Boolean) = withStore { store ->
        val b = OnlineDownloadPolicy.BLOCK_BYTES
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        java.io.RandomAccessFile(store.partial, "rw").use { f ->
            f.write(data, 0, b.toInt())
            f.seek(2 * b); f.write(data, (2 * b).toInt(), b.toInt())
            f.fd.sync()
        }
        store.write(DownloadCheckpoint(hash, tag, data.size.toLong(), b, false, listOf(2)))
        assertEquals(2 * b, requireNotNull(store.read()).savedBytes)
        val requested = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val worker = OnlineDownloadTransfer(DownloadTransport { _, range, etag ->
            val r = requireNotNull(range)
            assertEquals(tag, etag)
            requested.add(r.first)
            response(r)
        }, parallel)
        assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
        assertFalse(requested.contains(2 * b))
        assertFalse(requested.contains(0L))
        assertTrue(requireNotNull(store.read()).complete)
    }

    @Test fun sparseCheckpointRejectsInvalidBlocks() = withStore { store ->
        val b = OnlineDownloadPolicy.BLOCK_BYTES
        java.io.RandomAccessFile(store.partial, "rw").use { it.setLength(data.size.toLong()) }
        val base = DownloadCheckpoint("a".repeat(64), tag, data.size.toLong(), b, false)
        for (invalid in listOf(listOf(1), listOf(-1), listOf(2, 2), listOf(9))) {
            assertTrue(runCatching { store.write(base.copy(blocks = invalid)) }.isFailure)
        }
        store.write(base.copy(blocks = listOf(2)))
        java.io.RandomAccessFile(store.partial, "rw").use { it.setLength(b) }
        assertNull(store.read())
    }
}
