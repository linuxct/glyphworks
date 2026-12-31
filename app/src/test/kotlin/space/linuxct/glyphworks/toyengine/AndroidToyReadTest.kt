package space.linuxct.glyphworks.toyengine

import android.app.Application
import android.content.ContextWrapper
import android.os.BatteryManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AndroidToyReadTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test fun `service getters resolve without predefined method entries and track real changes`() {
        val power = app.getSystemService(PowerManager::class.java)
        val query = requireNotNull(AndroidToyRead.resolve(app, "android.os.PowerManager.isPowerSaveMode"))
        shadowOf(power).setIsPowerSaveMode(true)
        assertEquals(true, query.snapshot())
        shadowOf(power).setIsPowerSaveMode(false)
        assertEquals(false, query.snapshot())
        val audio = app.getSystemService(AudioManager::class.java)
        assertEquals(audio.getStreamMaxVolume(3).toLong(), AndroidToyRead.resolve(app, "android.media.AudioManager.getStreamMaxVolume(3)")?.snapshot())
        assertEquals(Build.VERSION.SDK_INT.toLong(), AndroidToyRead.resolve(app, "android.os.Build\$VERSION.SDK_INT")?.snapshot())
        val day = AndroidToyRead.resolve(app, "java.time.LocalDate.now.getDayOfMonth")?.snapshot() as Long
        assertTrue(day in 1..31)
    }

    @Test fun `preview and playback agree on battery numbers and missing property sentinels`() {
        val key = "android.os.BatteryManager.getIntProperty(4)"
        val battery = shadowOf(app.getSystemService(BatteryManager::class.java))
        val read = requireNotNull(AndroidToyRead.resolve(app, key))
        for (value in listOf(68, 0, 100)) {
            battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, value)
            assertEquals(value.toLong(), read.snapshot())
            assertEquals(value.toLong(), (AndroidToyRead.preview(app, key) as ReadingSample.Value).value)
        }
        battery.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, Int.MIN_VALUE)
        assertNull(read.snapshot())
        assertEquals(ReadingSample.Unavailable, AndroidToyRead.preview(app, key))
        battery.setLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER, Long.MIN_VALUE)
        assertNull(AndroidToyRead.resolve(app, "android.os.BatteryManager.getLongProperty(5)")?.snapshot())
        val restricted = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any = throw SecurityException()
        }
        assertEquals(ReadingSample.Denied, AndroidToyRead.preview(restricted, key))
        assertNull(AndroidToyRead.resolve(restricted, key))
    }

    @Test fun `invalid reads never return object handles or allow actions, paths, contacts, or app classes`() {
        for (key in listOf(
            "android.os.PowerManager.reboot", "android.os.PowerManager.getClass", "android.media.AudioManager.setStreamVolume(3)",
            "android.content.Context.getFilesDir", "java.lang.System.getProperties", "android.provider.ContactsContract.getLookupUri",
            "java.io.File.getName", "android.net.ConnectivityManager.getActiveNetwork", "android.os.PowerManager.isMadeUp",
            "android.os.Environment.getExternalStorageDirectory.getPath", "android.content.ContentResolver.query",
            "space.linuxct.glyphworks.Core.getPrefs", "android.os.PowerManager.getAndResetCounter", "android.os.Build.SERIAL.getClass",
        )) assertNull(key, AndroidToyRead.resolve(app, key))
    }
}
