package webtor.app

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** CI supplies locally generated, authorized, synthetic media; no media provider traffic. */
class NewPipeDownloadMuxerTest {
    @Test fun syntheticMuxFixtures() {
        val dir = System.getenv("CINETOR_MUX_FIXTURES")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        val root = requireNotNull(dir)
        val mp4 = DownloadTrackKey("v", DownloadTrackKind.VIDEO, DownloadFormat.MP4, "avc1", 144)
        val aac = DownloadTrackKey("a", DownloadTrackKind.AUDIO, DownloadFormat.M4A, "mp4a")
        val webm = DownloadTrackKey("w", DownloadTrackKind.VIDEO, DownloadFormat.WEBM, "vp9", 144)
        val opus = DownloadTrackKey("o", DownloadTrackKind.AUDIO, DownloadFormat.WEBM_AUDIO, "opus")
        val cases = listOf(
            Triple(DownloadChoice(mp4, aac), listOf("video.mp4", "audio.m4a"), "merged.mp4"),
            Triple(DownloadChoice(aac), listOf("audio.m4a"), "remux.m4a"),
            Triple(DownloadChoice(webm, opus), listOf("video.webm", "audio.webm"), "merged.webm"),
        )
        for ((choice, names, output) in cases) {
            val files = names.map { File(root, it) }
            val before = files.map { it.readBytes() }
            val target = File(root, output)
            NewPipeDownloadMuxer.assemble(choice, files, target) { true }
            assertTrue("Missing output: $output", target.isFile && target.length() > 0)
            files.forEachIndexed { index, file -> assertArrayEquals(before[index], file.readBytes()) }
        }
    }

    @Test fun privateStreamBoundsAndCancellation() {
        val file = kotlin.io.path.createTempFile().toFile()
        try {
            var active = true
            PrivateSharpStream(file, true, 8, { active }).use { stream ->
                stream.write(byteArrayOf(1, 2, 3, 4))
                assertTrue(runCatching { stream.seek(9) }.isFailure)
                assertTrue(runCatching { stream.write(ByteArray(5)) }.isFailure)
                stream.flush()
                active = false
                assertTrue(runCatching { stream.read() }.exceptionOrNull() is DownloadPaused)
            }
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), file.readBytes())
            PrivateSharpStream(file, false, 4, { true }).use { stream ->
                assertTrue(runCatching { stream.write(0.toByte()) }.isFailure)
                assertEquals(4L, stream.length())
            }
        } finally { file.delete() }
    }
}
