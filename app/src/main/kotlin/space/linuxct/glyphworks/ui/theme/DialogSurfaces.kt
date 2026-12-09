package space.linuxct.glyphworks.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun GlyphAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val shape = AlertDialogDefaults.shape
    val tint = dialogSurface()
    DialogBackdropBlur()
    BackdropHost { backdrop ->
        AlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier.clip(shape).then(backdrop),
            dismissButton = dismissButton, icon = icon, title = title, text = text,
            shape = shape, containerColor = tint, properties = properties,
        )
    }
}

@Composable
internal fun GlyphDialogSurface(
    modifier: Modifier = Modifier,
    shape: Shape = glyphCorner(28.dp, 36.dp),
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier, shape = shape, color = dialogSurface(), border = border,
        contentColor = MaterialTheme.colorScheme.onSurface, content = content,
    )
}
