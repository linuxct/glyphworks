package space.linuxct.glyphworks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.dialogSurface

/** Drag by the handle. The real order changes only on confirmation. */
@Composable
internal fun ToyOrderDialog(
    order: List<String>,
    panelSize: Int,
    thumbnails: Map<String, IntArray>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(ArrayList(order)) }
    val list = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    var moving by remember { mutableStateOf<String?>(null) }
    var beforeDrag by remember { mutableStateOf<ArrayList<String>?>(null) }
    var dragTop by remember { mutableFloatStateOf(0f) }

    fun move(from: Int, to: Int) {
        // Keep the viewport anchored by index, even if its first visible key moves.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        draft = ArrayList(draft).apply { add(to, removeAt(from)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun reorderAtDragPosition() {
        val id = moving ?: return
        val visible = list.layoutInfo.visibleItemsInfo
        val item = visible.firstOrNull { it.key == id } ?: return
        val center = dragTop + item.size / 2f
        // Indices are slots, even during the frame in which the previous move is
        // waiting for remeasurement. Use the draft for the dragged toy's source.
        val target = visible.minByOrNull { kotlin.math.abs(center - (it.offset + it.size / 2f)) } ?: return
        val from = draft.indexOf(id)
        if (target.index != from) move(from, target.index)
    }

    LaunchedEffect(moving) {
        val id = moving ?: return@LaunchedEffect
        var previous = 0L
        while (moving == id) {
            val now = withFrameNanos { it }
            val seconds = if (previous == 0L) 0f else ((now - previous) / 1e9f).coerceAtMost(0.05f)
            previous = now
            val layout = list.layoutInfo
            val item = layout.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val center = dragTop + item.size / 2f
            val top = ((layout.viewportStartOffset + edge - center) / edge).coerceIn(0f, 1f)
            val bottom = ((center - layout.viewportEndOffset + edge) / edge).coerceIn(0f, 1f)
            if (top != bottom) list.scrollBy((bottom - top) * edge * 12f * seconds)
            reorderAtDragPosition()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp).widthIn(max = 600.dp).fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = dialogSurface(),
        title = { Text(stringResource(R.string.toys_edit_order)) },
        text = {
            DialogBackdropBlur()
            Column {
                Text(stringResource(R.string.toys_order_hint), Modifier.padding(bottom = 8.dp))
                LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(0.9f), state = list) {
                    itemsIndexed(draft, key = { _, id -> id }) { index, id ->
                        val dragging = id == moving
                        val name = stringResource(SCREEN_DISPLAY_NAMES.getValue(id))
                        val handle = stringResource(R.string.toys_order_handle, name)
                        val earlier = stringResource(R.string.toys_move_earlier)
                        val later = stringResource(R.string.toys_move_later)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .then(if (dragging) {
                                    Modifier.zIndex(1f).graphicsLayer {
                                        val slot = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                                        translationY = if (slot != null) dragTop - slot.offset else 0f
                                    }.background(MaterialTheme.colorScheme.surfaceBright)
                                } else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Outlined.Menu,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp).pointerInput(id) {
                                    detectDragGestures(
                                        orientationLock = Orientation.Vertical,
                                        onDragStart = { _, _, _ ->
                                            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                                            if (item != null) {
                                                dragTop = item.offset.toFloat()
                                                beforeDrag = draft
                                                moving = id
                                            }
                                        },
                                        onDrag = { change, delta ->
                                            if (moving == id) {
                                                change.consume()
                                                dragTop += delta.y
                                                reorderAtDragPosition()
                                            }
                                        },
                                        onDragEnd = {
                                            reorderAtDragPosition()
                                            moving = null
                                            beforeDrag = null
                                        },
                                        onDragCancel = {
                                            beforeDrag?.let { draft = it }
                                            moving = null
                                            beforeDrag = null
                                        },
                                    )
                                }.semantics {
                                    contentDescription = handle
                                    customActions = buildList {
                                        if (index > 0) add(CustomAccessibilityAction(earlier) {
                                            if (moving != null) false else { move(index, index - 1); true }
                                        })
                                        if (index < draft.lastIndex) add(CustomAccessibilityAction(later) {
                                            if (moving != null) false else { move(index, index + 1); true }
                                        })
                                    }
                                }.padding(12.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ToyThumbnail(thumbnails[id], panelSize, Modifier.size(36.dp))
                            Text(stringResource(R.string.toys_order_position, index + 1, name),
                                Modifier.padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = draft != order && moving == null, onClick = { onSave(draft); onDismiss() }) {
                Text(stringResource(R.string.toys_order_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
