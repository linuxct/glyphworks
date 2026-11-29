package space.linuxct.glyphworks.screens.ambient

import space.linuxct.glyphworks.core.PHONE_STATUS_TRANSITION_MS
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.PhoneStatusTransition
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.screens.PhoneStatusRenderer

internal val PHONE_STATUS_OVERLAY_ORDER = listOf(
    PhoneStatusKind.FLASHLIGHT, PhoneStatusKind.HOTSPOT, PhoneStatusKind.AIRPLANE, PhoneStatusKind.RINGER,
)

// Stored as the index in the settings row. Append new modes rather than reordering these.
internal enum class PhoneStatusOverlayMode(val changes: Boolean, val whileOn: Boolean) {
    OFF(false, false), CHANGES(true, false), WHILE_ON(false, true), BOTH(true, true),
}

internal fun PhoneStatusKind.overlayPreferenceKey(): String = "ambientPhoneStatus_$id"

private fun Prefs.modeFor(key: String): PhoneStatusOverlayMode =
    PhoneStatusOverlayMode.entries.getOrElse(getInt(key, 0)) { PhoneStatusOverlayMode.OFF }

internal class PhoneStatusOverlays {
    private class Slot(val kind: PhoneStatusKind) {
        val key = kind.overlayPreferenceKey()
        var mode = PhoneStatusOverlayMode.OFF
        var pending: Change? = null
        var turningOn: PhoneStatusTransition? = null
    }

    private class Change(
        val snapshot: PhoneStatusSnapshot,
        val observedAt: Long,
        val previous: Boolean?,
        val duration: Long,
    ) {
        var startedAt: Long? = null
        var transition: PhoneStatusTransition? = null
    }

    private val slots = PHONE_STATUS_OVERLAY_ORDER.map(::Slot)
    private var previous: PhoneStatusSnapshot? = null
    private var active: Slot? = null

    fun reset() {
        previous = null
        active = null
        for (slot in slots) {
            slot.pending = null
            slot.turningOn = null
        }
    }

    fun frame(c: ScreenContext, now: Long, canShow: Boolean): IntArray? {
        var enabled = false
        for (slot in slots) {
            slot.mode = c.prefs.modeFor(slot.key)
            if (slot.mode != PhoneStatusOverlayMode.OFF) enabled = true
        }
        if (!enabled) {
            reset()
            return null
        }

        val current = c.ports.phoneStatus.snapshot()
        val old = previous
        previous = current
        for (slot in slots) {
            val kind = slot.kind
            val wasOn = old?.toggle(kind)
            val isOn = current.toggle(kind)
            val known = if (kind == PhoneStatusKind.RINGER) current.ringer != null else isOn != null
            val changed = if (kind == PhoneStatusKind.RINGER) old?.ringer != null && old.ringer != current.ringer
                else wasOn != null && wasOn != isOn

            if (!known || !slot.mode.changes || expired(slot.pending, now)) slot.pending = null
            if (known && changed && slot.mode.changes) {
                val duration = if (kind == PhoneStatusKind.AIRPLANE && isOn == false)
                    PHONE_STATUS_TRANSITION_MS else DISPLAY_MS
                slot.pending = Change(current, now, wasOn, duration)
            }
            if (isOn != true || !slot.mode.whileOn) slot.turningOn = null
            else if (wasOn == false) slot.turningOn = PhoneStatusTransition(false, now)
        }

        if (!canShow) return null
        // Finish an in-progress notification before displaying other queued changes. A newer
        // state of the same indicator replaces the earlier one instead of showing stale art.
        val chosen = active?.takeIf { it.pending != null } ?: slots.firstOrNull { it.pending != null }
        active = chosen
        if (chosen != null) {
            val change = checkNotNull(chosen.pending)
            if (change.startedAt == null) {
                change.startedAt = now
                change.transition = change.previous?.let { PhoneStatusTransition(it, now) }
            }
            return PhoneStatusRenderer.render(c.size, chosen.kind, change.snapshot, now, change.transition)
        }
        val persistent = slots.firstOrNull { it.mode.whileOn && current.toggle(it.kind) == true }
            ?: return null
        return PhoneStatusRenderer.render(c.size, persistent.kind, current, now, persistent.turningOn)
    }

    private fun expired(change: Change?, now: Long): Boolean {
        if (change == null) return false
        val start = change.startedAt
        return if (start == null) now - change.observedAt >= QUEUE_LIFETIME_MS else now - start >= change.duration
    }

    private companion object {
        const val DISPLAY_MS = 1_600L
        const val QUEUE_LIFETIME_MS = 6_000L
    }
}
