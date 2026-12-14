package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlinePlaylistPolicyTest {
    @Test fun importLinksAreExplicitAndBounded() {
        val p = OnlinePlaylistPolicy
        assertEquals("https://www.youtube.com/playlist?list=PL_abc",p.youtubePlaylist("https://www.youtube.com/watch?v=abc&list=PL_abc"))
        assertNull(p.youtubePlaylist("https://youtube.com.evil.example/?list=PL_abc"))
        assertNull(p.youtubePlaylist("https://youtu.be/abc"))
        assertNull(p.youtubePlaylist("https://youtube.com/playlist?list=%2Fbad"))
        assertEquals("My music",p.name(" My music "))
        assertEquals(200,p.name("x".repeat(250)).length)
    }
    @Test fun stableEntryOrdering() {
        val p = OnlinePlaylistPolicy
        val ids = listOf("a","b","c")
        assertEquals(listOf("b","a","c"),p.moved(ids,"a",1))
        assertEquals(listOf("c","a","b"),p.moved(ids,"c",-99))
        assertEquals(ids,p.moved(ids,"missing",1))
        assertEquals(ids,p.moved(ids,"a",-1))
    }
    @Test fun playlistQueuePreservesIntentionalRepeats() {
        val a = OnlineResult("https://www.youtube.com/watch?v=abc","A","",1)
        val q = OnlineQueueController(a,listOf(a,a),playlist=true)
        assertEquals(3,q.state.explicit.size)
        assertEquals(3,q.state.explicit.map { it.id }.distinct().size)
        assertEquals(1,OnlineQueueController(a,listOf(a,a)).state.explicit.size)
    }
}
