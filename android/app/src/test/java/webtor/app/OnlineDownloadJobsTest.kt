package webtor.app

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadJobsTest {
    private val page = "https://www.youtube.com/watch?v=abc"
    private val audio = DownloadTrackKey("140", DownloadTrackKind.AUDIO, DownloadFormat.M4A, "aac")
    private val video = DownloadTrackKey("137", DownloadTrackKind.VIDEO, DownloadFormat.MP4, "avc", 1080)

    @Test fun refreshOnlyExpiredForbiddenLinksOnceAndMatchSelection() = runBlocking {
        suspend fun exercise(expiry: Long, status: Int, change: Boolean, succeed: Boolean, expectedCatalogs: Int) {
            val dir = kotlin.io.path.createTempDirectory().toFile()
            try {
                val q = OnlineDownloadJobs(dir)
                val job = q.add(page, "A", DownloadChoice(audio))
                var opens = 0
                var catalogs = 0
                val runner = OnlineDownloadRunner(q, DownloadTransport { url, _, _ ->
                    opens++
                    if (opens == 1 || !succeed) throw DownloadHttpFailure(status)
                    assertTrue(url.contains("fresh"))
                    object : DownloadResponse {
                        override val code = 200
                        override val resource = url
                        override val etag = null
                        override val contentRange = null
                        override val length = 1000L
                        override val encoding = null
                        override val body = ByteArrayInputStream(ByteArray(1000) { 7 })
                        override fun close() { body.close() }
                    }
                }, OnlineDownloadAssembler { _, inputs, output, _ -> inputs.single().copyTo(output) }, true)
                val result = runner.runNext(2000, {
                    val first = ++catalogs == 1
                    val url = if (first) "https://cdn.example.org/video?expire=$expiry" else "https://cdn.example.org/fresh"
                    val key = if (change && !first) video else audio
                    OnlineDownloadCatalog(page, "fixture", listOf(DownloadTrack(key, url, 1000L)))
                }, { true })
                assertEquals(expectedCatalogs, catalogs)
                assertEquals(if (expectedCatalogs == 2 && !change) 2 else 1, opens)
                assertEquals(if (succeed) DownloadJobState.READY else DownloadJobState.FAILED, result?.state)
                if (succeed) assertEquals(1000L, requireNotNull(runner.readyFile(job)).length())
            } finally { dir.deleteRecursively() }
        }
        exercise(1, 403, false, true, 2)
        exercise(1, 403, true, false, 2)
        exercise(1, 403, false, false, 2)
        exercise(Long.MAX_VALUE, 403, false, false, 1)
        exercise(1, 429, false, false, 1)
    }

    @Test fun quickRetryReusesCatalogOnlyForTransientFailure() = runBlocking {
        for (refused in listOf(false, true)) {
            val dir = kotlin.io.path.createTempDirectory().toFile()
            try {
                val q = OnlineDownloadJobs(dir)
                val job = q.add(page, "retry", DownloadChoice(audio))
                var resolves = 0
                var retry = false
                val runner = OnlineDownloadRunner(q, DownloadTransport { url, _, _ ->
                    if (!retry) {
                        if (refused) throw DownloadHttpFailure(403)
                        throw java.net.SocketTimeoutException()
                    }
                    assertEquals("https://cdn.example.org/" + (if (refused) 2 else 1), url)
                    object : DownloadResponse {
                        override val code = 200
                        override val resource = url
                        override val etag = null
                        override val contentRange = null
                        override val length = 1000L
                        override val encoding = null
                        override val body = ByteArrayInputStream(ByteArray(1000))
                        override fun close() { body.close() }
                    }
                }, OnlineDownloadAssembler { _, inputs, output, _ -> inputs.single().copyTo(output) }, true)
                suspend fun attempt() = runner.runNext(2000, {
                    resolves++
                    OnlineDownloadCatalog(page, "fixture", listOf(DownloadTrack(audio, "https://cdn.example.org/$resolves", 1000L)))
                }, { true })?.state
                assertEquals(DownloadJobState.FAILED, attempt())
                retry = true
                assertNotNull(q.change(job.id, DownloadJobState.QUEUED))
                assertEquals(DownloadJobState.READY, attempt())
                assertEquals(if (refused) 2 else 1, resolves)
            } finally { dir.deleteRecursively() }
        }
    }

    @Test fun overlappingTransfersCanPauseOneAndResumeWithoutMixingFiles() = runBlocking {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val queue = OnlineDownloadJobs(dir)
            repeat(2) { queue.add(page, "item $it", DownloadChoice(audio)) }
            val first = requireNotNull(queue.claim(2))
            val second = requireNotNull(queue.claim(2))
            val both = java.util.concurrent.CountDownLatch(2)
            val pause = java.util.concurrent.atomic.AtomicBoolean(false)
            val url = "https://cdn.example.org/track"
            val catalog = OnlineDownloadCatalog(page, "fixture", listOf(DownloadTrack(audio, url, 1000L)))
            fun runner(marker: Byte) = OnlineDownloadRunner(queue, DownloadTransport { _, _, _ ->
                both.countDown()
                check(both.await(10, java.util.concurrent.TimeUnit.SECONDS))
                if (marker.toInt() == 1 && pause.compareAndSet(false, true)) throw DownloadPaused()
                object : DownloadResponse {
                    override val code = 200
                    override val resource = url
                    override val etag = null
                    override val contentRange = null
                    override val length = 1000L
                    override val encoding = null
                    override val body = ByteArrayInputStream(ByteArray(1000) { marker })
                    override fun close() { body.close() }
                }
            }, OnlineDownloadAssembler { _, inputs, output, _ -> inputs.single().copyTo(output) }, true)
            val a = runner(1)
            val b = runner(2)
            val one = async(Dispatchers.IO) {
                a.runClaimed(first, 2000, { catalog }, { !pause.get() }) { _, _, _ -> }
            }
            val two = async(Dispatchers.IO) {
                b.runClaimed(second, 2000, { catalog }, { true }) { _, _, _ -> }
            }
            assertEquals(DownloadJobState.PAUSED, one.await().state)
            assertEquals(DownloadJobState.READY, two.await().state)
            assertNotNull(queue.change(first.id, DownloadJobState.QUEUED))
            assertEquals(DownloadJobState.READY, a.runNext(2000, { catalog }, { true })?.state)
            assertArrayEquals(ByteArray(1000) { 1 }, requireNotNull(a.readyFile(first)).readBytes())
            assertArrayEquals(ByteArray(1000) { 2 }, requireNotNull(b.readyFile(second)).readBytes())
        } finally { dir.deleteRecursively() }
    }

    @Test fun eachConfiguredLimitQueuesOverflowAndBackfillsOneSlot() {
        assertEquals(3, DownloadConcurrency.DEFAULT)
        for (value in listOf(-1, 0, 7, 9, Int.MAX_VALUE))
            assertEquals(3, DownloadConcurrency.normalize(value))
        for (slots in listOf(1, 2, 3, 4, 5, 6, 8)) {
            assertEquals(slots, DownloadConcurrency.normalize(slots))
            assertEquals(minOf(slots * 3, 12), DownloadBudget(slots).requests.availablePermits())
            val dir = kotlin.io.path.createTempDirectory().toFile()
            try {
                val q = OnlineDownloadJobs(dir)
                val items = (0..slots).map { q.add(page, "video $it", DownloadChoice(video, audio)) }
                repeat(slots) { assertEquals(items[it].id, q.claim(slots)?.id) }
                assertNull(q.claim(slots))
                assertNotNull(q.change(items.first().id, DownloadJobState.PAUSED))
                assertEquals(items.last().id, q.claim(slots)?.id)
                assertEquals(slots, q.list().count { it.state == DownloadJobState.RUNNING })
            } finally { dir.deleteRecursively() }
        }
    }

    @Test fun twoIndependentClaimsWithPauseDrainAndCrashRecovery() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val q = OnlineDownloadJobs(dir)
            val first = q.add(page, "A", DownloadChoice(video, audio))
            val second = q.add(page, "B", DownloadChoice(audio))
            val third = q.add(page, "C", DownloadChoice(audio))
            assertEquals(first.id, q.claim(2)?.id)
            assertEquals(second.id, q.claim(2)?.id)
            assertNull(q.claim(2))
            assertNull(q.change(third.id, DownloadJobState.RUNNING))
            assertNotNull(q.change(first.id, DownloadJobState.PAUSED))
            assertEquals(DownloadJobState.RUNNING, q.list().single { it.id == second.id }.state)
            assertNotNull(q.change(first.id, DownloadJobState.QUEUED))
            assertEquals(third.id, q.claim(2, setOf(first.id))?.id)
            val recovered = OnlineDownloadJobs(dir)
            assertEquals(2, recovered.list().count { it.state == DownloadJobState.PAUSED })
            assertEquals(first.id, recovered.claim(2)?.id)
        } finally { dir.deleteRecursively() }
    }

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
            var estimated: Long? = null
            runner.estimate = { id, total -> if (id == job.id) estimated = total }
            // Deliberately incorrect hint: it must never determine transfer integrity.
            val catalog = OnlineDownloadCatalog(page, "A", listOf(DownloadTrack(audio, url, 1300L)))
            assertEquals(DownloadJobState.FAILED, runner.runNext(2000, { catalog }, { true })?.state)
            assertNull(runner.readyFile(job))
            assertTrue(DownloadCheckpointStore(File(q.directory(job.id), "track-0")).read()?.complete == true)
            assertNotNull(q.change(job.id, DownloadJobState.QUEUED))
            failAssembly = false
            assertEquals(DownloadJobState.READY, runner.runNext(2000, { catalog }, { true })?.state)
            assertEquals(1, calls)
            assertEquals(1300L, estimated)
            assertArrayEquals(data, requireNotNull(runner.readyFile(job)).readBytes())
            assertTrue(File(q.directory(job.id), "auto-save").isFile)
        } finally { dir.deleteRecursively() }
    }

    @Test fun savedProgressReflectsDurableBytesAndUnknownSplitLength() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            var q = OnlineDownloadJobs(dir)
            val job = q.add(page, "A", DownloadChoice(video, audio))
            assertNull(q.savedProgress(job.id))
            assertFalse(File(dir, job.id).exists())
            assertNotNull(q.claim())
            val first = DownloadCheckpointStore(File(q.directory(job.id), "track-0"))
            first.partial.writeBytes(ByteArray(500))
            first.write(DownloadCheckpoint("a".repeat(64), null, 1000, 400, false))
            assertEquals(OnlineDownloadSavedProgress(400, null), q.savedProgress(job.id))
            val second = DownloadCheckpointStore(File(q.directory(job.id), "track-1"))
            second.partial.writeBytes(ByteArray(200))
            second.write(DownloadCheckpoint("b".repeat(64), null, 500, 200, false))
            assertEquals(OnlineDownloadSavedProgress(600, 1500), q.savedProgress(job.id))
            assertNotNull(q.change(job.id, DownloadJobState.PAUSED))
            q = OnlineDownloadJobs(dir)
            assertEquals(OnlineDownloadSavedProgress(600, 1500), q.savedProgress(job.id))
            first.reset()
            assertEquals(OnlineDownloadSavedProgress(200, null), q.savedProgress(job.id))
            assertNotNull(q.change(job.id, DownloadJobState.QUEUED))
            assertNotNull(q.claim())
            q.directory(job.id).resolve("media.mp4").writeBytes(ByteArray(1400))
            assertNotNull(q.change(job.id, DownloadJobState.READY))
            assertEquals(OnlineDownloadSavedProgress(1400, 1400), q.savedProgress(job.id))
            assertTrue(q.remove(job.id))
            assertNull(q.savedProgress(job.id))
        } finally { dir.deleteRecursively() }
    }
}
