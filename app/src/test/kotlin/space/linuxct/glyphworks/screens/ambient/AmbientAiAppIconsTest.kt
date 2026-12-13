package space.linuxct.glyphworks.screens.ambient

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.core.ambient.AmbientAiApp
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask

class AmbientAiAppIconsTest {
    @Test
    fun `settings show the full artwork without changing the animated frames`() {
        for (size in listOf(13, 25)) for (app in AmbientAiApp.entries) {
            val still = AmbientAiAppIcons.thumbnail(size, app)
            val animated = AmbientAiAppIcons.frame(size, app, 0)
            for (i in still.indices) {
                assertEquals(animated[i] > 0, still[i] > 0)
                assertTrue(still[i] >= animated[i])
            }
            if (app == AmbientAiApp.CHATGPT) assertTrue(still.sum() > animated.sum())
            still.fill(0)
            assertArrayEquals(animated, AmbientAiAppIcons.frame(size, app, 0))
        }
    }

    @Test
    fun `Gemini and Claude pulse without moving or blanking their outlines`() {
        for (size in listOf(13, 25)) for (app in listOf(AmbientAiApp.GEMINI, AmbientAiApp.CLAUDE)) {
            val bright = AmbientAiAppIcons.frame(size, app, 0)
            val halfway = AmbientAiAppIcons.frame(size, app, 500)
            val dim = AmbientAiAppIcons.frame(size, app, 1_000)
            assertEquals(MAX_BRIGHTNESS, bright.max())
            for (i in bright.indices) {
                assertTrue(!litOutsidePanel(bright, i, size))
                if (bright[i] > 0) {
                    assertTrue(bright[i] > halfway[i] && halfway[i] > dim[i] && dim[i] > 0)
                } else {
                    assertEquals(0, dim[i])
                    assertEquals(0, halfway[i])
                }
            }
            assertArrayEquals(bright, AmbientAiAppIcons.frame(size, app, 2_000))
        }
    }

    @Test
    fun `ChatGPT's highlight circles clockwise without changing the lit pixels`() {
        for (size in listOf(13, 25)) {
            val app = AmbientAiApp.CHATGPT
            val frames = List(4) { AmbientAiAppIcons.frame(size, app, 600L * it) }
            for ((side, frame) in frames.withIndex()) {
                var ahead = 0
                var behind = 0
                val opposite = frames[(side + 2) % 4]
                for (i in frame.indices) {
                    assertEquals(frames[0][i] > 0, frame[i] > 0)
                    assertTrue(!litOutsidePanel(frame, i, size))
                    val x = i % size - size / 2
                    val y = i / size - size / 2
                    val projection = when (side) {
                        0 -> -y
                        1 -> x
                        2 -> y
                        else -> -x
                    }
                    val gain = frame[i] - opposite[i]
                    if (projection > 0) ahead += gain else if (projection < 0) behind += gain
                }
                assertTrue("$size, side $side: the highlight should have moved across the knot", ahead > 0 && behind < 0)
            }
            assertArrayEquals(frames[0], AmbientAiAppIcons.frame(size, app, 2_400))
        }
    }

    private fun litOutsidePanel(frame: IntArray, index: Int, size: Int): Boolean =
        frame[index] > 0 && !PanelMask.contains(index % size, index / size, size)
}
