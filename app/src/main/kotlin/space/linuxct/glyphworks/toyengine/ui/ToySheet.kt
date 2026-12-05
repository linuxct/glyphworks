package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * An editing window: a bottom sheet that rises to about 80% of the screen. Swipe it down (or tap
 * outside it) to close. The keyboard is dealt with here, inside the sheet, so opening it never
 * resizes the screen underneath: the content moves up above the keyboard and nothing else does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToySheet(onDismiss: () -> Unit, tag: String = "toy-sheet", fraction: Float = 0.8f, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.fillMaxHeight(fraction).imePadding().testTag(tag), content = content)
    }
}
