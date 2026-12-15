package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadPolicyTest {
    @Test fun resumeValidation() {
        val p = OnlineDownloadPolicy
        val r = OnlineDownloadPolicy.ByteRange(512, 1023)
        val ok = OnlineDownloadPolicy.Decision.ACCEPT
        val restart = OnlineDownloadPolicy.Decision.RESTART
        val reject = OnlineDownloadPolicy.Decision.REJECT
        fun resume(code: Int = 206, range: String? = "bytes 512-1023/2048", saved: String? = "\"abc\"", etag: String? = "\"abc\"", length: Long? = 512, encoding: String? = null) = p.validateResume(r, 2048, saved, code, range, etag, length, encoding)
        assertEquals(ok, resume())
        assertEquals(ok, resume(length = null, encoding = "identity"))
        for (code in listOf(200, 412, 416)) assertEquals(restart, resume(code = code))
        assertEquals(reject, resume(code = 403))
        assertEquals(restart, resume(saved = "W/\"abc\""))
        assertEquals(restart, resume(saved = null))
        assertEquals(restart, resume(etag = "\"other\""))
        assertEquals(restart, resume(etag = null))
        assertEquals(restart, resume(range = "bytes 512-1023/4096"))
        assertEquals(reject, resume(range = "bytes 0-511/2048"))
        assertEquals(reject, resume(range = "bytes 512-1024/2048"))
        assertEquals(reject, resume(length = 511))
        assertEquals(reject, resume(encoding = "gzip"))
    }

    @Test fun invalidHeadersAndBlockBoundaries() {
        val p = OnlineDownloadPolicy
        for (x in listOf(null, "bytes */2048", "bytes 9-8/2048", "bytes 0-2048/2048", "bytes 0-4/3", "bytes 0-9999999999999999999999/10")) assertNull(p.parseRange(x))
        for (x in listOf(null, "abc", "W/\"abc\"", "\"a b\"", "\"a\"b\"")) assertNull(p.strongEtag(x))
        assertEquals(OnlineDownloadPolicy.ByteRange(0, 0), p.block(1, 0))
        assertEquals(3L, p.block(p.BLOCK_BYTES + 3, 1)?.length)
        assertNull(p.block(p.BLOCK_BYTES, 1))
        assertNull(p.block(0, 0))
        assertNull(p.block(10, -1))
        assertEquals(Long.MAX_VALUE - 1, p.block(Long.MAX_VALUE, (Long.MAX_VALUE - 1) / p.BLOCK_BYTES)?.last)
    }
}
