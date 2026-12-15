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

    @Test fun bufferedSourceMatchesRandomAccessAcrossBoundaries() {
        val file = kotlin.io.path.createTempFile().toFile()
        try {
            val bytes = ByteArray(384 * 1024 + 37).also { java.util.Random(174).nextBytes(it) }
            file.writeBytes(bytes)
            java.io.RandomAccessFile(file, "r").use { raw ->
                PrivateSharpStream(file, false, file.length(), { true }).use { stream ->
                    val random = java.util.Random(42)
                    repeat(2000) {
                        val position = random.nextInt(bytes.size + 1).toLong()
                        raw.seek(position); stream.seek(position)
                        assertEquals(raw.read(), stream.read())
                        val count = random.nextInt(4096)
                        val expected = ByteArray(count + 6)
                        val actual = ByteArray(count + 6)
                        assertEquals(raw.read(expected, 3, count), stream.read(actual, 3, count))
                        assertArrayEquals(expected, actual)
                        assertEquals(raw.length() - raw.filePointer, stream.available())
                    }
                    stream.rewind()
                    val across = ByteArray(256 * 1024 + 5)
                    assertEquals(across.size, stream.read(across))
                    assertArrayEquals(bytes.copyOfRange(0, across.size), across)
                    assertEquals((bytes.size - across.size).toLong(), stream.skip(Long.MAX_VALUE))
                    assertEquals(-1, stream.read())
                    assertEquals(0, stream.read(ByteArray(0)))
                    assertEquals(0L, stream.available())
                }
            }
        } finally { file.delete() }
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
