package webtor.app

import java.io.ByteArrayInputStream
import java.io.FileOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadTransferTest {
    private val url = "https://cdn.example.org/track"
    private val tag = "\"v1\""
    private val data = ByteArray(1_300_000) { (it % 251).toByte() }
    private class Response(override val code: Int, override val resource: String,
        override val etag: String?, override val contentRange: String?,
        override val length: Long?, bytes: ByteArray) : DownloadResponse {
        override val encoding: String? = null
        override val body = ByteArrayInputStream(bytes)
        override fun close() { body.close() }
    }
    private fun response(range: OnlineDownloadPolicy.ByteRange?, content: ByteArray = data,
        validator: String = tag): DownloadResponse =
        if (range == null) Response(200, url, validator, null, content.size.toLong(), content)
        else Response(206, url, validator, "bytes " + range.first + "-" + range.last + "/" + content.size,
            range.length, content.copyOfRange(range.first.toInt(), range.last.toInt() + 1))

    @Test fun resumeAfterInterruptedAndUncheckpointedWrites() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = DownloadCheckpointStore(dir)
            var running = true
            var ranges = 0
            val worker = OnlineDownloadTransfer(DownloadTransport { _, range, etag ->
                if (range != null) { ranges++; assertEquals(tag, etag) }
                response(range)
            })
            try {
                worker.run(url, store, 2_000_000, { running }) { n, _ -> if (n >= 600_000) running = false }
                fail("Expected pause")
            } catch (_: DownloadPaused) {}
            assertFalse(requireNotNull(store.read()).complete)
            assertTrue(requireNotNull(store.read()).bytes >= 600_000)
            FileOutputStream(store.partial, true).use { it.write(ByteArray(100)) }
            running = true
            assertArrayEquals(data, worker.run(url, store, 2_000_000, { running }).readBytes())
            assertEquals(1, ranges)
            assertTrue(requireNotNull(store.read()).complete)
            assertArrayEquals(data, worker.run(url, store, 2_000_000).readBytes())
            assertEquals(1, ranges)
        } finally { dir.deleteRecursively() }
    }

    @Test fun changedRepresentationRestartsAndTruncatedBodyNeverCompletes() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = DownloadCheckpointStore(dir)
            var running = true
            val worker = OnlineDownloadTransfer(DownloadTransport { _, range, _ -> response(range) })
            try {
                worker.run(url, store, 2_000_000, { running }) { n, _ -> if (n >= 600_000) running = false }
                fail("Expected pause")
            } catch (_: DownloadPaused) {}
            val changed = ByteArray(data.size) { 42 }
            val restarted = OnlineDownloadTransfer(DownloadTransport { _, range, _ -> response(range, changed, "\"v2\"") })
            assertArrayEquals(changed, restarted.run(url, store, 2_000_000).readBytes())
            store.reset()
            val short = OnlineDownloadTransfer(DownloadTransport { _, _, _ -> Response(200, url, tag, null, 1000, ByteArray(500)) })
            try { short.run(url, store, 1000); fail("Expected truncation") } catch (_: IOException) {}
            assertFalse(requireNotNull(store.read()).complete)
            store.reset()
            val excessive = OnlineDownloadTransfer(DownloadTransport { _, _, _ -> Response(200, url, tag, null, null, ByteArray(1001)) })
            try { excessive.run(url, store, 1000); fail("Expected size bound") } catch (_: IOException) {}
            assertFalse(requireNotNull(store.read()).complete)
        } finally { dir.deleteRecursively() }
    }

    @Test fun catalogRejectsAmbiguousAndIncompatiblePairs() {
        val v = DownloadTrackKey("137", DownloadTrackKind.VIDEO, DownloadFormat.MP4, "avc", 1080)
        val a = DownloadTrackKey("140", DownloadTrackKind.AUDIO, DownloadFormat.M4A, "aac", bitrate = 128)
        val w = DownloadTrackKey("251", DownloadTrackKind.AUDIO, DownloadFormat.WEBM_AUDIO, "opus", bitrate = 160)
        val c = OnlineDownloadCatalog(url, "test", listOf(DownloadTrack(v, url), DownloadTrack(a, "$url/a"), DownloadTrack(w, "$url/w")))
        assertEquals(listOf(v), c.video)
        assertEquals(listOf(a), c.compatibleAudio(v))
        assertEquals(2, c.resolve(DownloadChoice(v, a))?.size)
        assertNull(c.resolve(DownloadChoice(v, w)))
        assertNull(c.resolve(DownloadChoice(v)))
        assertTrue(OnlineDownloadCatalog(url, "test", listOf(DownloadTrack(v, url), DownloadTrack(a, "$url/a"), DownloadTrack(a, "$url/b"))).video.isEmpty())
    }
}
