package game.overlay

import android.os.BatteryManager
import androidx.datastore.preferences.core.*
import org.junit.Assert.*
import org.junit.Test

class SettingsTest {
    @Test
    fun defaults() {
        val fresh = initialSettings(emptyPreferences())
        assertEquals(50, fresh.num("opacity", DEFAULT_OPACITY))
        assertEquals(100, fresh.overlaySize())
        assertEquals(-1, fresh.overlayAccent())
        assertNotEquals("1", fresh.str("developer"))
        assertEquals(listOf(3, 4, 5, 6), items.indices.filter { fresh.str("hide$it") != "1" })
    }

    @Test
    fun upgrade() {
        val prev =
            preferencesOf(stringPreferencesKey("font") to "9", stringPreferencesKey("hide2") to "1")
        val next = initialSettings(prev)
        assertEquals("1", next.str("hide2"))
        assertEquals("", next.str("hide0"))
        assertEquals(75, next.overlaySize())
        assertNull(next[stringPreferencesKey("font")])
    }

    @Test
    fun signs() {
        assertEquals("+3.25", signedPower("3.25", BatteryManager.BATTERY_STATUS_CHARGING, 1))
        assertEquals("-3.25", signedPower("3.25", BatteryManager.BATTERY_STATUS_DISCHARGING, 0))
        assertEquals("-3.25", signedPower("3.25", BatteryManager.BATTERY_STATUS_DISCHARGING, 1))
        assertNull(signedPower("3.25", BatteryManager.BATTERY_STATUS_FULL, 1))
        assertEquals("0.00", signedPower("0.00", BatteryManager.BATTERY_STATUS_FULL, 1))
    }

    @Test
    fun retiredModeDoesNotElevate() {
        val key = stringPreferencesKey("adb")
        val old =
            initialSettings(preferencesOf(key to "1", stringPreferencesKey("initialized") to "1"))
        assertNull(old[key])
        assertEquals("0", old.str("mode"))
        assertEquals("root", initialSettings(preferencesOf(key to "root")).str("mode"))
    }

    @Test
    fun brandDefaults() {
        val fresh = initialSettings(emptyPreferences())
        assertEquals(BRAND_TONE, fresh.toneId())
        assertEquals(0xFFFE8C01.toInt(), fresh.tone(true))
        assertEquals(-1, fresh.overlayAccent())
        val custom = preferencesOf(stringPreferencesKey("tone") to "1")
        assertEquals(0xFFC1A6FF.toInt(), custom.tone(true))
    }

    @Test
    fun statusBarPlacement() {
        val x = dockPosition(308, 2892, 883, 1600, 83, "auto")
        assertTrue(x > 1682 && x + 883 <= 2892)
        assertEquals(308, dockPosition(308, 2892, 883, 1600, 83, "left"))
        assertEquals(2009, dockPosition(308, 2892, 883, 1600, 83, "right"))
        assertEquals(1158, dockPosition(308, 2892, 883, 1600, 83, "center"))
        assertEquals(200, dockPosition(200, 800, 600, 500, 80, "auto"))
    }
}
