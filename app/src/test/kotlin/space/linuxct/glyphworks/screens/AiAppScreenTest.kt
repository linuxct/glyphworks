package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.FakeClock
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.ambient.AmbientAiApp
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.screens.ambient.AmbientAiAppIcons
import space.linuxct.glyphworks.screens.ambient.AmbientScreen

class AiAppScreenTest {
    @Test
    fun `blank until opted in and clears after leaving a supported app`() {
        for (size in listOf(13, 25)) {
            val h = TestHarness(size)
            h.prefs.putBoolean(PrefKeys.AMBIENT_SHOW_AI_APP, true)
            h.ambientAiApp.onWindow("com.openai.chatgpt")
            AiAppScreen().onActivate(h.context)
            assertBlank(h)

            h.prefs.putBoolean(PrefKeys.AI_APP_TOY_ENABLED, true)
            h.scheduler.tick()
            assertTrue(h.lastFrame().any { it > 0 })
            assertArrayEquals(AmbientScreen().composite(h.context), h.lastFrame())

            h.ambientAiApp.onWindow("com.anthropic.claude")
            h.scheduler.tick()
            assertArrayEquals(AmbientScreen().composite(h.context), h.lastFrame())

            h.ambientAiApp.onWindow("com.android.chrome")
            h.scheduler.tick()
            assertBlank(h)
        }
    }

    @Test
    fun `Claude has a solid centre and matches the settings preview in both toys and the demo`() {
        for (size in listOf(13, 25)) {
            val h = TestHarness(size, FakeClock(now = 0))
            h.prefs.putBoolean(PrefKeys.AMBIENT_SHOW_AI_APP, true)
            h.prefs.putBoolean(PrefKeys.AI_APP_TOY_ENABLED, true)
            h.ambientAiApp.onWindow("com.anthropic.claude")
            val art = AmbientAiAppIcons.thumbnail(size, AmbientAiApp.CLAUDE)
            val centre = size / 2
            for (y in centre - 1..centre + 1) for (x in centre - 1..centre + 1) {
                assertEquals(MAX_BRIGHTNESS, art[y * size + x])
            }
            AiAppScreen().onActivate(h.context)
            val ambient = AmbientScreen()
            ToyPreview(size, h.prefs).use { demo ->
                demo.select(AI_APP_TOY_ID)
                // Claude is the second app in the demo. Sample its dim and bright frames.
                for (delta in listOf(3_000L, 500L, 500L)) {
                    demo.advance(delta)
                    h.scheduler.tick((delta / AmbientScreen.TICK_MS).toInt())
                    assertArrayEquals(h.lastFrame(), ambient.composite(h.context))
                    assertArrayEquals(h.lastFrame(), demo.frame)
                }
                assertArrayEquals(art, demo.frame)
            }
        }
    }

    @Test
    fun `initial output is blank when no app was observed`() {
        val h = TestHarness()
        h.prefs.putBoolean(PrefKeys.AI_APP_TOY_ENABLED, true)
        AiAppScreen().onActivate(h.context)
        assertBlank(h)
    }

    private fun assertBlank(h: TestHarness) = assertArrayEquals(IntArray(h.size * h.size), h.lastFrame())
}
