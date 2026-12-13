package webtor.app

import org.junit.Assert.*
import org.junit.Test

class SeekPrefetchPolicyTest {
    private val mib = 1L shl 20
    @Test fun invalidAndNonFiniteInputsRejected() {
        assertNull(seekPrefetchRange(0, 1.0, 100.0, 128, true))
        assertNull(seekPrefetchRange(mib, Double.NaN, 100.0, 128, true))
        assertNull(seekPrefetchRange(mib, 1.0, 0.0, 128, true))
    }
    @Test fun committedWindowLargerButBounded() {
        val drag = seekPrefetchRange(8000*mib, 500.0, 1000.0, 512, false)!!
        val commit = seekPrefetchRange(8000*mib, 500.0, 1000.0, 512, true)!!
        assertTrue(commit.length > drag.length)
        assertTrue(commit.length <= 24*mib)
        assertTrue(drag.length <= 8*mib)
        assertTrue(commit.offset <= 4000*mib)
    }
    @Test fun smallCacheAndFileBoundaries() {
        val atEnd = seekPrefetchRange(10*mib, 999.0, 100.0, 16, true)!!
        assertTrue(atEnd.offset >= 0)
        assertTrue(atEnd.offset + atEnd.length <= 10*mib)
        assertTrue(atEnd.length <= 2*mib)
        assertEquals(0L, seekPrefetchRange(mib, -10.0, 100.0, 16, true)!!.offset)
    }
}
