package game.overlay

import org.junit.Assert.*
import org.junit.Test

class UsageTest {
    @Test
    fun noDoubleCounting() {
        assertEquals(CpuTicks(33, 88), cpuTicks("cpu 10 2 14 50 5 3 1 3 6 1"))
        assertNull(cpuTicks("cpu0 1 2 3 4"))
    }

    @Test
    fun deviceCounters() {
        assertEquals(50.0, gpuUsage(" 50  100")!!, 0.01)
        assertNull(gpuUsage("0 0"))
        assertNull(gpuUsage("Permission denied"))
        assertNull(percent(-1, 12))
        assertNull(percent(23, 22))
    }
}
