package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.PrefKeys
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
    fun `initial output is blank when no app was observed`() {
        val h = TestHarness()
        h.prefs.putBoolean(PrefKeys.AI_APP_TOY_ENABLED, true)
        AiAppScreen().onActivate(h.context)
        assertBlank(h)
    }

    private fun assertBlank(h: TestHarness) = assertArrayEquals(IntArray(h.size * h.size), h.lastFrame())
}
