package space.linuxct.glyphworks.toyengine.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.flow.collectLatest
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.TFor
import space.linuxct.glyphworks.toyengine.TIf
import space.linuxct.glyphworks.toyengine.TNode
import space.linuxct.glyphworks.toyengine.TWhile
import space.linuxct.glyphworks.toyengine.editor.EditResult
import space.linuxct.glyphworks.toyengine.editor.Slot
import kotlin.math.roundToInt

private val Slot.owner: Int? get() = when (this) {
    is Slot.Root -> null
    is Slot.Body -> nodeId
    is Slot.Branch -> nodeId
    is Slot.Else -> nodeId
}

private val TNode.lastBody: Slot? get() = when (this) {
    is TIf -> if (orelse == null) Slot.Branch(id, branches.lastIndex) else Slot.Else(id)
    is TWhile, is TFor -> Slot.Body(id)
    else -> null
}

/** Each row owns the gap immediately above it. Add Action owns the final gap,
 * so even a completely empty branch has a full touch target. */
private class Gap(val slot: Slot, val index: Int, val node: TNode?, val previous: TNode?) {
    lateinit var layout: LayoutCoordinates
    lateinit var bounds: Rect
}

private class BlockDrag(val holder: EditorHolder, val scroll: ScrollState, val haptic: HapticFeedback) {
    lateinit var viewport: LayoutCoordinates
    val gaps = mutableSetOf<Gap>()
    var active by mutableStateOf<Pickup?>(null)

    fun start(source: Gap, press: Offset, rtl: Boolean, indent: Float, slop: Float) {
        if (active != null) return
        // The scroll column stays in place. Measure once in document coordinates;
        // even off-screen rows have a position, without clipping to the viewport.
        val origin = Offset(0f, scroll.value.toFloat())
        val rows = gaps.filter { it.layout.isAttached }.onEach {
            it.bounds = Rect(viewport.localPositionOf(it.layout, Offset.Zero) + origin, it.layout.size.toSize())
        }.sortedBy { it.bounds.top }
        val start = source.bounds.topLeft + press - origin
        active = Pickup(source, start, rows, rtl, indent, slop)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun place(node: TNode, gap: Gap): Boolean = holder.run {
        holder.state.moveTo(node.id, gap.slot, gap.index)
    } == EditResult.Applied

    fun release() {
        val pickup = active ?: return
        active = null
        pickup.target?.let { place(pickup.node, it) }
    }

    fun afterParent(gap: Gap): Gap? {
        val owner = gap.slot.owner ?: return null
        val parent = gaps.firstOrNull { it.node?.id == owner } ?: return null
        return gaps.firstOrNull { it.slot == parent.slot && it.index == parent.index + 1 }
    }

    fun insidePrevious(gap: Gap): Gap? {
        val body = gap.previous?.lastBody ?: return null
        return gaps.firstOrNull { it.slot == body && it.node == null }
    }

    inner class Pickup(
        private val source: Gap, private val start: Offset, private val rows: List<Gap>,
        val rtl: Boolean, private val indent: Float, private val slop: Float,
    ) {
        val node = requireNotNull(source.node)
        var finger by mutableStateOf(start)
        var target by mutableStateOf<Gap?>(null)
        private var moved by mutableStateOf(false)
        private val byId = buildMap { for (row in rows) row.node?.let { put(it.id, row) } }

        fun move(delta: Offset) {
            finger += delta
            if (!moved && (finger - start).getDistance() <= slop) return
            moved = true
            retarget()
        }

        fun retarget() {
            val next = destination()
            if (next != null && target !== next) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            target = next
        }

        fun edgeSpeed(edge: Float): Float {
            if (!moved || !inside()) return 0f
            val top = (edge - finger.y).coerceAtLeast(0f)
            val bottom = (finger.y + edge - viewport.size.height).coerceAtLeast(0f)
            return (bottom - top) * 12f
        }

        private fun inside() = finger.x in 0f..viewport.size.width.toFloat() && finger.y in 0f..viewport.size.height.toFloat()

        private fun destination(): Gap? {
            if (!inside()) return null
            val y = finger.y + scroll.value
            val row = rows.indexOfFirst { y <= it.bounds.bottom }.let { if (it < 0) rows.lastIndex else it }
            var gap = rows[row]
            val dx = (finger.x - start.x) * if (rtl) -1 else 1
            if (gap === source && y >= source.bounds.top) {
                // A horizontal pull can change level without visiting the end of a long subtree.
                gap = when {
                    dx < -indent -> afterParent(source)
                    dx > indent -> insidePrevious(source)
                    else -> null
                } ?: return null
            } else if (gap.node != null) {
                // The middle of a container enters its first branch. On an ordinary
                // row, crossing the centre moves past it in the direction of travel.
                val split = if (gap.node?.lastBody != null) gap.bounds.top + gap.bounds.height * 0.25f else gap.bounds.center.y
                if (y > split || (y == split && y > source.bounds.center.y)) gap = rows[row + 1]
            }
            // Following the leading gutter lets the same drag leave several levels.
            while (gap.slot.owner != null && (if (rtl) finger.x > gap.bounds.right else finger.x < gap.bounds.left)) {
                gap = afterParent(gap) ?: return null
            }
            if (gap.slot == source.slot && gap.index in source.index..source.index + 1) return null
            var owner = gap.slot.owner
            while (owner != null) {
                if (owner == node.id) return null
                owner = byId[owner]?.slot?.owner
            }
            return gap
        }
    }
}

private val LocalDrag = staticCompositionLocalOf<BlockDrag> { error("No block tree") }

@Composable
internal fun BlockDragHost(holder: EditorHolder, modifier: Modifier, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val haptic = LocalHapticFeedback.current
    // Any other edit invalidates the measured destinations and cancels the gesture.
    val drag = remember(holder, holder.rev, haptic) { BlockDrag(holder, scroll, haptic) }
    Box(modifier.clipToBounds().onPlaced { drag.viewport = it }.testTag("block-viewport")) {
        CompositionLocalProvider(LocalDrag provides drag) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) { content() }
        }
        val pickup = drag.active ?: return@Box
        BackHandler { drag.active = null }
        val edge = with(LocalDensity.current) { 48.dp.toPx() }
        LaunchedEffect(pickup) {
            snapshotFlow { pickup.edgeSpeed(edge) != 0f }.collectLatest { atEdge ->
                if (!atEdge) return@collectLatest
                var previous = withFrameNanos { it }
                while (drag.active === pickup) {
                    val now = withFrameNanos { it }
                    val seconds = ((now - previous) / 1e9f).coerceAtMost(0.05f)
                    previous = now
                    val speed = pickup.edgeSpeed(edge)
                    if (speed == 0f || drag.active !== pickup) break
                    if (scroll.scrollBy(speed * seconds) != 0f) pickup.retarget()
                    else if ((speed > 0 && !scroll.canScrollForward) || (speed < 0 && !scroll.canScrollBackward)) break
                }
            }
        }
        DragPreview(pickup, scroll)
    }
}

@Composable
private fun DragPreview(pickup: BlockDrag.Pickup, scroll: ScrollState) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val gap = pickup.target ?: return@Canvas
        val y = gap.bounds.top - scroll.value - 3.dp.toPx()
        val start = if (pickup.rtl) gap.bounds.right else gap.bounds.left
        val end = if (pickup.rtl) 12.dp.toPx() else size.width - 12.dp.toPx()
        drawLine(color, Offset(start, y), Offset(end, y), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(color, 4.dp.toPx(), Offset(start, y))
    }
    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        Surface(
            Modifier.layout { measurable, constraints ->
                val card = measurable.measure(constraints)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val point = pickup.finger
                    val x = (point.x.roundToInt() - card.width / 2).coerceIn(0, constraints.maxWidth - card.width)
                    val y = (point.y.roundToInt() - card.height - 24.dp.roundToPx()).coerceAtLeast(0)
                    card.place(x, y)
                }
            }.widthIn(min = 132.dp, max = 248.dp),
            color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(10.dp), shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(stringResource(titleRes(actionOf(pickup.node))), style = MaterialTheme.typography.titleSmall)
                val detail = detailOf(pickup.node)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun draggingBlock(id: Int) = LocalDrag.current.active?.node?.id == id

@Composable
internal fun Modifier.blockGap(slot: Slot, index: Int, node: TNode? = null, previous: TNode? = null): Modifier {
    val drag = LocalDrag.current
    val gap = remember(drag, slot, index, node, previous) { Gap(slot, index, node, previous) }
    DisposableEffect(drag, gap) {
        drag.gaps.add(gap)
        onDispose { drag.gaps.remove(gap) }
    }
    val tracked = onPlaced { gap.layout = it }
    if (node == null) return tracked
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val nest = stringResource(R.string.toy_nest)
    val unnest = stringResource(R.string.toy_unnest)
    return tracked.pointerInput(drag, gap, rtl) {
        detectDragGesturesAfterLongPress(
            onDragStart = { drag.start(gap, it, rtl, 32.dp.toPx(), viewConfiguration.touchSlop) },
            onDrag = { change, delta -> change.consume(); drag.active?.move(delta) },
            onDragEnd = drag::release,
            onDragCancel = { drag.active = null },
        )
    }.semantics {
        customActions = buildList {
            if (previous?.lastBody != null) add(CustomAccessibilityAction(nest) {
                drag.insidePrevious(gap)?.let { drag.place(node, it) } ?: false
            })
            if (slot.owner != null) add(CustomAccessibilityAction(unnest) {
                drag.afterParent(gap)?.let { drag.place(node, it) } ?: false
            })
        }
    }
}
