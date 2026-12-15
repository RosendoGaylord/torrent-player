package webtor.app

import org.junit.Assert.*
import org.junit.Test

class OnlineQueueControllerTest {
    private fun item(id: String) = OnlineResult("https://www.youtube.com/watch?v=$id", id, "", 60)
    @Test fun relatedSelectionAndGeneration() {
        val q = OnlineQueueController(item("a"))
        q.resolved(item("a"), listOf(item("a"), item("b"), item("b")))
        assertEquals(listOf("b"), q.upcoming().map { it.second.title })
        q.autoplay(true)
        val token = q.state.generation
        assertEquals("b", q.ended(token)?.title)
        assertNull(q.ended(token))
    }
    @Test fun restoreMixedLegacyQueueWithoutLosingPlayableItems() {
        val q = OnlineQueueController(item("a"), listOf(item("b")))
        val snapshot = q.snapshot()
        val old = OnlineResult("https://soundcloud.com/a/b", "old", "", 60)
        val retired = QueueEntry("old-id", old.page, QueueOrigin.USER)
        val s = snapshot.state.copy(explicit = snapshot.state.explicit + retired,
            priority = listOf(retired.id), history = listOf(retired), forward = listOf(retired),
            played = snapshot.state.played + retired.id, visited = snapshot.state.visited + old.page)
        val mixed = OnlineQueueSnapshot(s, snapshot.metadata + (old.page to old))
        val restored = requireNotNull(OnlineQueueController.restore(mixed))
        assertEquals("a", restored.item()?.title)
        assertEquals(listOf("b"), restored.upcoming().map { it.second.title })
        assertTrue(restored.state.history.isEmpty())
        assertTrue(restored.state.forward.isEmpty())
        assertTrue(restored.state.priority.isEmpty())
        assertFalse(retired.id in restored.state.played)
        assertFalse(old.page in restored.state.visited)
        assertNull(OnlineQueueController.restore(mixed.copy(state = s.copy(current = retired))))
    }
    @Test fun explicitPriorityAndBackground() {
        val q = OnlineQueueController(item("a"), listOf(item("b")))
        q.append(item("c"), true)
        assertEquals("c", q.next()?.title)
        q.foreground(false)
        assertNull(q.next())
        q.foreground(true)
        assertEquals("b", q.next()?.title)
    }
}
