package webtor.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadStorageTest {
    @Test fun receiptSurvivesReopenAndRejectsTruncation() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val pending = PublishedDownload("content://media/external/downloads/123", "test.mp4", 12345L, false, true)
            pending.write(dir)
            assertEquals(pending, PublishedDownload.read(dir))
            val complete = pending.copy(complete = true)
            complete.write(dir)
            assertEquals(complete, PublishedDownload.read(dir))
            assertFalse(File(dir, "published.tmp").exists())
            File(dir, "published").writeBytes(byteArrayOf(1, 2, 3))
            assertNull(PublishedDownload.read(dir))
        } finally { dir.deleteRecursively() }
    }

    @Test fun publishedReadyProgressDoesNotRequirePrivateDuplicate() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val q = OnlineDownloadJobs(dir)
            val job = q.add("https://www.youtube.com/watch?v=abc", "A",
                DownloadChoice(DownloadTrackKey("18", DownloadTrackKind.MUXED, DownloadFormat.MP4, "avc")))
            assertNotNull(q.claim())
            val folder = q.directory(job.id)
            val file = File(folder, "media.mp4")
            file.writeBytes(ByteArray(1024))
            assertNotNull(q.change(job.id, DownloadJobState.READY))
            val pending = PublishedDownload("content://media/external/downloads/123", "test.mp4", 1024L, false, true)
            pending.write(folder)
            assertEquals(OnlineDownloadSavedProgress(1024L, 1024L), q.savedProgress(job.id))
            pending.copy(complete = true).write(folder)
            assertTrue(file.delete())
            assertEquals(OnlineDownloadSavedProgress(1024L, 1024L), OnlineDownloadJobs(dir).savedProgress(job.id))
        } finally { dir.deleteRecursively() }
    }

    @Test fun fileNamesAreSafeAndDistinctForSameTitle() {
        val a = OnlineDownloadStorage.fileName("../../bad/name", "mp4", "12345678-abc")
        val b = OnlineDownloadStorage.fileName("../../bad/name", "mp4", "87654321-abc")
        assertFalse(a.contains('/'))
        assertFalse(a.startsWith('.'))
        assertTrue(a.endsWith("-12345678.mp4"))
        assertNotEquals(a, b)
    }
}
