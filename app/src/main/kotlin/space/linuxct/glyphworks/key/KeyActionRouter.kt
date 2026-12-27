package space.linuxct.glyphworks.key

import space.linuxct.glyphworks.core.DebugLog
import space.linuxct.glyphworks.core.Events
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.core.RenderScheduler
import space.linuxct.glyphworks.core.ScreenManager
import space.linuxct.glyphworks.core.SessionControl

enum class KeyAction {
    TOY_ACTION,
    NEXT_TOY,
    HOME,
    MENU_OPEN,
    MENU_PREVIEW_NEXT,
    MENU_COMMIT,
    SWALLOWED,
    IGNORED,
}

internal enum class ToyCommand { TOY_ACTION, NEXT_TOY, OPEN_TOY_MENU, RETURN_TO_DEFAULT }

class KeyActionRouter(
    private val arbiter: SessionControl,
    private val screenManager: ScreenManager,
    private val scheduler: RenderScheduler,
    private val prefs: Prefs,
) {
    /** Resolved physical press, reported on the render thread. */
    @Volatile
    var onAction: ((clicks: Int, action: KeyAction, screenId: String) -> Unit)? = null

    private fun report(clicks: Int, action: KeyAction) {
        val listener = onAction ?: return
        val id = runCatching { screenManager.currentScreen().id }.getOrDefault("")
        listener(clicks, action, id)
    }

    // Owned by the render thread. An automation command is not part of this physical burst.
    private var firedOnFirstPress = false

    fun cancelPendingPress() = scheduler.run { firedOnFirstPress = false }

    /** Only instant-action screens act here; the rest wait for the click window to close. */
    fun firstPress() = scheduler.run {
        if (!screenManager.sessionLive || !canAct() || screenManager.inMenu) return@run
        if (!screenManager.currentScreen().instantAction) return@run
        firedOnFirstPress = true
        report(1, perform(ToyCommand.TOY_ACTION))
    }

    fun execute(clicks: Int) = scheduler.run {
        val handledEarly = firedOnFirstPress
        firedOnFirstPress = false
        DebugLog.i(C, "execute clicks=$clicks")
        if (clicks !in 1..3) {
            report(clicks, KeyAction.IGNORED)
            return@run
        }
        if (!canAct()) {
            report(clicks, KeyAction.SWALLOWED)
            return@run
        }
        if (clicks == 1 && handledEarly) return@run
        val action = when (clicks) {
            1 -> perform(ToyCommand.TOY_ACTION)
            2 -> when {
                screenManager.inMenu -> {
                    screenManager.commitMenu()
                    KeyAction.MENU_COMMIT
                }
                prefs.getBoolean(PrefKeys.MENU_MODE_ENABLED, PrefKeys.MENU_MODE_ENABLED_DEF) ->
                    perform(ToyCommand.OPEN_TOY_MENU)
                else -> perform(ToyCommand.NEXT_TOY)
            }
            else -> perform(ToyCommand.RETURN_TO_DEFAULT)
        }
        report(clicks, action)
    }

    /** A broadcast is a complete action, not an emulated press or part of a pending click count. */
    internal fun executeCommand(command: ToyCommand, finished: () -> Unit) = scheduler.run {
        try {
            // Settings may have revoked access after the receiver posted this work.
            if (prefs.getBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, PrefKeys.EXTERNAL_CONTROL_ENABLED_DEF) && canAct()) {
                perform(command)
            }
        } finally {
            finished()
        }
    }

    /** A press may wake the matrix without acting. A live editor must not be disturbed at all. */
    private fun canAct() = !screenManager.livePreviewActive && arbiter.onInteraction() && screenManager.sessionLive

    private fun perform(command: ToyCommand): KeyAction = when (command) {
        ToyCommand.TOY_ACTION -> if (screenManager.inMenu) {
            screenManager.menuNext()
            KeyAction.MENU_PREVIEW_NEXT
        } else {
            screenManager.dispatchGlyphEvent(Events.CHANGE)
            KeyAction.TOY_ACTION
        }
        ToyCommand.NEXT_TOY -> {
            screenManager.next()
            KeyAction.NEXT_TOY
        }
        ToyCommand.OPEN_TOY_MENU -> {
            screenManager.enterMenu()
            KeyAction.MENU_OPEN
        }
        ToyCommand.RETURN_TO_DEFAULT -> {
            screenManager.home()
            KeyAction.HOME
        }
    }

    /** A game press goes straight to the toy, unless the picker opened before release. */
    fun capturedPress() = scheduler.run {
        if (canAct()) report(1, perform(ToyCommand.TOY_ACTION))
    }

    /** A long-press exit started in a game must not dismiss a newly opened picker. */
    fun capturedExit() = scheduler.run {
        if (!screenManager.inMenu && canAct()) report(2, perform(ToyCommand.NEXT_TOY))
    }

    fun glyphButtonChange() = scheduler.run {
        if (canAct()) perform(ToyCommand.TOY_ACTION)
    }

    private companion object {
        const val C = "Router"
    }
}
