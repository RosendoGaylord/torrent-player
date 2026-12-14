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
