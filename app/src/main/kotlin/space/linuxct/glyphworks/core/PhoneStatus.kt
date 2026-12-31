package space.linuxct.glyphworks.core

import kotlinx.coroutines.flow.StateFlow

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
    /** Initial observation is still in progress. A missing value otherwise means unavailable. */
    val pending: Set<PhoneStatusKind> = emptySet(),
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

    /** Callback-backed ports expose changes after a non-blocking snapshot starts observation. */
    val updates: StateFlow<PhoneStatusSnapshot>? get() = null
}

internal val NoPhoneStatusPort: PhoneStatusPort = object : PhoneStatusPort {
    private val unavailable = PhoneStatusSnapshot()
    override fun snapshot() = unavailable
}
