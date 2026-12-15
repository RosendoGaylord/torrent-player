package webtor.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadPublishPolicyTest {
    @Test fun copiesExactBytesAcrossBlocks() {
        val data = ByteArray(600 * 1024 + 17).also { java.util.Random(175).nextBytes(it) }
        val out = ByteArrayOutputStream()
        OnlineDownloadPublishPolicy.copyExact(ByteArrayInputStream(data), out, data.size.toLong()) {}
        assertArrayEquals(data, out.toByteArray())
    }

    @Test fun rejectsTruncatedOversizedAndZeroReads() {
        fun copy(input: InputStream, length: Long) =
            OnlineDownloadPublishPolicy.copyExact(input, ByteArrayOutputStream(), length) {}
        for ((actual, expected) in listOf(7 to 8L, 9 to 8L, 0 to 1L, 1 to 0L)) {
            assertTrue(runCatching { copy(ByteArrayInputStream(ByteArray(actual)), expected) }.exceptionOrNull() is IOException)
        }
        val zero = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int = 0
        }
        assertTrue(runCatching { copy(zero, 8) }.exceptionOrNull() is IOException)
    }

    @Test fun rejectsMissingAndIncorrectDestinationSizes() {
        OnlineDownloadPublishPolicy.requireSize(8, 8)
        for (actual in listOf(null, -1L, 0L, 7L, 9L)) {
            assertTrue(runCatching { OnlineDownloadPublishPolicy.requireSize(8, actual) }.exceptionOrNull() is IOException)
        }
    }

    @Test fun propagatesCancellationAndWriteFailure() {
        val data = ByteArray(512 * 1024)
        var checks = 0
        val cancel = runCatching {
            OnlineDownloadPublishPolicy.copyExact(ByteArrayInputStream(data), ByteArrayOutputStream(), data.size.toLong()) {
                if (++checks > 1) throw IllegalStateException("cancelled")
            }
        }.exceptionOrNull()
        assertTrue(cancel is IllegalStateException)
        val broken = object : OutputStream() {
            override fun write(b: Int) { throw IOException("write failed") }
        }
        assertTrue(runCatching {
            OnlineDownloadPublishPolicy.copyExact(ByteArrayInputStream(data), broken, data.size.toLong()) {}
        }.exceptionOrNull() is IOException)
    }
}
