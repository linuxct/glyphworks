package space.linuxct.glyphworks.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Retain saved IDs in their chosen order, followed by newly available toys. */
internal fun normalizeToyOrder(stored: String, known: List<String>): List<String> {
    val available = known.filter { it.isNotBlank() }.distinct()
    val knownIds = available.toHashSet()
    val result = linkedSetOf<String>()
    stored.split(',').forEach { entry ->
        val id = entry.trim()
        if (id in knownIds) result += id
    }
    result += available
    return result.toList()
}

/**
 * The full rotation keeps the slots of hidden toys. Disabling affects rotation immediately,
 * but only toys already disabled at launch are omitted from ordinary cards.
 */
internal class ToyDeckOrder(
    initial: List<String>,
    focus: String,
    disabledAtLaunch: Set<String> = emptySet(),
    retained: Collection<String> = emptyList(),
) {
    var order by mutableStateOf(initial.filter { it != ToyRequest.ID && it != DisabledToys.ID }.distinct())
        private set
    var disabled by mutableStateOf(disabledAtLaunch.intersect(order.toSet()))
        private set
    private var hidden by mutableStateOf(disabled - retained.toSet())
    val visibleOrder by derivedStateOf { order.filterNot(hidden::contains) }
    val disabledOrder by derivedStateOf { order.filter(disabled::contains) }
    val retainedIds get() = disabled - hidden
    val cards by derivedStateOf {
        buildList {
            addAll(visibleOrder)
            add(ToyRequest.ID)
            if (disabled.isNotEmpty()) add(DisabledToys.ID)
        }
    }
    var selectedId by mutableStateOf(focus.takeIf { it in cards } ?: cards.first())
        private set
    val selectedIndex get() = cards.indexOf(selectedId)

    fun select(index: Int) { selectedId = cards[index.coerceIn(cards.indices)] }

    fun setEnabled(id: String, enabled: Boolean): Boolean {
        if (id !in order || enabled == (id !in disabled)) return false
        disabled = if (enabled) disabled - id else disabled + id
        if (enabled) hidden = hidden - id
        // The last restoration removes the management card itself. Follow the restored toy.
        if (selectedId !in cards) selectedId = id
        return true
    }

    fun applyOrder(edited: List<String>): Boolean {
        if (edited == visibleOrder || edited.size != visibleOrder.size || edited.toSet() != visibleOrder.toSet()) return false
        val next = edited.iterator()
        order = order.map { if (it in hidden) it else next.next() }
        return true
    }
}

/**
 * Distance determines travel; speed never adds cards. Slow drags settle on the nearest
 * card, while a flick finishes the partial slot in its direction. A gesture shorter than
 * one slot cannot move beyond the neighbor of the card visible when the finger went down,
 * even if rounding the current position would otherwise skip that neighbor.
 *
 * Longer swipes can cross more cards by moving the finger farther. After three slots of
 * direct travel there is no extra momentum. Positive velocity moves toward increasing
 * indices. An empty deck returns the neutral target 0.
 */
internal fun toyDeckSnapTarget(
    position: Float,
    velocityPagesPerSecond: Float,
    count: Int,
    swipeStartPosition: Float,
): Int {
    if (count <= 1) return 0
    val last = count - 1
    val boundedPosition = if (position.isNaN()) 0f else position.coerceIn(0f, last.toFloat())
    val nearest = boundedPosition.roundToInt().coerceIn(0, last)
    val velocity = velocityPagesPerSecond.takeIf { it.isFinite() } ?: 0f
    val speed = abs(velocity)
    if (speed < 1.2f) return nearest
    val direction = if (velocity > 0f) 1 else -1
    val startPosition = if (swipeStartPosition.isNaN()) boundedPosition else
        swipeStartPosition.coerceIn(0f, last.toFloat())
    val start = startPosition.roundToInt().coerceIn(0, last)
    val slots = ceil(abs(boundedPosition - startPosition)).toLong().coerceAtMost(3L)
    // Finish only the slot under the finger, rather than adding momentum to its rounded
    // index. The distance budget also covers gestures that interrupt a partial snap.
    val proposed = if (direction > 0) ceil(boundedPosition).toLong() else floor(boundedPosition).toLong()
    val limited = if (direction > 0) {
        minOf(proposed, maxOf(nearest.toLong(), start.toLong() + slots))
    } else {
        maxOf(proposed, minOf(nearest.toLong(), start.toLong() - slots))
    }
    return limited.coerceIn(0L, last.toLong()).toInt()
}

/**
 * Release speed comes from recent drag motion, excluding the final 24 ms where losing
 * finger contact can produce a spurious jump. Averaging over 120 ms preserves deliberate
 * flicks without amplifying a single lift-off sample. Very brief gestures use their MOVE
 * samples so the exclusion window does not swallow the entire flick; UP coordinates are
 * never recorded. A pause before release cancels momentum.
 */
internal class ToyDeckVelocity {
    private data class Sample(val time: Long, val x: Float)
    private val samples = ArrayDeque<Sample>()
    private var startedAt = 0L

    fun reset(time: Long, x: Float) {
        samples.clear()
        startedAt = time
        add(time, x)
    }

    fun add(time: Long, x: Float) {
        if (!x.isFinite() || samples.lastOrNull()?.let { time <= it.time } == true) return
        samples.addLast(Sample(time, x))
        while (samples.isNotEmpty() && samples.first().time < time - 200) samples.removeFirst()
    }

    fun atRelease(time: Long): Float {
        val brief = time - startedAt in 8L..80L
        val end = if (brief) time else time - 24
        val recent = samples.filter { it.time in (end - 120)..end }
        val first = recent.firstOrNull() ?: return 0f
        val last = recent.last()
        val duration = last.time - first.time
        if (duration < (if (brief) 8 else 16) || time - last.time > 80) return 0f
        return (last.x - first.x) * 1000f / duration
    }
}
