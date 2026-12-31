package space.linuxct.glyphworks.core.ai

import android.app.Application
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.toyengine.*

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ToyAndroidApiTest {
    @get:Rule val folder = TemporaryFolder()
    private val app = RuntimeEnvironment.getApplication()
    private val metadata = object : ContextWrapper(app) {
        override fun getSystemService(name: String): Any = error("The assistant requested a live service: $name")
    }
    private val original = Toy()
    private val context = GlyphToolContext(design = TestDesigns.bellsproutOnly(), toy = original)
    private val tools = ToyAiTools(original, search = { AndroidReadIndex.load(metadata).search(it) }) {
        AndroidToyRead.members(metadata, it)
    }.build()
    private fun call(name: String, args: JsonObject) = tools.single { it.name == name }.run(args.toString(), context)
    private fun lookup(prefix: String, filter: String) = call(ToyAiTools.ANDROID, buildJsonObject {
        put("prefix", prefix)
        put("filter", filter)
    })
    private fun member(prefix: String, filter: String): JsonObject {
        val result = lookup(prefix, filter)
        assertFalse(result.json, result.isError)
        assertNull(result.toy)
        return Json.parseToJsonElement(result.json).jsonObject.getValue("members").jsonArray
            .map { it.jsonObject }.single { it.getValue("key").jsonPrimitive.content.endsWith(".$filter", ignoreCase = true) }
    }
    private fun stage(source: String) = call(ToyAiTools.CHECK, buildJsonObject { put("code", source) })
    private fun applyStaged() = call(ToyAiTools.APPLY, buildJsonObject { put("code", JsonNull) })

    @Test fun `find media volume by task and use the returned stream ID without reading the volume`() {
        val lookup = lookup("", "media volume")
        assertFalse(lookup.json, lookup.isError)
        val volume = Json.parseToJsonElement(lookup.json).jsonObject.getValue("members").jsonArray.first().jsonObject
        val stream = volume.getValue("arguments").jsonObject.entries.single { it.value.jsonPrimitive.content == "Media" }.key
        val path = "${volume.getValue("key").jsonPrimitive.content}($stream)"
        assertEquals("android.media.AudioManager.getStreamVolume(3)", path)
        val source = "def on_tick():\n show_number(system_read(\"$path\",-1),0)"
        val staged = stage(source)
        assertFalse(staged.json, staged.isError)
        assertEquals(source, applyStaged().toy?.code)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `battery lookup through generated code and an approved on_start reads a number`() = runTest {
        val lookup = lookup("", "battery remaining")
        val match = Json.parseToJsonElement(lookup.json).jsonObject.getValue("members").jsonArray.first().jsonObject
        val property = match.getValue("arguments").jsonObject.entries.single { it.value.jsonPrimitive.content.contains("Capacity") }.key
        val key = "${match.getValue("key").jsonPrimitive.content}($property)"
        assertEquals("android.os.BatteryManager.getIntProperty(4)", key)
        val code = "def on_start():\n charge=system_read(\"$key\",-999)\n show_number(charge,0)"
        val result = stage(code)
        assertFalse(result.json, result.isError)
        val toy = requireNotNull(applyStaged().toy)
        val requests = ToyRequests.from(toy)
        val prefs = FakePrefs()
        val data = LiveToyData(prefs, { AndroidToyRead.resolve(app, it)?.let { query -> query::snapshot } },
            { _, _ -> error("Unexpected website") }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        shadowOf(app.getSystemService(BatteryManager::class.java)).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 62)
        ToyAccess.allow(prefs, "battery", requests)
        val runtime = ToyRuntime(toy, ToyClock { testScheduler.currentTime }, data = data.open("battery", requests))
        try {
            runtime.start()
            runCurrent()
            runtime.advance()
            assertEquals(62L, runtime.vars["charge"])
            assertTrue(runtime.errors.toString(), runtime.errors.isEmpty())
        } finally {
            runtime.close()
        }
    }

    @Test fun `a scrolling phone model validates offline with a text fallback only`() {
        val path = "android.os.Build.MODEL"
        val source = "def on_tick():\n show_text(system_read(\"$path\",\"Unknown\"))"
        assertTrue(stage(source.replace("\"Unknown\"", "0")).isError)
        val checked = stage(source)
        assertFalse(checked.json, checked.isError)
        assertEquals(source, applyStaged().toy?.code)
    }

    @Test fun `metadata supplies signatures and chain continuations but not device values`() {
        val volume = member("android.media.AudioManager", "getstreamvolume")
        assertEquals(JsonPrimitive(true), volume["takes_int"])
        assertEquals(JsonPrimitive("int"), volume["type"])
        val model = member("android.os.Build", "MODEL")
        assertEquals(JsonPrimitive("String"), model["type"])
        assertFalse(model.toString().contains(Build.MODEL))
        val day = member("java.time.LocalDate", "getDayOfWeek")
        assertEquals(JsonPrimitive(true), day["continues"])
        val value = member(day.getValue("key").jsonPrimitive.content, "getValue")
        assertEquals(JsonPrimitive(false), value["continues"])
        assertEquals(JsonPrimitive("java.time.LocalDate.now.getDayOfWeek.getValue"), value["key"])
        assertTrue(lookup("android.media.AudioManager", "setStreamVolume").isError)
        assertTrue(lookup("android.provider.ContactsContract", "").isError)
    }

    @Test fun `a dormant invalid read cannot be applied even with null code and can be corrected`() {
        for (invalid in listOf(
            "system_read(\"android.os.PowerManager.isMadeUp\",False)",
            "system_read(\"android.os.PowerManager.isPowerSaveMode\",0)",
            "system_read(\"android.os.PowerManager.isPowerSaveMode(3)\",False)",
            "system_read(\"android.media.AudioManager.getStreamVolume\",-1)",
            "system_read(\"android.os.Build.MODEL\",False)",
            "system_read(\"java.time.LocalDate.now.getDayOfWeek\",-1)",
            "system_read(\"wifi.connected\",0)",
            "system_read(\"android.media.AudioManager.setStreamVolume(3)\",0)",
            "system_read(source,0)",
        )) {
            val checked = stage("def on_tick():\n if elapsed()>90:\n  result=$invalid")
            assertTrue(invalid, checked.isError)
            val rejected = applyStaged()
            assertTrue(invalid, rejected.isError)
            assertNull(rejected.toy)
        }
        val fixed = stage("def on_tick():\n active=system_read(\"android.os.PowerManager.isPowerSaveMode()\",False)")
        assertFalse(fixed.json, fixed.isError)
        assertNotNull(applyStaged().toy)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `prompt code survives apply and storage and updates only after approval`() = runTest {
        val power = member("android.os.PowerManager", "isPowerSaveMode").getValue("key").jsonPrimitive.content
        val source = ToyAiPrompt.androidExample + "\n" + listOf(
            "    saving = system_read(\"$power\",False)",
            "    sdk = system_read(\"android.os.Build\$VERSION.SDK_INT\",-1)",
            "    weekday = system_read(\"java.time.LocalDate.now.getDayOfWeek.getValue\",-1)",
            "    model = system_read(\"android.os.Build.MODEL\",\"\")",
        ).joinToString("\n")
        val checked = stage(source)
        assertFalse(checked.json, checked.isError)
        assertNull(checked.toy)
        val applied = applyStaged()
        assertFalse(applied.json, applied.isError)
        val store = ToyStore(folder.root)
        val id = ToyStore.newId()
        assertTrue(store.save(id, "Media volume", requireNotNull(applied.toy)))
        val saved = requireNotNull(store.load(id)).toy
        val requests = ToyRequests.from(saved)
        assertTrue(requests.needsConsent)
        val fallbackKeys = Json.parseToJsonElement(checked.json).jsonObject.getValue("preview_uses_fallback_for").jsonArray
        assertEquals(requests.customKeys, fallbackKeys.map { it.jsonPrimitive.content })
        val prefs = FakePrefs()
        val data = LiveToyData(prefs, { key -> AndroidToyRead.resolve(app, key)?.let { it::snapshot } },
            { _, _ -> error("Android reads must stay local") }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        val clock = ToyClock { testScheduler.currentTime }
        val audio = app.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 4, 0)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(true)
        fun startRuntime() = ToyRuntime(saved, clock, data = data.open(id, requests)).apply { start() }
        val denied = startRuntime()
        runCurrent()
        advanceTimeBy(100)
        denied.advance()
        assertEquals(-1L, denied.vars["volume"])
        assertEquals(false, denied.vars["saving"])
        val waiting = denied.render().copyOf()
        denied.close()
        ToyAccess.allow(prefs, id, requests)
        val live = startRuntime()
        try {
            runCurrent()
            advanceTimeBy(100)
            live.advance()
            assertTrue(live.errors.toString(), live.errors.isEmpty())
            assertEquals(4L, live.vars["volume"])
            assertFalse(waiting.contentEquals(live.render()))
            assertEquals(true, live.vars["saving"])
            assertEquals(Build.VERSION.SDK_INT.toLong(), live.vars["sdk"])
            assertTrue(live.vars["weekday"] as Long in 1L..7L)
            assertEquals(Build.MODEL, live.vars["model"])
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 6, 0)
            advanceTimeBy(1000)
            live.advance()
            assertEquals(6L, live.vars["volume"])
            ToyAccess.revoke(prefs, id)
            advanceTimeBy(100)
            live.advance()
            assertEquals(-1L, live.vars["volume"])
        } finally {
            live.close()
        }
    }
}
