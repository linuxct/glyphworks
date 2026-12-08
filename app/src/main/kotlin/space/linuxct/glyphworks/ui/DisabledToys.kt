package space.linuxct.glyphworks.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedEntry
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.MatrixCanvas
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.dialogSurface

internal object DisabledToys {
    const val ID = "disabled_toys"

    /** An archive box, drawn on the same matrix as the ordinary card previews. */
    fun previewFrame(size: Int): IntArray {
        val canvas = MatrixCanvas(size)
        val scale = if (size >= 25) 2 else 1
        val left = (size - 9 * scale) / 2
        val top = (size - 7 * scale) / 2
        fun bar(x: Int, y: Int, w: Int, h: Int) =
            canvas.fillRect(left + x * scale, top + y * scale, w * scale, h * scale, MAX_BRIGHTNESS)
        bar(0, 0, 9, 2)
        bar(1, 2, 1, 5)
        bar(7, 2, 1, 5)
        bar(2, 6, 5, 1)
        bar(3, 3, 3, 1)
        return canvas.copyOut()
    }
}

@Composable
internal fun DisabledToysDialog(
    ids: List<String>,
    feed: List<FeedEntry>,
    panelSize: Int,
    thumbnails: Map<String, IntArray>,
    onEnable: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp).widthIn(max = 600.dp).fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = dialogSurface(),
        title = { Text(stringResource(R.string.toys_disabled_title)) },
        text = {
            DialogBackdropBlur()
            LazyColumn(Modifier.fillMaxWidth()) {
                items(ids, key = { it }) { id ->
                    val name = ToyRoster.title(id, feed)
                    val enable = stringResource(R.string.toys_enable, name)
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        ToyThumbnail(thumbnails[id], panelSize, Modifier.size(36.dp))
                        Text(name, Modifier.weight(1f).padding(horizontal = 12.dp))
                        TextButton(onClick = { onEnable(id) }) {
                            Text(stringResource(R.string.toys_enable_action), Modifier.clearAndSetSemantics { contentDescription = enable })
                        }
                        if (FeedIds.isFeed(id)) {
                            IconButton(onClick = { onRemove(id) }) {
                                Icon(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.toys_remove_named, name))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.toys_dismiss)) } },
    )
}

@Composable
internal fun DisabledToysExplanation(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogSurface(),
        title = { Text(stringResource(R.string.toys_disabled_title)) },
        text = {
            DialogBackdropBlur()
            Text(stringResource(R.string.toys_disabled_explanation))
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.toys_dismiss)) } },
    )
}
