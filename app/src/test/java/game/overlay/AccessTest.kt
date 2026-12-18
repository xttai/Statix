package game.overlay

import org.junit.Assert.*
import org.junit.Test

class AccessTest {
    @Test
    fun privilegedProgramOnlyQueries() {
        assertFalse(readOnlyProgram.contains('>'))
        assertFalse(readOnlyProgram.contains("§"))
        assertFalse(
            Regex(
                    """\b(chmod|chown|setprop|setenforce|mount|rm|tee|eval|sysctl|settings|reset|stop|start)\b"""
                )
                .containsMatchIn(readOnlyProgram)
        )
        assertTrue(readOnlyProgram.contains("SurfaceFlinger --latency \"\$layer\""))
    }

    @Test
    fun followsFocusedWindow() {
        val rows =
            listOf(
                "RequestedLayerState{abc com.game/com.game.Main#42 parentId=7}",
                "RequestedLayerState{VRI-com.game/com.game.Main#43 parentId=42}",
                "VRI-other.app/other.Main#13",
            )
        assertEquals(
            listOf("VRI-com.game/com.game.Main#43"),
            foregroundLayers(rows, "com.game/com.game.Main", "abc", true),
        )
        assertTrue(foregroundLayers(rows, "unknown.app/Activity", "xyz", true).isEmpty())
    }

    @Test
    fun surfaceBeforeMainWindow() {
        val layer = "SurfaceView[com.game/Main](BLAST)#2"
        assertEquals(
            listOf(layer),
            foregroundLayers(listOf("VRI-com.game/Main#1", layer), "com.game/Main", "abc", true),
        )
    }

    @Test
    fun invalidRequestCannotReachBackend() {
        assertEquals(
            "仅支持自动识别",
            FrameReader.frames("a; id") { _, _, _ -> error("Unexpected query") },
        )
    }

    @Test
    fun staleRowsAndPartialBuffers() {
        assertNull(frameRate(listOf("1 1 2", "junk", "1 200000001 2"), 210000001))
        assertNull(frameRate(listOf("1 1000000001 2", "1 1600000000 2"), 1500000000))
    }
}
