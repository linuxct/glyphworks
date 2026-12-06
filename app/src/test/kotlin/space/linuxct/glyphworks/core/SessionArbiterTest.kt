package space.linuxct.glyphworks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.key.KeyActionRouter

class SessionArbiterTest {
    private class Toy : GlyphScreen {
        override val id = "clock"
        override val interactive = true
        var activations = 0
        var stops = 0
        var presses = 0
        override fun onActivate(ctx: ScreenContext) {
            activations++
            var level = 0
            ctx.scheduler.setTicker(500) { ctx.pushFrame(IntArray(ctx.size * ctx.size) { ++level }) }
        }
        override fun onDeactivate() { stops++ }
        override fun onEvent(event: String) { if (event == Events.CHANGE) presses++ }
    }

    private class Lease(val firstFrameDelivered: () -> Unit) : MatrixLease {
        var releaseImmediate: Boolean? = null
        var frames = 0
        override fun pushFrame(frame: IntArray) { frames++ }
        override fun release(immediate: Boolean) { releaseImmediate = immediate }
    }

    private class Fixture(timeout: Int? = 10) {
        val h = TestHarness(size = 25)
        val toy = Toy()
        val leases = mutableListOf<Lease>()
        val sensorTransitions = mutableListOf<Boolean>()
        lateinit var arbiter: SessionArbiter
        val manager = ScreenManager(listOf(toy), h.prefs, h.ports, h.scheduler, h.size) { arbiter.pushFrame(it) }
        val router: KeyActionRouter
        init {
            timeout?.let { h.prefs.putInt(PrefKeys.TOY_TIMEOUT, it) }
            arbiter = SessionArbiter(true, { Lease(it).also(leases::add) }, h.scheduler, manager, h.prefs) {
                sensorTransitions += it
            }
            router = KeyActionRouter(arbiter, manager, h.scheduler, h.prefs)
        }
        fun bind() = arbiter.setToyBound(true)
        fun advance(ms: Long) = h.scheduler.advanceTime(ms)
        fun setting(seconds: Int) {
            h.prefs.putInt(PrefKeys.TOY_TIMEOUT, seconds)
            arbiter.onTimeoutChanged()
        }
    }

    @Test fun `unset timeout preserves direct fallback and continuous toy rendering`() = with(Fixture(null)) {
        arbiter.revive()
        bind()
        advance(600_000)
        arbiter.setToyBound(false)
        assertTrue(manager.sessionLive)
        assertNull(leases.single().releaseImmediate)
        assertEquals(listOf(true), sensorTransitions)
        h.prefs.putBoolean(PrefKeys.MASTER_TOGGLE, false)
        arbiter.revive()
        assertFalse(manager.sessionLive)
        assertEquals(false, leases.single().releaseImmediate)
    }

    @Test fun `visible interval starts with delivery and keepalives and animation cannot prolong it`() = with(Fixture()) {
        h.prefs.putBoolean(PrefKeys.MASTER_TOGGLE, false) // Phone (3): no captured Essential Key required.
        arbiter.revive()
        assertFalse(manager.sessionLive)
        bind()
        val first = leases.single()
        assertEquals(1, first.frames)
        advance(12_000) // The SDK isn't ready; an ordinary ten-second deadline would already have fired.
        first.firstFrameDelivered()
        advance(9_000)
        arbiter.setToyBound(true)
        arbiter.revive()
        manager.dispatchGlyphEvent(Events.AOD)
        h.scheduler.tick() // 500 ms of animation, not an interaction.
        assertTrue(manager.sessionLive)
        advance(500)
        assertEquals(true, first.releaseImmediate)
        assertEquals(1, toy.stops)
        assertNull(h.scheduler.tickerInterval)
        assertEquals(listOf(true, false), sensorTransitions)
        arbiter.revive()
        manager.dispatchGlyphEvent(Events.AOD)
        assertFalse(manager.sessionLive)
        assertTrue(arbiter.toyBound)
    }

    @Test fun `both keys wake without triggering an action and subsequent input extends visibility`() = with(Fixture()) {
        bind()
        leases.last().firstFrameDelivered()
        advance(10_000)
        router.glyphButtonChange()
        assertTrue(manager.sessionLive)
        assertEquals(0, toy.presses)
        leases.last().firstFrameDelivered()
        advance(9_000)
        router.glyphButtonChange()
        advance(9_999)
        assertTrue(manager.sessionLive)
        assertEquals(1, toy.presses)
        advance(1)
        router.firstPress()
        router.execute(1)
        assertTrue(manager.sessionLive)
        assertEquals(1, toy.presses)
        router.firstPress()
        router.execute(1)
        assertEquals(2, toy.presses)
    }

    @Test fun `unbind yields to another toy and stale first delivery cannot shorten a new bind`() = with(Fixture()) {
        bind()
        val old = leases.single()
        arbiter.setToyBound(false)
        arbiter.revive() // Capture is enabled but must not immediately take DIRECT ownership.
        assertFalse(manager.sessionLive)
        assertEquals(true, old.releaseImmediate)
        bind()
        old.firstFrameDelivered()
        advance(11_000)
        assertTrue(manager.sessionLive)
        leases.last().firstFrameDelivered()
        advance(10_000)
        assertFalse(manager.sessionLive)
        arbiter.setToyBound(false)
        bind()
        assertTrue(manager.sessionLive)
    }

    @Test fun `an unavailable SDK does not keep a bound toy rendering forever`() = with(Fixture()) {
        bind()
        advance(30_000)
        assertFalse(manager.sessionLive)
        assertEquals(true, leases.single().releaseImmediate)
        leases.single().firstFrameDelivered()
        assertFalse(manager.sessionLive)
    }

    @Test fun `changing duration replaces the deadline and Never wakes the still-selected toy`() = with(Fixture()) {
        bind()
        leases.single().firstFrameDelivered()
        advance(9_000)
        setting(60)
        advance(59_999)
        assertTrue(manager.sessionLive)
        advance(1)
        assertFalse(manager.sessionLive)
        setting(30)
        assertFalse(manager.sessionLive)
        setting(0)
        assertTrue(manager.sessionLive)
        leases.last().firstFrameDelivered()
        advance(600_000)
        assertTrue(manager.sessionLive)
    }

    @Test fun `captured key can explicitly start a direct session without a system bind`() = with(Fixture()) {
        arbiter.revive()
        assertFalse(manager.sessionLive)
        router.firstPress()
        router.execute(1)
        assertTrue(manager.sessionLive)
        assertFalse(arbiter.toyBound)
        leases.single().firstFrameDelivered()
        advance(10_000)
        assertFalse(manager.sessionLive)
        arbiter.revive()
        assertFalse(manager.sessionLive)
    }
    @Test fun `manual off releases immediately and only a settings change restores the toy`() = with(Fixture()) {
        bind()
        val first = leases.single()
        first.firstFrameDelivered()
        setting(PrefKeys.TOY_MANUALLY_OFF)
        assertEquals(true, first.releaseImmediate)
        assertEquals(listOf(true, false), sensorTransitions)
        arbiter.setToyBound(false)
        bind()
        arbiter.revive()
        router.glyphButtonChange()
        router.firstPress()
        router.execute(1)
        arbiter.setPreviewActive(true)
        manager.pushLivePreview(IntArray(625) { 127 })
        arbiter.setPreviewActive(false)
        advance(600_000)
        assertEquals(1, leases.size)
        assertFalse(manager.sessionLive)
        setting(10)
        assertTrue(manager.sessionLive)
        leases.last().firstFrameDelivered()
        advance(10_000)
        assertFalse(manager.sessionLive)
    }

    @Test fun `saved off on cold launch blocks alarm frames and preview until explicitly enabled`() =
        with(Fixture(PrefKeys.TOY_MANUALLY_OFF)) {
            var finished = 0
            arbiter.revive()
            bind()
            arbiter.setPreviewActive(true)
            arbiter.showAlarmIfIdle(4000, { error("alarm must stay dark") }, { finished++ })
            assertEquals(1, finished)
            assertTrue(leases.isEmpty())
            setting(0)
            assertTrue(manager.sessionLive)
            arbiter.setPreviewActive(false)
            assertTrue(manager.sessionLive)
        }

    @Test fun `manual off interrupts an already visible timer alarm exactly once`() = with(Fixture()) {
        val alarm = Lease {}
        var finished = 0
        arbiter.showAlarmIfIdle(4000, { alarm }, { finished++ })
        assertEquals(0, finished)
        setting(PrefKeys.TOY_MANUALLY_OFF)
        assertEquals(true, alarm.releaseImmediate)
        advance(4000)
        assertEquals(1, finished)
        assertTrue(leases.isEmpty())
    }


    @Test fun `editor preview outlives timeout but closing it does not flash or wake a sleeping toy`() = with(Fixture()) {
        bind()
        leases.single().firstFrameDelivered()
        advance(10_000)
        arbiter.setPreviewActive(true)
        val preview = leases.last()
        assertEquals(0, preview.frames)
        manager.pushLivePreview(IntArray(25 * 25) { 127 })
        preview.firstFrameDelivered()
        advance(120_000)
        assertTrue(manager.livePreviewActive)
        assertNull(preview.releaseImmediate)
        arbiter.setPreviewActive(false)
        assertFalse(manager.sessionLive)
        assertEquals(1, preview.frames)
        assertEquals(1, toy.activations)
        assertEquals(true, preview.releaseImmediate)
    }
}
