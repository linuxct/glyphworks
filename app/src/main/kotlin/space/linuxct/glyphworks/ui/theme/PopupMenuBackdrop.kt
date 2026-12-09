package space.linuxct.glyphworks.ui.theme

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

// Material animates its Surface around this modifier and the menu column together. Keep the
// Surface transparent: boundedBackdrop paints through the padding as well as under the rows.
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
        modifier = Modifier.boundedBackdrop(shape),
        shape = shape,
        containerColor = Color.Transparent,
        shadowElevation = 0.dp,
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
        modifier = Modifier.boundedBackdrop(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        containerColor = Color.Transparent,
        shadowElevation = 0.dp,
        content = content,
    )
}
