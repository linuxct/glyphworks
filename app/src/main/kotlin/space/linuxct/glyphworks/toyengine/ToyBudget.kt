package space.linuxct.glyphworks.toyengine

import java.util.Locale

/** The 5 KB payload limit and the rule that enforces it. */
object ToyBudget {
    const val MAX_BYTES = 5120
    const val WARN_BYTES = 4096

    enum class Level { OK, WARN, FULL }

    data class Reading(val bytes: Int) {
        val level: Level get() = when {
            bytes >= MAX_BYTES -> Level.FULL
            bytes >= WARN_BYTES -> Level.WARN
            else -> Level.OK
        }
        val fraction: Float get() = bytes / MAX_BYTES.toFloat()

        /** `3.2 / 5.0 KB`, KB meaning 1024 bytes. */
        val label: String get() = String.format(Locale.ROOT, "%.1f / %.1f KB", bytes / 1024.0, MAX_BYTES / 1024.0)
    }

    fun measure(toy: Toy) = Reading(ToyJson.utf8Size(toy))

    sealed interface Verdict {
        data class Allowed(val reading: Reading) : Verdict
        data class Blocked(val reading: Reading, val message: String) : Verdict
    }

    const val BLOCKED_MESSAGE = "This toy has reached the 5.0 KB limit. Remove something (a pixel, a frame, an animation or a step) before adding more."

    /**
     * May [proposed] replace [current]? Anything that fits is allowed. Anything over the cap is
     * blocked unless it is no bigger than what is already there, so a deletion or a shrinking edit
     * always goes through, even from a toy that somehow sits over the line.
     */
    fun judge(current: Toy, proposed: Toy): Verdict {
        val before = ToyJson.utf8Size(current)
        val after = ToyJson.utf8Size(proposed)
        val r = Reading(after)
        return if (after <= MAX_BYTES || after <= before) Verdict.Allowed(r) else Verdict.Blocked(r, BLOCKED_MESSAGE)
    }
}

/** Schedules [task] after [delayMs]; the returned function cancels it. */
fun interface ToyTimer { fun schedule(delayMs: Long, task: () -> Unit): () -> Unit }

/**
 * Re-measures a toy off the caller's thread, [delayMs] after the last edit, so typing never waits
 * on serialization. Only the newest submission reports; older ones are cancelled.
 */
class DebouncedMeter(
    private val timer: ToyTimer,
    private val delayMs: Long = 300,
    private val onReading: (ToyBudget.Reading) -> Unit,
) {
    private var cancel: (() -> Unit)? = null
    private var generation = 0

    @Synchronized fun submit(toy: Toy) {
        cancel?.invoke()
        val mine = ++generation
        cancel = timer.schedule(delayMs) {
            val r = ToyBudget.measure(toy)
            synchronized(this) { if (mine != generation) return@schedule }
            onReading(r)
        }
    }

    @Synchronized fun close() { cancel?.invoke(); cancel = null; generation++ }
}
