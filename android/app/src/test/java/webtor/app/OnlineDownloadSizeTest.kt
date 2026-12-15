package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineDownloadSizeTest {
    @Test fun positiveIdentityHeadOnly() {
        assertEquals(OnlineTransferSize(12345, false),
            OnlineSizePolicy.head(200, listOf("12345"), "identity", "video/mp4", null))
        assertEquals(OnlineTransferSize(4294967296L, false),
            OnlineSizePolicy.head(200, listOf("4294967296"), null, "audio/webm", null))
    }
    @Test fun rejectsInvalidOrMisleadingHeaders() {
        for (code in listOf(206, 302, 403, 404, 405, 429, 500))
            assertNull(OnlineSizePolicy.head(code, listOf("12345"), null, null, null))
        for (length in listOf("", "0", "-1", "1, 2", "9223372036854775808", "34359738369", "+100"))
            assertNull(OnlineSizePolicy.head(200, listOf(length), null, null, null))
        assertNull(OnlineSizePolicy.head(200, listOf("10", "20"), null, null, null))
        assertNull(OnlineSizePolicy.head(200, listOf("10"), "gzip", null, null))
        assertNull(OnlineSizePolicy.head(200, listOf("10"), null, "text/html", null))
        assertNull(OnlineSizePolicy.head(200, listOf("10"), null, null, "bytes 0-9/100"))
        assertNull(OnlineSizePolicy.head(200, emptyList(), null, null, null))
    }
    @Test fun combinedSizePreservesUncertainty() {
        val video = OnlineTransferSize(500, false)
        val audio = OnlineTransferSize(50, false)
        assertEquals(OnlineTransferSize(550, false), OnlineSizePolicy.total(listOf(video, audio)))
        assertEquals(OnlineTransferSize(550, true), OnlineSizePolicy.total(listOf(video, OnlineSizePolicy.hint(50))))
        assertEquals(video, OnlineSizePolicy.total(listOf(video)))
        assertNull(OnlineSizePolicy.total(listOf(video, null)))
        assertNull(OnlineSizePolicy.total(emptyList()))
        assertNull(OnlineSizePolicy.hint(0))
    }
}
