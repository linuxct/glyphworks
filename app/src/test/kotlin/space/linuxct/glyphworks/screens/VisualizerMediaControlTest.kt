package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.Events
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.RenderScheduler
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.screens.ambient.AmbientScreen
import space.linuxct.glyphworks.screens.ambient.BackgroundRenderers

class VisualizerMediaControlTest {
    private val loud = FloatArray(13) { 0.8f }
    private val quiet = FloatArray(13) { VisualizerScreen.SILENCE_THRESHOLD }

    @Test fun `standalone works on a silent frame but only once per opted-in toy action`() {
        val h = TestHarness()
        val manager = h.manager(listOf(VisualizerScreen()))
        h.spectrum.values = quiet
        manager.startSession()
        assertArrayEquals(VisualizerScreen.renderIdlePattern(h.size), h.output.last())
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(0, h.mediaClicks)

        h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
        manager.dispatchGlyphEvent(Events.ACTION_DOWN)
        manager.dispatchGlyphEvent(Events.ACTION_UP)
        manager.dispatchGlyphEvent(Events.SHAKE)
        manager.dispatchGlyphEvent(Events.AOD)
        assertTrue(h.prefs.getBoolean(PrefKeys.VISUALIZER_AOD_HINT, false))
        assertEquals(0, h.mediaClicks)
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
        h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, false)
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
    }

    @Test fun `unrelated toy picker and live editor do not control playback`() {
        val h = TestHarness()
        h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
        val manager = h.manager(listOf(ClockScreen(), VisualizerScreen()))
        manager.selectScreen("clock")
        manager.startSession()
        manager.dispatchGlyphEvent(Events.CHANGE)
        manager.enterMenu()
        manager.menuNext()
        assertEquals("visualizer", manager.currentScreen().id)
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(0, h.mediaClicks)
        manager.commitMenu()
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
        manager.beginLivePreview()
        manager.pushLivePreview(IntArray(h.size * h.size))
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
        manager.endLivePreview()
        manager.stopSession()
        manager.dispatchGlyphEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
    }

    @Test fun `Ambient uses the last rendered layer rather than audio sampled during a press`() {
        val h = TestHarness()
        h.prefs.putString(PrefKeys.AMBIENT_BACKGROUNDS, "text_clock,connection")
        h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
        h.prefs.putBoolean(PrefKeys.AMBIENT_USE_MUSIC, true)
        val screen = AmbientScreen()
        h.spectrum.values = loud
        screen.onActivate(h.context)
        assertArrayEquals(VisualizerScreen.renderFrame(h.size, loud, 0), h.lastFrame())

        h.spectrum.values = quiet // The music frame is still on the panel.
        screen.onEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
        h.scheduler.tick()
        assertArrayEquals(background(h, "text_clock"), h.lastFrame()) // The media press did not also cycle.
        screen.onEvent(Events.CHANGE)
        assertArrayEquals(background(h, "connection"), h.lastFrame())
        h.spectrum.values = loud // The next press still belongs to the displayed background.
        screen.onEvent(Events.CHANGE)
        assertEquals(1, h.mediaClicks)
        assertArrayEquals(VisualizerScreen.renderFrame(h.size, loud, 0), h.lastFrame())
        h.spectrum.values = null
        h.scheduler.tick()
        assertArrayEquals(background(h, "text_clock"), h.lastFrame())
    }

    @Test fun `turning off either switch returns Ambient presses to the background carousel immediately`() {
        for (disabled in listOf(PrefKeys.VISUALIZER_MEDIA_CONTROL, PrefKeys.AMBIENT_USE_MUSIC)) {
            val h = TestHarness()
            h.prefs.putString(PrefKeys.AMBIENT_BACKGROUNDS, "text_clock,connection")
            h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
            h.prefs.putBoolean(PrefKeys.AMBIENT_USE_MUSIC, true)
            h.spectrum.values = loud
            val screen = AmbientScreen()
            screen.onActivate(h.context)
            assertArrayEquals(VisualizerScreen.renderFrame(h.size, loud, 0), h.lastFrame())
            h.prefs.putBoolean(disabled, false) // Before the next scheduled frame.
            screen.onEvent(Events.CHANGE)
            assertEquals(0, h.mediaClicks)
            if (disabled == PrefKeys.VISUALIZER_MEDIA_CONTROL) {
                assertArrayEquals(VisualizerScreen.renderFrame(h.size, loud, 0), h.lastFrame())
                h.spectrum.values = quiet
                h.scheduler.tick()
            }
            assertArrayEquals(background(h, "connection"), h.lastFrame())
        }
    }

    @Test fun `reactivated Ambient cannot reuse a displayed music frame from its previous activation`() {
        val h = TestHarness()
        val screen = AmbientScreen()
        h.prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
        h.spectrum.values = loud
        screen.onActivate(h.context)
        screen.onDeactivate()
        screen.onEvent(Events.CHANGE)
        h.spectrum.values = null
        // The real scheduler posts its first tick. A queued key can arrive before that callback.
        val posted = object : RenderScheduler by h.scheduler {
            override fun setTicker(intervalMs: Long, tick: () -> Unit) { h.scheduler.postDelayed(1, tick) }
        }
        screen.onActivate(ScreenContext(h.size, h.prefs, h.ports, posted) { h.frames += it })
        screen.onEvent(Events.CHANGE)
        assertEquals(0, h.mediaClicks)
        assertArrayEquals(background(h, "text_clock"), h.lastFrame())
    }

    private fun background(h: TestHarness, id: String) = BackgroundRenderers.create(id).render(h.context, h.clock.now)
}
