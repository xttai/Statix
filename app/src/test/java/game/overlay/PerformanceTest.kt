package game.overlay

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PerformanceTest {
    private val d = MonitorData("60", "FPS", true, 1, "src", null, "FPS", 1)

    @Test
    fun skipTimestampOnlyChanges() {
        val before = mapOf(2 to d)
        assertFalse(displayChanged(before, mapOf(2 to d.copy(timestamp = 2, tick = 2))))
        assertTrue(displayChanged(before, mapOf(2 to d.copy(available = false))))
        assertTrue(displayChanged(before, mapOf(2 to d.copy(value = "59"))))
        assertTrue(displayChanged(before, emptyMap()))
    }

    @Test
    fun readFreshNodes() {
        val file = File.createTempFile("node", "txt")
        try {
            file.writeText("1234567\n")
            assertEquals(1234567L, file.number())
            file.writeText("9\n")
            assertEquals(9L, file.number())
            file.writeText("invalid")
            assertNull(file.number())
        } finally {
            file.delete()
        }
    }
}
