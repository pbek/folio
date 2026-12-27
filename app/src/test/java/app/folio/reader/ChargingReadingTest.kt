package app.folio.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargingReadingTest {
    @Test fun `charging status needs an actual gain before preparing narration`() {
        val start = ChargingReading(chargeUah = 3_000_000, full = false)
        assertFalse(start.confirmsSupplySince(start, 90_000))
        assertFalse(start.copy(chargeUah = 2_998_000).confirmsSupplySince(start, 90_000))
        assertTrue(start.copy(chargeUah = 3_002_000).confirmsSupplySince(start, 10_000))
    }

    @Test fun `a full battery needs a stable charge`() {
        val full = ChargingReading(chargeUah = 5_000_000, full = true)
        assertFalse(full.confirmsSupplySince(full, 29_999))
        assertTrue(full.confirmsSupplySince(full, 30_000))
        assertFalse(full.confirmsSupplySince(full.copy(full = false), 30_000))
        assertFalse(full.copy(chargeUah = 4_998_000).confirmsSupplySince(full, 30_000))
    }
}
