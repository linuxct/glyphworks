package space.linuxct.glyphworks.key

/**
 * How the Essential Key behaves while a game has it. Every short press belongs to the game, so
 * there is no click window to wait out and no double-press shortcut to trip over; the way to
 * change toy is two long presses, close together.
 *
 * A press is "short" only once it has been released, so a long press never also reaches the game.
 * Pure state: the caller supplies the clock and runs the timer that calls [held].
 */
class CapturedKey(
    private val windowMs: Long = EXIT_WINDOW_MS,
) {
    enum class Outcome { NONE, TOY_PRESS, EXIT }

    private var down = false
    private var longFired = false
    private var firstLongAt = NEVER

    fun down() {
        down = true
        longFired = false
    }

    /** The key has been held for [LONG_PRESS_MS]. [EXIT] on the second long press in the window. */
    fun held(now: Long): Outcome {
        if (!down || longFired) return Outcome.NONE
        longFired = true
        if (firstLongAt != NEVER && now - firstLongAt <= windowMs) {
            firstLongAt = NEVER
            return Outcome.EXIT
        }
        firstLongAt = now
        return Outcome.NONE
    }

    /** [TOY_PRESS] for a short press. A short press also forgets a first long press, so play never exits by accident. */
    fun up(): Outcome {
        val short = down && !longFired
        down = false
        if (short) firstLongAt = NEVER
        return if (short) Outcome.TOY_PRESS else Outcome.NONE
    }

    fun reset() {
        down = false; longFired = false; firstLongAt = NEVER
    }

    companion object {
        const val LONG_PRESS_MS = 550L
        const val EXIT_WINDOW_MS = 3_000L
        private const val NEVER = Long.MIN_VALUE
    }
}
