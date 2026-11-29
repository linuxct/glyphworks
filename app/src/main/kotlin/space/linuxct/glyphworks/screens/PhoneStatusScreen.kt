package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.PHONE_STATUS_TRANSITION_MS
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusTransition
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.ScreenContext

internal const val PHONE_STATUS_TICK_MS = 50L

internal class PhoneStatusScreen(private val kind: PhoneStatusKind) : GlyphScreen {
    override val id = kind.id
    override val interactive = false
    private var context: ScreenContext? = null

    override fun onActivate(ctx: ScreenContext) {
        context = ctx
        var lastToggle: Boolean? = null
        var transition: PhoneStatusTransition? = null
        var lastLabel: String? = null
        var marqueeStartedAt = ctx.ports.clock.elapsedMillis()
        var lastSteady: PhoneStatusSnapshot? = null
        ctx.scheduler.setTicker(PHONE_STATUS_TICK_MS) {
            val now = ctx.ports.clock.elapsedMillis()
            val snapshot = ctx.ports.phoneStatus.snapshot()
            if (kind == PhoneStatusKind.CELLULAR) {
                val label = PhoneStatusRenderer.cellularLabel(snapshot.cellular)
                // Reception fluctuates even while the data connection has not changed.
                if (label != lastLabel) marqueeStartedAt = now
                lastLabel = label
                ctx.pushFrame(PhoneStatusRenderer.renderCellular(ctx.size, snapshot.cellular, now - marqueeStartedAt))
            } else {
                val toggle = snapshot.toggle(kind)
                val previous = lastToggle
                if (toggle == null) {
                    transition = null
                } else if (previous != null && toggle != previous) {
                    transition = PhoneStatusTransition(previous, now)
                } else if (transition?.let { now - it.startedAtMs >= PHONE_STATUS_TRANSITION_MS } == true) {
                    transition = null
                }
                lastToggle = toggle
                if (transition == null && snapshot == lastSteady) return@setTicker
                lastSteady = if (transition == null) snapshot else null
                ctx.pushFrame(PhoneStatusRenderer.render(ctx.size, kind, snapshot, now, transition))
            }
        }
    }

    override fun onDeactivate() {
        context?.scheduler?.clearTicker()
        context = null
    }
}
