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

    @Test fun `current queue has priority over the next chapter`() {
        assertEquals(3, timeline.nextToRender(0, 3, emptySet()))
        assertEquals(7, timeline.nextToRender(0, 4, emptySet()))
        assertEquals(8, timeline.nextToRender(0, 4, setOf(7)))
        assertNull(timeline.nextToRender(0, 4, setOf(7, 8, 9, 10)))
        assertEquals(7, timeline.nextToRender(4, 7, setOf(7, 8, 9, 10)))
        assertNull(timeline.nextToRender(11, 12, emptySet()))
    }
}
