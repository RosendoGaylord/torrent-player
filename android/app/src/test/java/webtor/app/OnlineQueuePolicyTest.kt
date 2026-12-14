package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineQueuePolicyTest {
    private fun e(id: String, key: String = id, origin: QueueOrigin = QueueOrigin.PLAYLIST) =
        QueueEntry(id, key, origin)
    private fun initial() = OnlineQueuePolicy.start(listOf(e("a"), e("b"), e("c")), "a")

    @Test fun autoplayOffAndStaleCallbacks() {
        val s = initial()
        assertEquals(s, OnlineQueuePolicy.ended(s, 0))
        val stopped = OnlineQueuePolicy.ended(s, s.generation)
        assertTrue(stopped.ended)
        assertEquals("a", stopped.current.id)
        assertEquals(stopped, OnlineQueuePolicy.ended(stopped, stopped.generation))
        assertEquals("b", OnlineQueuePolicy.next(stopped).current.id)
    }
    @Test fun playNextAndIntentionalDuplicate() {
        val s = OnlineQueuePolicy.append(initial(), e("d", "a", QueueOrigin.USER), true)
        val next = OnlineQueuePolicy.next(s)
        assertEquals("d", next.current.id)
        assertEquals("a", next.current.mediaKey)
        assertEquals("b", OnlineQueuePolicy.next(next).current.id)
    }
    @Test fun naturalEndOnceAndRepeat() {
        val s = initial().copy(autoplay = true)
        val n = OnlineQueuePolicy.ended(s, s.generation)
        assertEquals("b", n.current.id)
        assertEquals(n, OnlineQueuePolicy.ended(n, s.generation))
        val one = OnlineQueuePolicy.ended(n.copy(repeat = QueueRepeat.ONE), n.generation)
        assertEquals("b", one.current.id)
        assertTrue(one.generation > n.generation)
        assertEquals("c", OnlineQueuePolicy.next(one).current.id)
        val all = OnlineQueuePolicy.next(OnlineQueuePolicy.next(s)).copy(repeat = QueueRepeat.ALL)
        assertEquals("a", OnlineQueuePolicy.next(all).current.id)
    }
    @Test fun previousAndBackground() {
        val s = OnlineQueuePolicy.next(initial())
        assertEquals("b", OnlineQueuePolicy.previous(s, 4000).current.id)
        val p = OnlineQueuePolicy.previous(s, 0)
        assertEquals("a", p.current.id)
        assertEquals("b", OnlineQueuePolicy.next(p).current.id)
        val bg = OnlineQueuePolicy.foreground(s.copy(autoplay = true), false)
        assertEquals(bg, OnlineQueuePolicy.ended(bg, bg.generation))
        assertEquals(bg, OnlineQueuePolicy.next(bg))
        assertEquals(bg, OnlineQueuePolicy.related(bg, bg.generation, listOf(e("x", origin = QueueOrigin.RELATED))))
    }
    @Test fun selectedMiddleAndMultiplePrevious() {
        val chosen = OnlineQueuePolicy.start(listOf(e("a"), e("b"), e("c")), "b")
        assertEquals("c", OnlineQueuePolicy.next(chosen).current.id)
        val c = OnlineQueuePolicy.next(OnlineQueuePolicy.next(initial()))
        val a = OnlineQueuePolicy.previous(OnlineQueuePolicy.previous(c, 0), 0)
        assertEquals("a", a.current.id)
        val b = OnlineQueuePolicy.next(a)
        assertEquals("b", b.current.id)
        assertEquals("c", OnlineQueuePolicy.next(b).current.id)
    }
    @Test fun relatedAndShuffleAndRemove() {
        val s = initial()
        val candidates = listOf(e("x", "a", QueueOrigin.RELATED), e("y", "z", QueueOrigin.RELATED),
            e("z", "z", QueueOrigin.RELATED), e("w", "b", QueueOrigin.RELATED))
        val r = OnlineQueuePolicy.related(s, s.generation, candidates)
        assertEquals(listOf("y"), r.related.map { it.id })
        assertEquals("b", OnlineQueuePolicy.next(r).current.id)
        val sh = s.copy(shuffleSeed = 42)
        assertEquals(OnlineQueuePolicy.next(sh), OnlineQueuePolicy.next(sh))
        assertEquals("c", OnlineQueuePolicy.next(OnlineQueuePolicy.remove(s, "b")).current.id)
        assertEquals("c", OnlineQueuePolicy.next(OnlineQueuePolicy.move(s, "c", 1)).current.id)
    }
}
