package space.linuxct.glyphworks.toyengine

import android.app.Application
import android.provider.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.CellularStatus
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusPort
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.WifiStatus
import space.linuxct.glyphworks.screens.PortToyData
import space.linuxct.glyphworks.util.AndroidPhoneStatusPort
import java.util.concurrent.TimeUnit

private fun TestHarness.withPhone(phone: PhoneStatusPort) = with(ports) {
    Ports(clock, random, battery, speed, spectrum, azimuth, shake, tilt, incline, light,
        connectivity, location, timer, design, weather = weather, phoneStatus = phone)
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidFirstPhoneReadingTest {
    @Test fun `preview waits for the main handler on first use and after idle expiry`() = runTest {
        val app = RuntimeEnvironment.getApplication()
        val ports = TestHarness().withPhone(AndroidPhoneStatusPort(app))
        for (enabled in listOf(false, true)) {
            Settings.Global.putInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, if (enabled) 1 else 0)
            val value = async { PortToyData.preview(ports, "airplane") }
            runCurrent()
            assertFalse(value.isCompleted)
            ShadowLooper.idleMainLooper()
            assertEquals(enabled, value.await())
            ShadowLooper.idleMainLooper(11, TimeUnit.SECONDS)
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FirstPhoneReadingTest {
    private val h = TestHarness()
    private val phone = object : PhoneStatusPort {
        override val updates = MutableStateFlow(PhoneStatusSnapshot(pending = PhoneStatusKind.entries.toSet()))
        override fun snapshot() = updates.value
    }
    private val ports = h.withPhone(phone)

    @Test fun `one preview waits for its own callback and not unrelated services`() = runTest {
        val wifi = async { PortToyData.preview(ports, "wifi.connected") }
        val bars = async { PortToyData.preview(ports, "cell.bars") }
        runCurrent()
        assertFalse(wifi.isCompleted)
        assertFalse(bars.isCompleted)
        phone.updates.value = PhoneStatusSnapshot(
            wifi = WifiStatus(false, null), cellular = CellularStatus(false, "5G", null),
            pending = setOf(PhoneStatusKind.CELLULAR, PhoneStatusKind.FLASHLIGHT),
        )
        runCurrent()
        assertEquals(false, wifi.await())
        assertFalse(bars.isCompleted)
        assertEquals(false, PortToyData.preview(ports, "cell.data_enabled"))
        assertNull(PortToyData.preview(ports, "wifi.bars"))
        phone.updates.value = phone.updates.value.copy(cellular = CellularStatus(false, "5G", 3))
        assertEquals(3L, bars.await())
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun `unsupported and disabled readings need no wait and stalled callbacks are bounded`() = runTest {
        assertNull(PortToyData.preview(ports, "weather.temperature_c"))
        assertTrue(h.weather.demands.isEmpty())
        val torch = async { PortToyData.preview(ports, "flashlight") }
        val cell = async { PortToyData.preview(ports, "cell.network") }
        runCurrent()
        phone.updates.value = PhoneStatusSnapshot(pending = setOf(PhoneStatusKind.FLASHLIGHT))
        assertNull(cell.await())
        assertEquals(0L, testScheduler.currentTime)
        assertFalse(torch.isCompleted)
        advanceTimeBy(1_500)
        assertTrue(torch.isCompleted)
        assertNull(torch.await())
    }

    @Test fun `after grant a mixed preview publishes one complete first sample without activating weather`() = runTest {
        val android = "android.os.PowerManager.isPowerSaveMode"
        val requests = ToyRequests.from(Toy(code = """
            def on_start():
             signal=system_read("cell.bars",-1)
             wifi=system_read("wifi.bars",-1)
             saver=system_read("$android",True)
             outside=system_read("weather.temperature_c",-999)
        """.trimIndent()))
        var calls = 0
        val provider = LiveToyData(h.prefs, { key ->
            assertEquals(android, key)
            return@LiveToyData { calls++; false }
        }, { _, _ -> error("no web reads") }, dispatcher = StandardTestDispatcher(testScheduler),
            local = { keys -> PortToyData.previewSampler(ports, keys) })
        ToyAccess.allow(h.prefs, "mine", requests)
        requireNotNull(provider.openPreview("mine", requests)).use { live ->
            val ready = async { live.awaitFirstValues() }
            runCurrent()
            assertEquals(1, calls)
            assertNull(live.readings.value)
            phone.updates.value = PhoneStatusSnapshot(wifi = WifiStatus(true, 4), pending = setOf(PhoneStatusKind.CELLULAR))
            runCurrent()
            assertFalse(ready.isCompleted)
            assertNull(live.readings.value)
            phone.updates.value = phone.updates.value.copy(cellular = CellularStatus(true, "4G", 2))
            ready.await()
            assertEquals(mapOf("cell.bars" to 2L, "wifi.bars" to 4L, android to false), live.readings.value)
            assertEquals(1, calls)
            assertTrue(h.weather.demands.isEmpty())
        }
    }

    @Test fun `playback on_start does not capture fallback before signal callback`() {
        val toy = Toy(code = "def on_start():\n bars=system_read(\"cell.bars\",-1)")
        val data = PortToyData(ports, "mine", ToyRequests.from(toy))
        val runtime = ToyRuntime(toy, ToyClock { 0L }, data = data)
        try {
            runtime.start()
            assertFalse(runtime.vars.containsKey("bars"))
            phone.updates.value = PhoneStatusSnapshot(cellular = CellularStatus(true, "5G", 5))
            runtime.advance()
            assertEquals(5L, runtime.vars["bars"])
        } finally {
            runtime.close()
        }
    }
}
