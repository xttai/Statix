package game.overlay

import org.junit.Assert.*
import org.junit.Test

class FramesTest {
    @Test
    fun ignoreRefreshAndInvalidRows() {
        assertNull(frameRate(listOf("6944444", "0 0 0", "1 9223372036854775807 2"), 2000000000L))
    }

    @Test
    fun rejectStale() {
        assertNull(frameRate(listOf("1 1000000001 1", "2 1500000001 2"), 2000000000L))
    }

    @Test
    fun countUniquePresentations() {
        val rows = (1..51).map { "1 " + (1000000000L + it * 16000000L) + " 2" }
        assertEquals(62.5, frameRate(rows + rows, 1900000000L)!!, 0.001)
    }

    @Test
    fun exactPackageAndBlast() {
        val layer = "a SurfaceView[com.game/Main](BLAST)#2"
        assertEquals(
            listOf(layer),
            layers(
                listOf(
                    "RequestedLayerState{$layer parentId=1}",
                    "SurfaceView[com.game/Main]#1",
                    "SurfaceView[xcom.game/Main](BLAST)#3",
                ),
                "com.game",
                true,
            ),
        )
    }

    @Test
    fun legacy() {
        val old = "SurfaceView - com.game/Main#0"
        assertEquals(listOf(old), layers(listOf(old, "Background for " + old), "com.game", false))
    }

    @Test
    fun sparseCompleteWindow() {
        val rows = listOf("1 900000000 2", "1 1100000000 2", "1 1500000000 2")
        assertEquals(2.0, frameRate(rows, 2000000000L)!!, 0.0)
        assertEquals(0.0, frameRate(rows, 2500000000L)!!, 0.0)
    }

    @Test
    fun shortActiveWindow() {
        val rows = (0..10).map { "1 " + (1800000000L + it * 10000000L) + " 2" }
        assertEquals(100.0, frameRate(rows, 1900000000L)!!, 0.0)
    }

    @Test
    fun integerDisplay() {
        assertEquals("60", fpsText(59.94))
        assertEquals("144", fpsText(144.1))
    }

    @Test
    fun nestedRenderer() {
        val root = "abc SurfaceView[com.game/Main](BLAST)#4475"
        val child = "droiddeck_wayland_game#4480"
        val lines =
            listOf(
                "RequestedLayerState{$child parentId=4475 z=1}",
                "RequestedLayerState{wrong#12 parentId=44750}",
            )
        assertEquals(listOf(child), renderChildren(lines, listOf(root)))
        assertEquals(
            "60|$child",
            selectPresentation(lines, listOf(root), "com.game/Main") {
                if (it == root) analyzeFrames(listOf("6944444"), 1000000000L) else FrameSample(60.0)
            },
        )
    }

    @Test
    fun conflictingChildren() {
        val lines = listOf("a#2 parentId=1", "b#3 parentId=1")
        assertTrue(
            selectPresentation(lines, listOf("root#1"), "app") {
                    if (it == "root#1") FrameSample() else FrameSample(30.0)
                }
                .startsWith("多个")
        )
    }

    @Test
    fun idleOnlyAfterValidFrames() {
        val h = LayerHistory()
        val empty = listOf("6944444")
        assertNull(h.sample("game", empty, 1000000000L).rate)
        h.sample("game", listOf("1 1900000000 2"), 2000000000L)
        assertEquals(0.0, h.sample("game", empty, 3100000000L).rate!!, 0.0)
        assertNull(h.sample("other", empty, 3100000000L).rate)
        assertNull(h.sample("game", listOf("Permission denied"), 4200000000L).rate)
    }

    @Test
    fun idleParentMustNotHideGame() {
        assertEquals(
            "60|child#2",
            selectPresentation(listOf("child#2 parentId=1"), listOf("parent#1"), "app") {
                if (it == "parent#1") FrameSample(0.0) else FrameSample(60.0)
            },
        )
    }
}
