package space.linuxct.glyphworks.toyengine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.CellularStatus
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.core.weather.WeatherSnapshot
import space.linuxct.glyphworks.core.weather.WeatherStatus
import space.linuxct.glyphworks.matrix.Font3x5
import space.linuxct.glyphworks.matrix.MatrixCanvas
import space.linuxct.glyphworks.screens.PortToyData
import space.linuxct.glyphworks.screens.ToyScreen
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ToyDataTest {
    private val url = ToySources.RATE_URL
    private val power = "android.os.PowerManager.isPowerSaveMode"
    private val toy = Toy(code = """
        def on_start():
         if False:
          a=web_json("$url","amount",0)
        def on_tick():
         b=web_json("$url","rates.EUR",-1)
         c=system_read("$power",False)
    """.trimIndent())

    @Test fun `a phone value cannot affect the request or select another API`() {
        val invalid = listOf(
            "web_json(\"$url\"+x,\"price\",0)", "web_json(url,\"price\",0)",
            "web_json(\"$url\",x,0)", "web_json(\"$url\",\"price\",battery())",
            "system_read(method,0)", "system_read(\"$power\",x)",
            "show_number(12,3)", "show_number(2,1.5)", "show_number(3)",
        )
        for (expr in invalid) assertThrows(expr, ToyParseException::class.java) {
            ToyCode.parse("def on_start():\n x=$expr")
        }
        val paths = (0..8).joinToString("\n") { " a=web_json(\"$url\",\"x.$it\",0)" }
        assertThrows(ToyParseException::class.java) { ToyCode.parse("def on_start():\n$paths") }
        val keys = (0..16).joinToString("\n") { " a=system_read(\"android.media.AudioManager.getStreamVolume($it)\",0)" }
        assertThrows(ToyParseException::class.java) { ToyCode.parse("def on_start():\n$keys") }
    }

    @Test fun `unavailable values preserve fallback type and compatible older variable names`() {
        val code = """
            def on_start():
             system_read=42
             web_json=system_read+1
             show_number=web_json+1
             a=system_read("cell.bars",-7)
             b=system_read("date.day",False)
             c=web_json("$url","rates.EUR","no data")
        """.trimIndent()
        val rt = ToyRuntime(Toy(code = code), ToyClock { 0 }, data = DemoToyData)
        rt.start()
        assertEquals(44L, rt.vars["show_number"])
        assertEquals(4L, rt.vars["a"])
        assertEquals(false, rt.vars["b"])
        assertEquals("no data", rt.vars["c"])
        val offline = ToyRuntime(Toy(code = code), ToyClock { 0 })
        offline.start()
        assertEquals(-7L, offline.vars["a"])
        assertEquals("no data", offline.vars["c"])
        assertTrue(rt.errors.isEmpty())
    }

    @Test fun `clock follows local midnight and an offset change while signal distinguishes absent from zero`() = runTest {
        val h = TestHarness()
        h.clock.now = Instant.parse("2024-02-29T23:59:59Z").toEpochMilli()
        val data = PortToyData(h.ports, "id", ToyRequests())
        assertEquals(29L, data.read("date.day"))
        assertEquals(4L, data.read("date.weekday"))
        h.clock.now += 1_000
        assertEquals(1L, data.read("date.day"))
        assertEquals(3L, data.read("date.month"))
        assertEquals(2024L, data.read("date.year"))
        h.clock.utcOffsetMin = -60
        assertEquals(29L, data.read("date.day"))
        assertNull(data.read("cell.bars"))
        h.phoneStatus = PhoneStatusSnapshot(cellular = CellularStatus(false, "4G", 0))
        assertEquals(0L, data.read("cell.bars"))
        assertEquals(false, data.read("cell.data_enabled"))
        assertEquals(0L, PortToyData.preview(h.ports, "cell.bars"))
        assertEquals(false, PortToyData.preview(h.ports, "cell.data_enabled"))
        h.weather.value = WeatherSnapshot(WeatherStatus.READY, -5.0)
        assertEquals(-5.0, PortToyData.preview(h.ports, "weather.temperature_c"))
        data.close()
        assertTrue(h.weather.demands.isEmpty())
    }

    @Test fun `live weather activates location only for the life of the toy and stops on stop or deselection`() {
        val h = TestHarness()
        val sample = ToySamples.all().first { it.name == "Local Weather (°C)" }.toy
        val s = ToyScreen("toy:weather") { sample.copy(code = sample.code + "\ndef on_press():\n stop()") }
        s.onActivate(h.context)
        val unavailable = h.lastFrame()
        assertEquals(listOf(true), h.weather.demands)
        h.weather.value = WeatherSnapshot(WeatherStatus.READY, -5.0)
        h.scheduler.tick(20)
        assertFalse(unavailable.contentEquals(h.lastFrame()))
        h.weather.value = WeatherSnapshot(WeatherStatus.NO_PERMISSION)
        h.scheduler.tick(20)
        assertArrayEquals(unavailable, h.lastFrame())
        s.onEvent(space.linuxct.glyphworks.core.Events.CHANGE)
        assertEquals(listOf(true, false), h.weather.demands)
        s.onEvent(space.linuxct.glyphworks.core.Events.CHANGE)
        s.onDeactivate()
        assertEquals(listOf(true, false, true, false), h.weather.demands)
    }

    @Test fun `rounded digits fit the disc and preserve decimals and negatives`() {
        for ((value, decimals, expected) in listOf(Triple(0.94366, 2, "0.94"), Triple(12.991, 2, "13.0"),
            Triple(-4.51, 0, "-5"), Triple(0.0, 0, "0"), Triple(-15.0, 0, "-15"))) {
            val canvas = MatrixCanvas(GRID)
            Font3x5.drawStringCentered(canvas, expected, 4, 100)
            val rt = ToyRuntime(Toy(code = "def on_start():\n show_number($value,$decimals)"), ToyClock { 0 })
            rt.start()
            assertArrayEquals(expected, canvas.buf, ToyScene.maskForDisplay(rt.render()))
        }
    }

    @Test fun `access is exact to the installed copy and all sources regardless of control flow`() = runTest {
        val prefs = FakePrefs()
        val sources = ToyRequests.from(toy)
        var calls = 0
        var resolves = 0
        val provider = LiveToyData(prefs, { key ->
            assertEquals(power, key)
            resolves++
            { true }
        }, { endpoint, fields ->
            assertEquals(url, endpoint)
            assertEquals(setOf("amount", "rates.EUR"), fields)
            calls++
            mapOf("rates.EUR" to 0.91)
        }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        provider.open("a", sources).close()
        ToyAccess.allow(prefs, "a", sources)
        provider.open("b", sources).close()
        for ((from, to) in listOf("EUR" to "GBP", "rates.EUR" to "rate", power to "android.media.AudioManager.isMusicActive")) {
            val changed = ToyRequests.from(toy.copy(code = toy.code.replace(from, to)))
            assertFalse(ToyAccess.allowed(prefs, "a", changed))
        }
        runCurrent()
        assertEquals(0, calls)
        assertEquals(0, resolves)
        val active = provider.open("a", sources)
        val rt = ToyRuntime(toy, ToyClock { testScheduler.currentTime }, data = active)
        try {
            rt.start()
            runCurrent()
            advanceTimeBy(100)
            rt.advance()
            assertEquals(0.91, rt.vars["b"])
            assertEquals(true, rt.vars["c"])
            assertEquals(1, calls)
            assertEquals(1, resolves)
        } finally {
            rt.close()
        }
        val reselected = provider.open("a", sources)
        runCurrent()
        assertEquals(0.91, reselected.json(url, "rates.EUR"))
        assertEquals(1, calls)
        ToyAccess.revoke(prefs, "a")
        assertNull(reselected.json(url, "rates.EUR"))
        assertNull(reselected.read(power))
        reselected.close()
        val denied = provider.open("a", sources)
        assertNull(denied.json(url, "rates.EUR"))
        advanceTimeBy(16 * 60_000)
        assertEquals(1, calls)
    }

    @Test fun `startup waits for the approved sample without losing early presses or blocking on a website`() = runTest {
        val key = "android.os.BatteryManager.getIntProperty(4)"
        val program = Toy(code = """
            def on_start():
             value=system_read("$key",-999)
             show_number(value,0)
             pending=web_json("$url","rates.EUR",-8)
            def on_press():
             pressed=value
        """.trimIndent())
        val requests = ToyRequests.from(program)
        val prefs = FakePrefs()
        val provider = LiveToyData(prefs, { { 73L } }, { _, _ -> awaitCancellation() },
            { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        val clock = ToyClock { testScheduler.currentTime }
        val denied = ToyRuntime(program, clock, data = provider.open("toy", requests))
        denied.start()
        assertEquals(-999L, denied.vars["value"])
        ToyAccess.allow(prefs, "toy", requests)
        val live = ToyRuntime(program, clock, data = provider.open("toy", requests))
        try {
            live.start()
            live.press()
            runCurrent()
            live.advance()
            assertEquals(73L, live.vars["value"])
            assertEquals(73L, live.vars["pressed"])
            assertEquals(-8L, live.vars["pending"])
            val expected = MatrixCanvas(GRID)
            Font3x5.drawStringCentered(expected, "73", 4, 100)
            assertArrayEquals(expected.buf, ToyScene.maskForDisplay(live.render()))
        } finally {
            live.close()
        }
        val delayed = ToyRuntime(program, clock, data = provider.open("toy", requests))
        delayed.start()
        delayed.close()
        runCurrent()
        delayed.advance()
        assertFalse("a closed toy must not run a pending hook", delayed.vars.containsKey("value"))
    }

    @Test fun `a stalled Android service cannot prevent a toy from starting`() {
        var time = 0L
        val data = object : ToyData by NoToyData {
            override val awaitingSystemSample = true
        }
        val delayed = ToyRuntime(Toy(code = "def on_start():\n x=system_read(\"$power\",False)"), ToyClock { time }, data = data)
        delayed.start()
        time = 1_000
        delayed.advance()
        assertEquals(false, delayed.vars["x"])
    }

    @Test fun `selected stage uses approved numbers but offline cards never borrow its session`() = runTest {
        val prefs = FakePrefs()
        val sample = Toy(code = """
            def on_start():
             x=system_read("android.media.AudioManager.getStreamVolume(3)",1)
             y=web_json("$url","amount",5)
             dot=poly((x,y))
        """.trimIndent())
        val sources = ToyRequests.from(sample)
        ToyAccess.allow(prefs, "a", sources)
        val provider = LiveToyData(prefs, { { 7L } }, { _, _ -> mapOf("amount" to 6L) },
            { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        requireNotNull(provider.openPreview("a", sources)).use { live ->
            runCurrent()
            ToyPreview(13, prefs) { id -> ToyScreen(id, live.previewData()) { sample } }.use { stage ->
                stage.select("toy:a")
                stage.advance(700)
                assertTrue(stage.frame[6 * 13 + 7] > 0)
                val card = ToyPreview.thumbnail("toy:a", 13, prefs, null) { id -> ToyScreen(id) { sample } }
                assertEquals(0, card[6 * 13 + 7])
                assertTrue(card[5 * 13 + 1] > 0)
            }
        }
    }

    @Test fun `preview joins playback in flight and loses access on revocation`() = runTest {
        val prefs = FakePrefs()
        val sources = ToyRequests.from(toy)
        val reply = CompletableDeferred<Map<String, Any>>()
        var calls = 0
        val provider = LiveToyData(prefs, { { false } }, { _, _ ->
            calls++
            reply.await()
        }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        assertNull(provider.openPreview("a", sources))
        ToyAccess.allow(prefs, "a", sources)
        assertNull(provider.openPreview("b", sources))
        for ((from, to) in listOf("EUR" to "GBP", "rates.EUR" to "bid", power to "android.media.AudioManager.isMusicActive")) {
            assertNull(provider.openPreview("a", ToyRequests.from(toy.copy(code = toy.code.replace(from, to)))))
        }
        provider.open("a", sources).use { playback ->
            runCurrent()
            requireNotNull(provider.openPreview("a", sources)).use { preview ->
                val data = preview.previewData()
                runCurrent()
                assertEquals(false, data.read(power))
                assertNull(data.json(url, "rates.EUR"))
                reply.complete(mapOf("rates.EUR" to 0.87))
                runCurrent()
                assertEquals(1, calls)
                assertEquals(0.87, playback.json(url, "rates.EUR"))
                assertEquals(0.87, data.json(url, "rates.EUR"))
                data.close()
                assertEquals(0.87, preview.previewData().json(url, "rates.EUR"))
                ToyAccess.revoke(prefs, "a")
                assertNull(data.read(power))
                assertNull(data.json(url, "rates.EUR"))
                advanceTimeBy(16 * 60_000)
                assertEquals(1, calls)
            }
        }
    }

    @Test fun `closing a preview mid fetch does not leave an empty cached result for playback`() = runTest {
        val prefs = FakePrefs()
        val sources = ToyRequests.from(toy)
        ToyAccess.allow(prefs, "a", sources)
        var calls = 0
        val provider = LiveToyData(prefs, { null }, { _, _ ->
            if (++calls == 1) awaitCancellation()
            mapOf("rates.EUR" to 0.89)
        }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        val preview = requireNotNull(provider.openPreview("a", sources))
        runCurrent()
        provider.open("a", sources).use { playback ->
            runCurrent()
            preview.close()
            runCurrent()
            assertEquals(0.89, playback.json(url, "rates.EUR"))
            assertEquals(2, calls)
        }
    }

    @Test fun `failure backs off and stopping cancels an outstanding request`() = runTest {
        val prefs = FakePrefs()
        val sources = ToyRequests.from(toy)
        ToyAccess.allow(prefs, "a", sources)
        var calls = 0
        var cancelled = false
        val provider = LiveToyData(prefs, { null }, { _, _ ->
            calls++
            if (calls == 1) emptyMap() else try { awaitCancellation() } finally { cancelled = true }
        }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        val active = provider.open("a", sources)
        advanceTimeBy(60_000L)
        assertEquals(1, calls)
        runCurrent()
        assertEquals(2, calls)
        active.close()
        runCurrent()
        assertTrue(cancelled)
    }
}
