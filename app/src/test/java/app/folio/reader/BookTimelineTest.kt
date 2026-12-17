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
}
