package space.linuxct.glyphworks.screens.ambient

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusKind.AIRPLANE
import space.linuxct.glyphworks.core.PhoneStatusKind.FLASHLIGHT
import space.linuxct.glyphworks.core.PhoneStatusKind.HOTSPOT
import space.linuxct.glyphworks.core.PhoneStatusKind.RINGER
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.RingerStatus
import space.linuxct.glyphworks.screens.PhoneStatusRenderer

class PhoneStatusOverlaysTest {
    @Test
    fun `initial samples and unavailable states are not announced as changes`() {
        val h = TestHarness()
        val ambient = AmbientScreen()
        h.mode(RINGER, PhoneStatusOverlayMode.CHANGES)
        ambient.onActivate(h.context)
        val background = h.lastFrame()

        h.phoneStatus = PhoneStatusSnapshot(ringer = RingerStatus.SOUND)
        h.scheduler.tick()
        assertArrayEquals(background, h.lastFrame())

        h.phoneStatus = h.phoneStatus.copy(ringer = RingerStatus.VIBRATE)
        h.scheduler.tick()
        assertArrayEquals(h.art(RINGER), h.lastFrame())
        h.phoneStatus = h.phoneStatus.copy(ringer = null)
        h.scheduler.tick()
        assertArrayEquals(background, h.lastFrame())
    }

    @Test
    fun `simultaneous changes queue before persistent indicators and clear to the background`() {
        val h = TestHarness(25)
        val ambient = AmbientScreen()
        h.mode(AIRPLANE, PhoneStatusOverlayMode.WHILE_ON)
        h.mode(HOTSPOT, PhoneStatusOverlayMode.WHILE_ON)
        h.mode(FLASHLIGHT, PhoneStatusOverlayMode.BOTH)
        h.mode(RINGER, PhoneStatusOverlayMode.CHANGES)
        h.phoneStatus = PhoneStatusSnapshot(ringer = RingerStatus.SOUND, airplane = true, hotspot = true, flashlight = false)
        ambient.onActivate(h.context)
        assertArrayEquals(h.art(HOTSPOT), h.lastFrame())

        h.phoneStatus = h.phoneStatus.copy(flashlight = true, ringer = RingerStatus.SILENT)
        h.scheduler.tick(20)
        assertArrayEquals(h.art(FLASHLIGHT), h.lastFrame())
        h.scheduler.tick(13)
        assertArrayEquals(h.art(RINGER), h.lastFrame())
        h.scheduler.tick(33)
        assertArrayEquals(h.art(FLASHLIGHT), h.lastFrame())

        h.phoneStatus = h.phoneStatus.copy(flashlight = false)
        h.scheduler.tick(20)
        assertArrayEquals(h.art(FLASHLIGHT), h.lastFrame())
        h.scheduler.tick(13)
        assertArrayEquals(h.art(HOTSPOT), h.lastFrame())
        h.phoneStatus = h.phoneStatus.copy(hotspot = false)
        h.scheduler.tick()
        assertArrayEquals(h.art(AIRPLANE), h.lastFrame())
        h.phoneStatus = h.phoneStatus.copy(airplane = false)
        h.scheduler.tick()
        assertFalse(h.art(AIRPLANE).contentEquals(h.lastFrame()))
    }

    @Test
    fun `charging wins and an old change is not replayed after it stops`() {
        val h = TestHarness()
        val ambient = AmbientScreen()
        h.mode(RINGER, PhoneStatusOverlayMode.CHANGES)
        h.phoneStatus = PhoneStatusSnapshot(ringer = RingerStatus.SOUND)
        ambient.onActivate(h.context)
        val background = h.lastFrame()
        h.battery.charging = true
        h.phoneStatus = h.phoneStatus.copy(ringer = RingerStatus.SILENT)
        h.scheduler.tick(2)
        assertFalse(h.art(RINGER).contentEquals(h.lastFrame()))
        h.scheduler.tick(125)
        h.battery.charging = false
        h.scheduler.tick()
        assertArrayEquals(background, h.lastFrame())
    }

    private fun TestHarness.mode(kind: PhoneStatusKind, mode: PhoneStatusOverlayMode) =
        prefs.putInt(kind.overlayPreferenceKey(), mode.ordinal)

    private fun TestHarness.art(kind: PhoneStatusKind) =
        PhoneStatusRenderer.render(size, kind, phoneStatus, clock.elapsed)
}
