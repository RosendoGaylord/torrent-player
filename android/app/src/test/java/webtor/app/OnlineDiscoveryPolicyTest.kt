package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineDiscoveryPolicyTest {
    @Test fun fixedThumbnailHostAndVideoId() {
        val p = OnlineDiscoveryPolicy
        val expected = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"
        assertEquals(expected,p.thumbnail("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PLabc"))
        assertEquals(expected,p.thumbnail("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(expected,p.thumbnail("https://youtube.com/shorts/dQw4w9WgXcQ"))
        assertNull(p.thumbnail("https://youtube.com.evil.test/watch?v=dQw4w9WgXcQ"))
        assertNull(p.thumbnail("http://youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(p.thumbnail("https://www.youtube.com/watch?v=../bad"))
        assertNull(p.thumbnail("https://www.youtube.com/playlist?list=PLabc"))
        assertNull(p.thumbnail("https://soundcloud.com/a/b"))
    }
    @Test fun boundedUniqueRowsAndHistory() {
        val p = OnlineDiscoveryPolicy
        val items = (0..40).map { OnlineResult("https://youtube.com/watch?v=${it.toString().padStart(11,'0')}","Video $it","",1) }
        assertEquals(12,p.row(items + items).size)
        assertEquals(30,items.fold(emptyList<OnlineResult>()) { old, item -> p.recent(old,item) }.size)
        val old = items.take(30)
        assertEquals(items[20].page,p.recent(old,items[20]).first().page)
        assertEquals(30,p.recent(old,items[20]).size)
        assertEquals(old,p.recent(old,OnlineResult("https://evil.test/a","Bad","",0)))
        assertNull(p.recent(old,items[0].copy(thumbnail="https://evil.test/image")).first().thumbnail)
    }
}
