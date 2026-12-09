package space.linuxct.glyphworks.ui.theme

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import java.util.function.Consumer

/** Called inside the popup: its sub-panel, not the activity or parent dialog, owns this request. */
@Composable
internal fun popupMenuSurface(): Color {
    val root = LocalView.current.rootView
    val radius = with(LocalDensity.current) { 16.dp.roundToPx() }
    var blurred by remember(root) { mutableStateOf(false) }
    DisposableEffect(root, radius) {
        val params = root.layoutParams as? WindowManager.LayoutParams
        val manager = root.context.getSystemService(WindowManager::class.java)
        if (params?.type == WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL && manager != null) {
            // ExposedDropdownMenu owns its PopupProperties (including accessibility/focus flags).
            // Preserve those and set just the blur request on the actual WindowManager layout.
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            params.blurBehindRadius = radius
            manager.updateViewLayout(root, params)
            val listener = Consumer<Boolean> { blurred = it }
            manager.addCrossWindowBlurEnabledListener(listener)
            onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
        } else {
            onDispose { }
        }
    }
    // Battery saver and some GPUs disable cross-window blur, even on a recent Android version.
    // Blur the enclosing Compose layer where available; never expose text through an unblurred menu.
    if (!blurred) DialogBackdropBlur()
    return MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (blurred) LUCENT_OVERLAY_ALPHA else 1f)
}

// Material places this modifier on the full menu column inside its clipped, elevated surface.
// Resolve the backdrop there, after crossing the Popup's window/composition boundary.
private fun Modifier.popupMenuBackdrop(): Modifier = composed { background(popupMenuSurface()) }

@Composable
internal fun GlyphDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    shape: Shape = MenuDefaults.shape,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = Color.Transparent,
        modifier = Modifier.popupMenuBackdrop(),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.GlyphExposedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = MaterialTheme.shapes.large,
        containerColor = Color.Transparent,
        modifier = Modifier.popupMenuBackdrop(),
        content = content,
    )
}
