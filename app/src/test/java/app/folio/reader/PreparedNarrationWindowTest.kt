package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class PreparedNarrationWindowTest {
    @Test fun `prepared duration follows a moving playhead without recaching counted passages`() {
        val window = PreparedNarrationWindow(start = 4)
        window.append(10_000)
        window.append(8_000)

        assertEquals(17_000L, window.moveTo(index = 4, offsetMs = 1_000))
        assertEquals(5_000L, window.moveTo(index = 5, offsetMs = 3_000))
        assertEquals(6, window.next)
        assertEquals(0L, window.moveTo(index = 6, offsetMs = 500))
    }

    @Test fun `seeking outside the prepared window starts a new window at the seek position`() {
        val window = PreparedNarrationWindow(start = 4)
        window.append(10_000)
        assertEquals(0L, window.moveTo(index = 10, offsetMs = 300))
        assertEquals(10, window.next)

        window.append(7_000)
        assertEquals(0L, window.moveTo(index = 3, offsetMs = 0))
        assertEquals(3, window.next)
    }
}
