package space.linuxct.glyphworks.core

enum class PhoneStatusKind(val id: String) {
    CELLULAR("cellular"), WIFI("wifi"), RINGER("ringer"), AIRPLANE("airplane"),
    FLASHLIGHT("flashlight"), HOTSPOT("hotspot");
}

enum class RingerStatus { SOUND, VIBRATE, SILENT }

/** `null` means unavailable, never off. Strength is a normalized number of bars from 0 to 5. */
data class CellularStatus(val dataEnabled: Boolean, val network: String?, val bars: Int?)
data class WifiStatus(val connected: Boolean, val bars: Int?)

data class PhoneStatusSnapshot(
    val cellular: CellularStatus? = null,
    val wifi: WifiStatus? = null,
    val ringer: RingerStatus? = null,
    val airplane: Boolean? = null,
    val flashlight: Boolean? = null,
    val hotspot: Boolean? = null,
) {
    fun toggle(kind: PhoneStatusKind): Boolean? = when (kind) {
        PhoneStatusKind.AIRPLANE -> airplane
        PhoneStatusKind.FLASHLIGHT -> flashlight
        PhoneStatusKind.HOTSPOT -> hotspot
        else -> null
    }
}

internal data class PhoneStatusTransition(val previous: Boolean, val startedAtMs: Long)

internal const val PHONE_STATUS_TRANSITION_MS = 850L

fun interface PhoneStatusPort {
    fun snapshot(): PhoneStatusSnapshot
}

internal val NoPhoneStatusPort: PhoneStatusPort = object : PhoneStatusPort {
    private val unavailable = PhoneStatusSnapshot()
    override fun snapshot() = unavailable
}
