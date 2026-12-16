package webtor.app

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadRecoveryTest {
    private val old = "https://cdn.example.org/media?ticket=one"
    private val renewed = "https://cdn.example.org/media?ticket=two"
    private val data = ByteArray(3_756_789) { (it % 239).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(data)
    private val tag = "\"track-1\""

    private fun response(url: String, range: OnlineDownloadPolicy.ByteRange?,
        proof: String? = sha.hex(), validator: String? = tag, bytes: ByteArray = data,
        onRead: () -> Unit = {}) = object : DownloadResponse {
        override val resource = url
        override val code = if (range == null) 200 else 206
        override val etag = validator
        override val representation = proof
        override val contentRange = range?.let { "bytes ${it.first}-${it.last}/${data.size}" }
        override val length = range?.length ?: data.size.toLong()
        override val encoding: String? = null
        override val body = object : ByteArrayInputStream(bytes, range?.first?.toInt() ?: 0, length.toInt()) {
            override fun read(buf: ByteArray, off: Int, len: Int): Int =
                super.read(buf, off, len).also { onRead() }
        }
        override fun close() = body.close()
    }

    private fun paused(validator: String? = tag, proof: String? = sha.hex(),
        test: (File, DownloadCheckpoint) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            var active = true
            val transfer = OnlineDownloadTransfer(DownloadTransport { url, r, _ ->
                response(url, r, proof, validator)
            })
            try {
                transfer.run(old, DownloadCheckpointStore(dir), data.size.toLong(), { active }) { n, _ ->
                    if (n >= 700000) active = false
                }
                fail("Pause expected")
            } catch (_: DownloadPaused) {}
            val saved = requireNotNull(DownloadCheckpointStore(dir).read())
            assertTrue(saved.bytes in 700000..800000)
            test(dir, saved)
        } finally { dir.deleteRecursively() }
    }

    @Test fun coldResumeSurvivesCatalogAndFirstRangeNetworkInterruption() = kotlinx.coroutines.runBlocking {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val page = "https://www.youtube.com/watch?v=abc"
            val key = DownloadTrackKey("140", DownloadTrackKind.AUDIO, DownloadFormat.M4A, "aac")
            val original = OnlineDownloadJobs(dir)
            val job = original.add(page, "cold", DownloadChoice(key))
            requireNotNull(original.claim())
            val track = File(original.directory(job.id), "track-0")
            val saved = DownloadCheckpointStore(track)
            val offset = 700_123L
            saved.partial.writeBytes(data.copyOf(offset.toInt()))
            saved.write(DownloadCheckpoint(MessageDigest.getInstance("SHA-256").digest(old.toByteArray()).hex(),
                tag, data.size.toLong(), offset, false, representation = sha.hex()))
            requireNotNull(original.change(job.id, DownloadJobState.PAUSED))
            val reopened = OnlineDownloadJobs(dir)
            assertEquals(offset, reopened.savedProgress(job.id)?.bytes)
            requireNotNull(reopened.change(job.id, DownloadJobState.QUEUED))
            val requests = java.util.concurrent.atomic.AtomicInteger()
            val worker = OnlineDownloadRunner(reopened, DownloadTransport { url, range, condition ->
                val r = requireNotNull(range)
                assertEquals(renewed, url)
                assertEquals(tag, condition)
                assertTrue(r.first >= offset)
                if (requests.getAndIncrement() == 0) throw java.net.UnknownHostException()
                response(url, r)
            }, OnlineDownloadAssembler { _, inputs, output, _ -> inputs.single().copyTo(output) }, true)
            var checks = 0
            worker.networkReady = { ++checks > 1 }
            var catalogs = 0
            val result = worker.runNext(4000000, {
                if (++catalogs == 1) throw IOException("extractor", java.net.SocketTimeoutException())
                OnlineDownloadCatalog(page, "cold", listOf(DownloadTrack(key, renewed, data.size.toLong())))
            }, { true })
            assertEquals(2, catalogs)
            assertTrue(checks >= 3)
            assertEquals(DownloadJobState.READY, result?.state)
            assertArrayEquals(data, requireNotNull(worker.readyFile(job)).readBytes())
            assertFalse(File(track, "checkpoint").readBytes().decodeToString().contains("ticket"))
        } finally { dir.deleteRecursively() }
    }

    @Test fun coldResumeNeverRetriesDeniedOrUnsafeCatalogErrors() {
        assertTrue(recoverableCatalogConnection(IOException(java.net.UnknownHostException())))
        assertFalse(recoverableCatalogConnection(DownloadHttpFailure(403)))
        assertFalse(recoverableCatalogConnection(DownloadHttpFailure(429)))
        assertFalse(recoverableCatalogConnection(DownloadPaused()))
        assertFalse(recoverableCatalogConnection(kotlinx.coroutines.CancellationException()))
        assertFalse(recoverableCatalogConnection(javax.net.ssl.SSLException(java.io.EOFException())))
        assertFalse(recoverableCatalogConnection(IOException("not network")))
    }

    @Test fun changedUrlNeedsWholeDigestAndConditionalValidator() = paused { dir, saved ->
        val transfer = OnlineDownloadTransfer(DownloadTransport { url, range, conditional ->
            assertEquals(renewed, url)
            assertEquals(saved.bytes, requireNotNull(range).first)
            assertEquals(tag, conditional)
            response(url, range)
        })
        assertArrayEquals(data, transfer.run(renewed, DownloadCheckpointStore(dir), 4000000).readBytes())
        assertFalse(File(dir, "checkpoint").readBytes().decodeToString().contains("ticket"))
    }

    @Test fun sameTagAloneCannotBridgeUrls() = paused(proof = null) { dir, _ ->
        val changed = ByteArray(data.size) { 42 }
        val calls = mutableListOf<Boolean>()
        val worker = OnlineDownloadTransfer(DownloadTransport { url, r, _ ->
            calls.add(r != null)
            response(url, r, null, bytes = changed)
        })
        assertArrayEquals(changed, worker.run(renewed, DownloadCheckpointStore(dir), 4000000).readBytes())
        assertEquals(listOf(true, false), calls)
        assertTrue(DownloadCheckpointStore(dir).verified { true }!!.complete)
    }

    @Test fun interruptedReplacementPreservesLongerOriginal() = paused(null, null) { dir, saved ->
        var active = true
        val requests = mutableListOf<Long?>()
        val worker = OnlineDownloadTransfer(DownloadTransport { url, range, conditional ->
            assertNull(conditional)
            requests.add(range?.first)
            if (range != null) {
                assertEquals(OnlineDownloadPolicy.BLOCK_BYTES - 1, range.last)
                response(url, range, null, null)
            } else response(url, null, null, null) { active = false }
        }, true)
        try {
            worker.run(renewed, DownloadCheckpointStore(dir), 4000000, { active })
            fail("Pause expected")
        } catch (_: DownloadPaused) {}
        assertEquals(listOf(0L, null), requests)
        assertEquals(saved, DownloadCheckpointStore(dir).verified { true })
    }

    @Test fun firstProbePauseCommitsExactReadOffset() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            var active = true
            val worker = OnlineDownloadTransfer(DownloadTransport { url, r, _ ->
                response(url, r) { active = false }
            }, true)
            try {
                worker.run(old, DownloadCheckpointStore(dir), 4000000, { active })
                fail("Pause expected")
            } catch (_: DownloadPaused) {}
            assertEquals(65536L, DownloadCheckpointStore(dir).verified { true }!!.bytes)
            val resumed = OnlineDownloadTransfer(DownloadTransport { url, r, _ ->
                assertTrue(requireNotNull(r).first >= 65536)
                response(url, r)
            }, true)
            assertArrayEquals(data, resumed.run(old, DownloadCheckpointStore(dir), 4000000).readBytes())
        } finally { dir.deleteRecursively() }
    }

    @Test fun expensiveRequestsSelectOneValidatedTail() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val calls = mutableListOf<Long>()
            val worker = OnlineDownloadTransfer(DownloadTransport { url, range, conditional ->
                val r = requireNotNull(range)
                calls.add(r.first)
                if (r.first > 0) {
                    assertEquals(tag, conditional)
                    assertEquals(data.lastIndex.toLong(), r.last)
                }
                object : DownloadResponse by response(url, r) {
                    override val headerNanos = 1_000_000_000L
                    override val exchangeNanos = headerNanos
                }
            }, true)
            assertArrayEquals(data, worker.run(old, DownloadCheckpointStore(dir), 4000000).readBytes())
            assertEquals(listOf(0L, OnlineDownloadPolicy.BLOCK_BYTES), calls)
        } finally { dir.deleteRecursively() }
    }

    @Test fun badReplacementCannotDestroyOriginal() = paused(proof = null) { dir, saved ->
        val worker = OnlineDownloadTransfer(DownloadTransport { url, _, _ ->
            response(url, null, bytes = ByteArray(data.size))
        })
        try {
            worker.run(renewed, DownloadCheckpointStore(dir), 4000000)
            fail("Digest mismatch")
        } catch (e: IOException) { assertEquals("Representation digest mismatch", e.message) }
        assertEquals(saved, DownloadCheckpointStore(dir).verified { true })
    }

    @Test fun corruptPartialNeverAppended() = paused { dir, _ ->
        val store = DownloadCheckpointStore(dir)
        RandomAccessFile(store.partial, "rw").use { it.write(99) }
        val transfer = OnlineDownloadTransfer(DownloadTransport { url, range, _ ->
            assertNull(range)
            response(url, null)
        })
        assertArrayEquals(data, transfer.run(old, store, 4000000).readBytes())
    }

    @Test fun digestMismatchFailsClosed() = paused { dir, _ ->
        val header = "sha-256=:" + Base64.getEncoder().encodeToString(sha) + ":"
        assertEquals(sha.hex(), OnlineDownloadPolicy.representationHash(header))
        assertNull(OnlineDownloadPolicy.representationHash("$header, $header"))
        val worker = OnlineDownloadTransfer(DownloadTransport { url, r, _ ->
            response(url, r, bytes = ByteArray(data.size))
        })
        try {
            worker.run(renewed, DownloadCheckpointStore(dir), 4000000)
            fail("Digest mismatch")
        } catch (_: IOException) {}
        assertNull(DownloadCheckpointStore(dir).read())
    }
}
