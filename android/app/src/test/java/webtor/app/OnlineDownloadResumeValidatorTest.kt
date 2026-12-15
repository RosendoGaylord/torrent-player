package webtor.app

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadResumeValidatorTest {
    private val url = "https://cdn.example.org/media"
    private val modified = "Tue, 15 Dec 2026 08:00:00 GMT"
    private val serverDate = "Tue, 15 Dec 2026 08:05:00 GMT"
    private val data = ByteArray(2_300_123) { (it % 251).toByte() }

    private fun response(range: OnlineDownloadPolicy.ByteRange?, lm: String? = modified,
        tag: String? = null): DownloadResponse {
        val last = minOf(range?.last ?: data.lastIndex.toLong(), data.lastIndex.toLong())
        val first = range?.first ?: 0L
        val bytes = data.copyOfRange(first.toInt(), last.toInt() + 1)
        return object : DownloadResponse {
            override val code = if (range == null) 200 else 206
            override val resource = url
            override val etag = tag
            override val lastModified = lm
            override val date = serverDate
            override val contentRange = range?.let { "bytes $first-$last/${data.size}" }
            override val length = bytes.size.toLong()
            override val encoding: String? = null
            override val body = ByteArrayInputStream(bytes)
            override fun close() = body.close()
        }
    }

    @Test fun strongDateOnlyWithoutEntityTagAndWithClockMargin() {
        val policy = OnlineDownloadPolicy
        assertEquals(modified, policy.responseValidator(null, modified, serverDate))
        assertEquals("\"v1\"", policy.responseValidator("\"v1\"", modified, serverDate))
        assertNull(policy.responseValidator("W/\"v1\"", modified, serverDate))
        assertNull(policy.responseValidator(null, modified, null))
        assertNull(policy.responseValidator(null, modified, modified))
        assertNull(policy.responseValidator(null, modified, "Tue, 15 Dec 2026 08:00:59 GMT"))
        assertNull(policy.responseValidator(null, modified, "Tue, 15 Dec 2026 07:59:00 GMT"))
        assertNull(policy.responseValidator(null, "Mon, 15 Dec 2026 08:00:00 GMT", serverDate))
        assertNull(policy.storedValidator("not a validator"))
    }

    @Test fun noEtagSequentialResumeUsesValidatedDateAndExactOffset() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            var store = DownloadCheckpointStore(dir)
            var active = true
            var requested: OnlineDownloadPolicy.ByteRange? = null
            var conditional: String? = null
            val worker = OnlineDownloadTransfer(DownloadTransport { _, range, validator ->
                requested = range
                conditional = validator
                response(range)
            })
            try {
                worker.run(url, store, 3_000_000, { active }) { n, _ -> if (n >= 600_000) active = false }
                fail("Expected pause")
            } catch (_: DownloadPaused) {}
            store = DownloadCheckpointStore(dir)
            val saved = requireNotNull(store.read())
            assertEquals(modified, saved.etag)
            assertTrue(saved.bytes >= 600_000)
            active = true
            assertArrayEquals(data, worker.run(url, store, 3_000_000, { active }).readBytes())
            assertEquals(saved.bytes, requireNotNull(requested).first)
            assertEquals(modified, conditional)
            assertTrue(requireNotNull(store.read()).complete)
        } finally { dir.deleteRecursively() }
    }

    @Test fun noEtagParallelResumeSkipsDurableSparseBlocks() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val b = OnlineDownloadPolicy.BLOCK_BYTES
            val store = DownloadCheckpointStore(dir)
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            java.io.RandomAccessFile(store.partial, "rw").use { f ->
                f.write(data, 0, b.toInt())
                f.seek(2 * b)
                f.write(data, (2 * b).toInt(), b.toInt())
                f.fd.sync()
            }
            store.write(DownloadCheckpoint(hash, modified, data.size.toLong(), b, false, listOf(2)))
            assertEquals(2 * b, requireNotNull(DownloadCheckpointStore(dir).read()).savedBytes)
            val requests = java.util.Collections.synchronizedList(mutableListOf<Long>())
            val worker = OnlineDownloadTransfer(DownloadTransport { _, range, validator ->
                assertEquals(modified, validator)
                val r = requireNotNull(range)
                requests.add(r.first)
                response(r)
            }, true)
            assertArrayEquals(data, worker.run(url, store, 3_000_000).readBytes())
            assertFalse(requests.contains(0L))
            assertFalse(requests.contains(2 * b))
            assertTrue(requireNotNull(store.read()).complete)
        } finally { dir.deleteRecursively() }
    }

    @Test fun changedDateNeverAppendsOldBytesAndLogsRestart() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = DownloadCheckpointStore(dir)
            var active = true
            val old = OnlineDownloadTransfer(DownloadTransport { _, range, _ -> response(range) })
            try {
                old.run(url, store, 3_000_000, { active }) { n, _ -> if (n >= 600_000) active = false }
                fail("Expected pause")
            } catch (_: DownloadPaused) {}
            java.io.RandomAccessFile(store.partial, "rw").use { f -> f.seek(0); f.write(99) }
            val modes = mutableListOf<String>()
            val fresh = OnlineDownloadTransfer(DownloadTransport { _, range, _ ->
                response(range, "Tue, 15 Dec 2026 08:01:00 GMT")
            }, diagnostic = { modes.add(it) })
            assertArrayEquals(data, fresh.run(url, store, 3_000_000).readBytes())
            assertTrue(modes.any { it.contains("restart bytes=") })
        } finally { dir.deleteRecursively() }
    }
}
