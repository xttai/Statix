package game.overlay

import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test

class DockingTest {
    private fun settings(vararg pairs: Pair<String, String>) =
        preferencesOf(*pairs.map { (k, v) -> stringPreferencesKey(k) to v }.toTypedArray())

    @Test
    fun onlyCustomDockRespondsToDraggingWhenUnlocked() {
        for (align in listOf("auto", "left", "center", "right", "custom")) {
            val docked = settings("dock" to "1", "dockAlign" to align)
            assertEquals(align != "custom", docked.passTouches())
            assertTrue(settings("dock" to "1", "dockAlign" to align, "lock" to "1").passTouches())
        }
        assertFalse(settings("dock" to "0", "dockAlign" to "custom").customDock())
        assertFalse(settings("dock" to "0", "dockAlign" to "auto").passTouches())
        assertTrue(settings("dock" to "0", "lock" to "1").passTouches())
    }

    @Test
    fun portraitLandscapeAndUndockedPositionsAreIndependent() {
        val bounds = DockBounds(450, 960, 2)
        val portrait = DockPoint("1", 17, 3)
        val landscape = DockPoint("2", 440, 11)
        val p = settings(*portrait.settings(), *landscape.settings(), "x1" to "41", "y1" to "97")
        assertEquals(portrait, bounds.position(p, "1"))
        assertEquals(landscape, bounds.position(p, "2"))
        assertEquals(41, p.num("x1", 0))
        assertEquals(97, p.num("y1", 0))
        assertEquals(DockPoint("1", 225, 2), bounds.center("1"))
        assertEquals(bounds.center("1"), bounds.position(emptyPreferences(), "1"))
    }

    @Test
    fun clampAfterDisplayOrScaleChange() {
        val p = settings("dockX1" to "10000", "dockY1" to "-500")
        val frame = DockFrame(1080, 2300, 82)
        val strip = frame.strip(p, 3f)
        val bounds = frame.bounds(strip)
        val point = bounds.position(p, "1")
        assertEquals(frame.width, point.x + strip.width)
        assertEquals(frame.height, bounds.maxY + strip.height)
        assertEquals(0, point.y)
        assertTrue(strip.height in 1..78)
        assertEquals(DockPoint("1", 0, 0), DockBounds(0, 0, 2).position(p, "1"))
    }

    @Test
    fun customRangeExtendsPastBothPresetMargins() {
        val frame = DockFrame(3200, 2000, 92)
        val p = initialSettings(emptyPreferences())
        val strip = frame.strip(p, 2.75f)
        val bounds = frame.bounds(strip)
        assertEquals(0, bounds.position(settings("dockX2" to "0"), "2").x)
        assertEquals(3200 - strip.width, bounds.maxX)
        assertTrue(bounds.maxX > dockPosition(308, 2892, strip.width, 1600, 83, "right"))
        assertEquals((92 - strip.height) / 2, bounds.center("2").y)
    }
}
