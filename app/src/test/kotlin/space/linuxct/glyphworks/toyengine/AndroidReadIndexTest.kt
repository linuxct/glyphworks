package space.linuxct.glyphworks.toyengine

import android.app.Application
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AndroidReadIndexTest {
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getSystemService(name: String): Any = error("Discovery requested service $name")
    }
    private val index = AndroidReadIndex.load(context)

    @Test fun `plain language ranks actionable Android reads without obtaining services`() {
        val expected = mapOf(
            "media volume" to "android.media.AudioManager.getStreamVolume",
            "battery saver" to "android.os.PowerManager.isPowerSaveMode",
            "battery level" to "android.os.BatteryManager.getIntProperty",
            "cellular signal" to "android.telephony.TelephonyManager.getSignalStrength.getLevel",
            "Wi-Fi signal" to "android.net.wifi.WifiManager.getConnectionInfo.getRssi",
            "mobile data" to "android.telephony.TelephonyManager.isDataEnabled",
            "network type" to "android.telephony.TelephonyManager.getDataNetworkType",
            "ringer" to "android.media.AudioManager.getRingerMode",
            "screen on" to "android.os.PowerManager.isInteractive",
        )
        for ((query, key) in expected) {
            val result = index.search(query).first()
            assertEquals(query, key, result.key)
            assertFalse(query, result.continues)
        }
        assertTrue(index.search(" ").take(4).any { it.key in expected.values })
        assertTrue(index.search("weather").isEmpty())
        assertTrue(index.search("").none { it.key in ToySources.keys })
    }

    @Test fun `choices and units describe Android values rather than scaled shortcuts`() {
        val volume = index.search("android.media.AudioManager.getStreamVolume(3)").first()
        assertTrue(volume.takesInt)
        assertEquals("Media", AndroidReadIndex.describe(volume).arguments[3])
        val capacity = AndroidReadIndex.describe(index.search("battery level").first())
        assertTrue(capacity.arguments.getValue(4).contains('%'))
        val energy = AndroidReadIndex.describe(index.search("getLongProperty(int)").first())
        assertTrue(energy.arguments.getValue(5).contains("nWh"))
        assertTrue(AndroidReadIndex.describe(index.search("cellular signal").first()).hint!!.contains("0–4"))
        assertTrue(AndroidReadIndex.describe(index.search("wifi signal").first()).hint!!.contains("dBm"))
    }

    @Test fun `overloads and incomplete paths remain distinct and navigable`() {
        val signatures = index.search("").map { it.signature }
        assertEquals(signatures.size, signatures.toSet().size)
        val sim = "android.telephony.TelephonyManager.getSimState"
        assertEquals(setOf(false, true), index.search(sim).filter { it.key == sim }.map { it.takesInt }.toSet())
        assertTrue(index.search("getSimState(int)").single().takesInt)
        assertFalse(index.search("$sim()").single().takesInt)
        val display = index.search("android.hardware.display.DisplayManager.getDisplay(int)").first()
        assertTrue(display.takesInt && display.continues)
        val weekday = index.search("java.time.LocalDate.now.getDayOfWeek").first()
        assertTrue(weekday.continues)
        assertEquals("${weekday.key}.getValue", index.search("weekday").first().key)
        assertTrue(index.search("getSignalStrength").first().continues)
        assertEquals("android.telephony.TelephonyManager.getSignalStrength.getLevel",
            index.search("android.telephony.TelephonyManager.getSignalStrength().getLevel()").first().key)
    }

    @Test fun `unannotated public API members are searchable but hidden getters and actions are not`() {
        assertEquals("android.view.accessibility.AccessibilityManager.isTouchExplorationEnabled",
            index.search("touch exploration").first().key)
        assertEquals("android.os.Build\$VERSION.SDK_INT", index.search("Build.VERSION.SDK_INT").first().key)
        assertEquals("android.media.AudioManager.STREAM_ALARM", index.search("stream_alarm").first().key)
        assertTrue(index.search("ISLOWRAMDEVICE").any { it.key == "android.app.ActivityManager.isLowRamDevice" })
        assertTrue(index.search("getWifiApState").isEmpty())
        assertTrue(index.search("setStreamVolume").isEmpty())
        val outside = AndroidToyRead.members(context, "android.graphics.Color").first { it.key.endsWith(".TRANSPARENT") }
        assertEquals("Transparent", AndroidReadIndex.describe(outside).title)
    }
}
