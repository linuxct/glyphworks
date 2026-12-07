package space.linuxct.glyphworks.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import space.linuxct.glyphworks.ui.theme.BlurPageWhileVisible
import space.linuxct.glyphworks.ui.theme.LUCENT_OVERLAY_ALPHA

// Keep the initiating form's state, but remove its window while verification owns the screen.
internal val LocalCommunityDialogHidden = compositionLocalOf { false }

@Composable
internal fun CommunityAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    text: @Composable () -> Unit,
    title: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    if (LocalCommunityDialogHidden.current) return
    BlurPageWhileVisible()
    AlertDialog(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismissRequest,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = LUCENT_OVERLAY_ALPHA),
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    )
}
