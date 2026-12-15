package webtor.app

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadJobsTest {
    private val page = "https://www.youtube.com/watch?v=abc"
    private val audio = DownloadTrackKey("140", DownloadTrackKind.AUDIO, DownloadFormat.M4A, "aac")
    private val video = DownloadTrackKey("137", DownloadTrackKind.VIDEO, DownloadFormat.MP4, "avc", 1080)

    @Test fun queueRecoveryAndInvalidTransitions() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            var q = OnlineDownloadJobs(dir)
            val job = q.add(page, "A", DownloadChoice(video, audio))
            val second = q.add(page, "B", DownloadChoice(audio))
            assertEquals(job.id, q.claim()?.id)
            assertNull(q.claim())
            assertFalse(q.remove(job.id))
            assertNull(q.change(job.id, DownloadJobState.QUEUED))
            q.directory(job.id).resolve("test").writeText("partial")
            q = OnlineDownloadJobs(dir)
            assertEquals(DownloadJobState.PAUSED, q.list().first().state)
            assertEquals(job.choice, q.list().first().choice)
            assertEquals("partial", q.directory(job.id).resolve("test").readText())
            assertNotNull(q.change(job.id, DownloadJobState.QUEUED))
            assertEquals(job.id, q.claim()?.id)
            assertNotNull(q.change(job.id, DownloadJobState.READY))
            assertEquals(second.id, q.claim()?.id)
            assertNotNull(q.change(second.id, DownloadJobState.FAILED))
            assertTrue(q.remove(job.id))
            assertFalse(File(dir, job.id).exists())
            assertTrue(runCatching { q.add(page, "bad", DownloadChoice(video)) }.isFailure)
            File(dir, "jobs").writeBytes(byteArrayOf(0))
            assertTrue(runCatching { OnlineDownloadJobs(dir) }.isFailure)
            assertEquals(1L, File(dir, "jobs").length())
        } finally { dir.deleteRecursively() }
    }

    @Test fun failedAssemblyPreservesCompletedTrack() = runBlocking {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val q = OnlineDownloadJobs(dir)
            val job = q.add(page, "A", DownloadChoice(audio))
            val url = "https://cdn.example.org/track"
            val data = ByteArray(1000) { (it % 251).toByte() }
            var calls = 0
            val transport = DownloadTransport { _, _, _ ->
                calls++
                object : DownloadResponse {
                    override val code = 200
                    override val resource = url
                    override val etag = null
                    override val contentRange = null
                    override val length = data.size.toLong()
                    override val encoding = null
                    override val body = ByteArrayInputStream(data)
                    override fun close() { body.close() }
                }
            }
            var failAssembly = true
            val runner = OnlineDownloadRunner(q, transport, OnlineDownloadAssembler { _, inputs, output, _ ->
                if (failAssembly) throw IOException("fixture failure")
                inputs.single().copyTo(output)
            })
            val catalog = OnlineDownloadCatalog(page, "A", listOf(DownloadTrack(audio, url)))
            assertEquals(DownloadJobState.FAILED, runner.runNext(2000, { catalog }, { true })?.state)
            assertNull(runner.readyFile(job))
            assertTrue(DownloadCheckpointStore(File(q.directory(job.id), "track-0")).read()?.complete == true)
            assertNotNull(q.change(job.id, DownloadJobState.QUEUED))
            failAssembly = false
            assertEquals(DownloadJobState.READY, runner.runNext(2000, { catalog }, { true })?.state)
            assertEquals(1, calls)
            assertArrayEquals(data, requireNotNull(runner.readyFile(job)).readBytes())
        } finally { dir.deleteRecursively() }
    }
}
