package space.linuxct.glyphworks.util

import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidPhoneStatusMappingTest {
    @Test
    fun `carrier 5G display overrides take priority over the LTE radio type`() {
        val lte = TelephonyManager.NETWORK_TYPE_LTE
        assertEquals("4G", cellularGeneration(lte, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA))
        assertEquals("5G", cellularGeneration(lte, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA))
        assertEquals("5G", cellularGeneration(lte, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED))
        assertEquals("5G", cellularGeneration(TelephonyManager.NETWORK_TYPE_NR, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE))
    }

    @Test
    fun `noncellular and unknown radio types do not look like a cellular generation`() {
        assertNull(cellularGeneration(TelephonyManager.NETWORK_TYPE_IWLAN, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE))
        assertNull(cellularGeneration(TelephonyManager.NETWORK_TYPE_UNKNOWN, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE))
    }

    @Test
    fun `legacy hotspot updates distinguish tethering, transitions and failed state`() {
        assertEquals(LegacyHotspotUpdate.OFF, legacyHotspotUpdate(mode = 1, state = 11, previous = 10))
        assertEquals(LegacyHotspotUpdate.ON, legacyHotspotUpdate(mode = 1, state = 13, previous = 12))
        assertEquals(LegacyHotspotUpdate.ON, legacyHotspotUpdate(mode = 1, state = 10, previous = 13))
        assertEquals(LegacyHotspotUpdate.OFF, legacyHotspotUpdate(mode = 1, state = 12, previous = 11))
        assertEquals(LegacyHotspotUpdate.UNAVAILABLE, legacyHotspotUpdate(mode = 1, state = 14, previous = 10))
        assertNull(legacyHotspotUpdate(mode = 1, state = 12, previous = -1))
        assertNull(legacyHotspotUpdate(mode = 2, state = 13, previous = 12))
        assertNull(legacyHotspotUpdate(mode = -1, state = 13, previous = 12))
    }

    @Test
    fun `Wi-Fi invalid RSSI is not mistaken for weak or full signal`() {
        assertNull(wifiBars(-127, 4) { error("Invalid RSSI must not reach the level calculator") })
        assertNull(wifiBars(Int.MAX_VALUE, 4) { error("Invalid RSSI must not reach the level calculator") })
        assertNull(wifiBars(-70, 0) { 0 })
        assertEquals(1, wifiBars(-100, 4) { 0 })
        assertEquals(3, wifiBars(-74, 4) { 2 })
        assertEquals(5, wifiBars(-55, 7) { 7 })
    }
}
