package webtor.app

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Count the exact bytes written during normal copying; no destination content reread. */
internal object OnlineDownloadPublishPolicy {
    fun requireSize(expected: Long, actual: Long?) {
        if (expected <= 0 || actual != expected) throw IOException("Saved file size could not be verified")
    }

    fun copyExact(input: InputStream, output: OutputStream, expected: Long, checkActive: () -> Unit) {
        if (expected <= 0) throw IOException("Invalid source length")
        val buffer = ByteArray(256 * 1024)
        var copied = 0L
        while (true) {
            checkActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0 || n.toLong() > expected - copied) throw IOException("Invalid source read")
            output.write(buffer, 0, n)
            copied += n
        }
        requireSize(expected, copied)
        checkActive()
        output.flush()
    }
}
