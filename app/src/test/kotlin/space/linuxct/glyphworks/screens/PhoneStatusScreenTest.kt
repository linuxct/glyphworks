package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.CellularStatus
import space.linuxct.glyphworks.core.PHONE_STATUS_TRANSITION_MS
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusPort
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.ScreenContext

class PhoneStatusScreenTest {
    @Test fun `airplane transitions require known previous state and use monotonic time`() {
        for (size in listOf(13, 25)) {
            val h = Fixture(size, PhoneStatusKind.AIRPLANE)
            h.screen.onActivate(h.context)
            val unknown = h.lastFrame()
            h.snapshot = PhoneStatusSnapshot(airplane = false)
            h.scheduler.tick()
            assertTrue(h.lastFrame().all { it == 0 })
            assertFalse(unknown.contentEquals(h.lastFrame()))
            h.snapshot = PhoneStatusSnapshot(airplane = true)
            h.scheduler.tick()
            assertTrue(h.lastFrame().all { it == 0 })
            h.clock.now += 5 * PHONE_STATUS_TRANSITION_MS // wall-clock jump does not complete animation
            h.scheduler.tick()
            assertTrue(h.lastFrame().all { it == 0 })
            h.scheduler.advanceTime(PHONE_STATUS_TRANSITION_MS)
            h.scheduler.tick()
            val steady = h.lastFrame()
            assertTrue(steady.any { it != 0 })
            h.snapshot = PhoneStatusSnapshot(airplane = false)
            h.scheduler.tick()
            assertArrayEquals(steady, h.lastFrame())
            h.scheduler.advanceTime(PHONE_STATUS_TRANSITION_MS)
            h.scheduler.tick()
            assertTrue(h.lastFrame().all { it == 0 })

            h.snapshot = PhoneStatusSnapshot()
            h.scheduler.tick()
            assertArrayEquals(unknown, h.lastFrame())
            h.snapshot = PhoneStatusSnapshot(airplane = true)
            h.scheduler.tick()
            assertArrayEquals(steady, h.lastFrame())
            h.screen.onDeactivate()
            assertNull(h.scheduler.tickerInterval)
            h.screen.onActivate(h.context)
            assertArrayEquals(steady, h.lastFrame())
            h.screen.onDeactivate()
        }
    }

    @Test fun `cellular marquee resets on data identity changes but not signal jitter`() {
        for (size in listOf(13, 25)) {
            val h = Fixture(size, PhoneStatusKind.CELLULAR)
            val online = CellularStatus(true, "5G", 1)
            val stronger = online.copy(bars = 4)
            val barsPhase = WeatherRenderer.HOLD_MS + WeatherRenderer.SLIDE_MS
            h.snapshot = PhoneStatusSnapshot(cellular = online)
            h.screen.onActivate(h.context)
            val network = h.lastFrame()
            h.scheduler.advanceTime(barsPhase)
            h.scheduler.tick()
            val weakBars = h.lastFrame()
            assertFalse(network.contentEquals(weakBars))
            h.snapshot = PhoneStatusSnapshot(cellular = stronger)
            h.scheduler.tick()
            assertArrayEquals(PhoneStatusRenderer.renderCellular(size, stronger, barsPhase), h.lastFrame())
            assertFalse(weakBars.contentEquals(h.lastFrame()))
            assertFalse(network.contentEquals(h.lastFrame()))

            val generationChange = stronger.copy(network = "4G")
            h.snapshot = PhoneStatusSnapshot(cellular = generationChange)
            h.scheduler.tick()
            assertArrayEquals(PhoneStatusRenderer.renderCellular(size, generationChange, 0), h.lastFrame())
            val off = generationChange.copy(dataEnabled = false)
            h.snapshot = PhoneStatusSnapshot(cellular = off)
            h.scheduler.tick()
            assertArrayEquals(PhoneStatusRenderer.renderCellular(size, off, 0), h.lastFrame())
            h.scheduler.advanceTime(barsPhase)
            h.snapshot = PhoneStatusSnapshot(cellular = off.copy(network = "5G"))
            h.scheduler.tick()
            assertArrayEquals(PhoneStatusRenderer.renderCellular(size, off, barsPhase), h.lastFrame())
            h.screen.onDeactivate()
        }
    }

    private class Fixture(size: Int, kind: PhoneStatusKind) {
        private val harness = TestHarness(size)
        var snapshot = PhoneStatusSnapshot()
        val clock = harness.clock
        val scheduler = harness.scheduler
        val screen = PhoneStatusScreen(kind)
        val context = harness.ports.let { p ->
            val ports = Ports(
                p.clock, p.random, p.battery, p.speed, p.spectrum, p.azimuth, p.shake, p.tilt, p.incline,
                p.light, p.connectivity, p.location, p.timer, p.design, phoneStatus = PhoneStatusPort { snapshot },
            )
            ScreenContext(size, harness.prefs, ports, scheduler, harness.context::pushFrame)
        }

        fun lastFrame() = harness.lastFrame()
    }
}
