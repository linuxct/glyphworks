package space.linuxct.glyphworks.toyengine

import android.app.Application
import android.content.ContextWrapper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AndroidToyDiscoveryTest {
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getSystemService(name: String): Any = error("Discovery requested service $name")
    }

    @Test fun `browsing exposes getters and constants without obtaining the service`() {
        val power = AndroidToyRead.members(context, "android.os.PowerManager")
        assertTrue(power.any { it.key == "android.os.PowerManager.isPowerSaveMode" && !it.takesInt && !it.continues })
        assertFalse(power.any { it.key.endsWith(".getClass") || it.key.endsWith(".reboot") })
        val audio = AndroidToyRead.members(context, "android.media.AudioManager")
        assertTrue(audio.any { it.key == "android.media.AudioManager.getStreamMaxVolume" && it.takesInt })
        assertFalse(audio.any { it.key.endsWith(".setStreamVolume") || it.key.endsWith(".getProperty") })
        val constants = AndroidToyRead.members(context, "android.os.Build\$VERSION")
        assertTrue(constants.any { it.key == "android.os.Build\$VERSION.SDK_INT" })
    }

    @Test fun `calendar navigation inserts now once and follows only allowed getter chains`() {
        val date = "java.time.LocalDate"
        val weekday = "$date.now.getDayOfWeek"
        assertTrue(AndroidToyRead.members(context, date).any { it.key == weekday && it.continues })
        assertTrue(AndroidToyRead.members(context, weekday).any { it.key == "$weekday.getValue" && !it.continues })
        for (blocked in listOf("$date.getDayOfWeek", "$date.now.getClass", "$date.now.getYear", "android.provider.Settings",
            "android.content.Context", "java.lang.System", "android.os.MissingClass")) {
            assertTrue(blocked, AndroidToyRead.members(context, blocked).isEmpty())
        }
        assertFalse(AndroidToyRead.members(context, "android.os.Bundle").any { it.key.endsWith(".isEmpty") })
    }
}
