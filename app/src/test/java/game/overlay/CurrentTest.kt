package game.overlay

import org.junit.Assert.*
import org.junit.Test

class CurrentTest {
    @Test
    fun convert() {
        assertEquals("4.80", batteryWatts(1200000, 4000))
        assertEquals("4.80", batteryWatts(-1200000, 4000))
        assertEquals("0.00", batteryWatts(0, 4000))
        assertEquals("<0.01", batteryWatts(200, 4000))
        assertNull(batteryWatts(Int.MIN_VALUE, 4000))
        assertNull(batteryWatts(1200000, -1))
    }

    @Test
    fun migrate() {
        assertEquals(listOf(5, 4, 6, 3, 2, 1, 0), moduleOrder("543210"))
        assertEquals(listOf(6, 5, 4, 3, 2, 1, 0), moduleOrder("6543210"))
    }
}
