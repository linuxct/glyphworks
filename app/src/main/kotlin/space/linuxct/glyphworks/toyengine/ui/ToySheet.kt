package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.theme.BackdropHost
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.backdropTintAlpha
import space.linuxct.glyphworks.ui.theme.boundedBackdrop
import space.linuxct.glyphworks.ui.theme.dialogSurface

/**
 * An editing window: a bottom sheet that rises to about 80% of the screen. Swipe it down (or tap
 * outside it) to close. The keyboard is dealt with here, inside the sheet, so opening it never
 * resizes the screen underneath: the content moves up above the keyboard and nothing else does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToySheet(
    onDismiss: () -> Unit,
    tag: String = "toy-sheet",
    fraction: Float = 0.8f,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
        sheetState = state,
        containerColor = dialogSurface(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        DialogBackdropBlur()
        BackdropHost { backdrop ->
            Column(Modifier.fillMaxWidth().then(backdrop).windowInsetsPadding(BottomSheetDefaults.modalWindowInsets)) {
                // TooltipBox applies its modifier to an inner anchor, not the Column's child.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SheetHandle {
                        scope.launch {
                            state.hide()
                            if (!state.isVisible) onDismiss()
                        }
                    }
                }
                // The sheet owns the expanded anchor. Nested pages and async results must
                // never move the handle or the footer by changing the measured height.
                Column(Modifier.fillMaxWidth().fillMaxHeight(fraction).imePadding().testTag(tag), content = content)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetHandle(onDismiss: () -> Unit) {
    val close = stringResource(R.string.tut_close)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = {
            PlainTooltip(
                modifier = Modifier.boundedBackdrop(
                    TooltipDefaults.plainTooltipContainerShape,
                    TooltipDefaults.plainTooltipContainerColor.copy(alpha = backdropTintAlpha()),
                ),
                containerColor = Color.Transparent,
            ) {
                Text(close)
            }
        },
        state = rememberTooltipState(),
        modifier = Modifier.clickable(onClickLabel = close, onClick = onDismiss)
            .semantics { dismiss(close) { onDismiss(); true } },
    ) {
        BottomSheetDefaults.DragHandle()
    }
}
