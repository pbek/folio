package app.folio.reader

import org.junit.Assert.*
import org.junit.Test

class BookTimelineTest {
    private val timeline = BookTimeline(listOf(7, 4, 1))

    @Test fun `a chapter boundary is just the next passage`() {
        assertEquals(BookPosition(0, 6), timeline.position(6))
        assertEquals(BookPosition(1, 0), timeline.position(7))
        assertEquals(7, timeline.index(BookPosition(1, 0, 2500)))
        assertEquals(11, timeline.index(BookPosition(2, 2)))
    }

    @Test fun `warm the immediate runway then passage and chapter skips`() {
        val plan = timeline.prefetch(4)
        assertEquals(listOf(4, 5, 6, 3, 7, 8, 9, 0, 1), plan.take(9))
        assertEquals(plan.distinct(), plan)
        assertEquals(timeline.size, timeline.queueEnd(4))
        assertTrue(plan.contains(11))
    }

    @Test fun `skip targets include both chapter directions and stay in bounds`() {
        val plan = timeline.prefetch(8)
        assertEquals(listOf(8, 9, 10, 7, 11, 0, 1, 2), plan.take(8))
        for (index in 0 until timeline.size) {
            assertTrue(timeline.prefetch(index).all { it in 0 until timeline.size })
        }
        assertEquals(listOf(0), BookTimeline(listOf(1)).prefetch(0))
    }
}
