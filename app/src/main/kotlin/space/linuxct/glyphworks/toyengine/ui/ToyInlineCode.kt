package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.coerceIn
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.editor.EditResult

@Composable
internal fun rememberToyCodeDraft(holder: EditorHolder): ToyCodeDraft {
    val code = remember(holder, holder.rev) { holder.state.code }
    val committed = remember(code) { ToyCodeFormat.pretty(code) }
    val baseline = rememberSaveable(holder) { mutableStateOf(committed) }
    val field = rememberTextFieldState(committed, initialSelection = TextRange.Zero)
    val draft = remember(holder, field, baseline) { ToyCodeDraft(holder, field, baseline) }
    SideEffect { draft.followCommitted(committed) }
    return draft
}

/** Unapplied source is kept apart from the last valid toy. */
internal class ToyCodeDraft(
    private val holder: EditorHolder,
    val field: TextFieldState,
    private val baseline: androidx.compose.runtime.MutableState<String>,
) {
    private var failure by mutableStateOf<CodeApplyFailure?>(null)
    val dirty get() = !field.text.contentEquals(baseline.value)
    val problem get() = failure?.takeIf { field.text.contentEquals(it.source) }?.message

    fun followCommitted(committed: String) {
        if (baseline.value == committed) return
        if (!dirty) field.replaceWith(committed)
        baseline.value = committed
    }

    @OptIn(ExperimentalFoundationApi::class)
    fun save(): String? {
        if (!dirty) return null
        val source = field.text.toString()
        val error = when (val result = holder.runQuiet(userEdit = true) { holder.state.setCode(source) }) {
            is EditResult.Applied -> {
                // Follow the stored formatting even if Apply changed only whitespace.
                baseline.value = source
                followCommitted(ToyCodeFormat.pretty(holder.state.code))
                field.undoState.clearHistory()
                null
            }
            is EditResult.Blocked -> result.message
            is EditResult.Rejected -> result.reason
        }
        failure = error?.let { CodeApplyFailure(source, it) }
        return error
    }

    @OptIn(ExperimentalFoundationApi::class)
    fun discard() {
        field.replaceWith(baseline.value)
        field.undoState.clearHistory()
        failure = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToyInlineCode(
    draft: ToyCodeDraft,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val problem = draft.problem
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    var focused by remember { mutableStateOf(false) }
    val outline = when {
        problem != null -> colors.error
        focused -> colors.primary
        else -> colors.outline
    }
    Column(
        modifier.padding(horizontal = 12.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().clip(shape)
                .border(if (focused) 2.dp else 1.dp, outline, shape)
                .testTag("code-panel"),
        ) {
            val fieldLabel = stringResource(R.string.toy_code_field_label)
            BasicTextField(
                state = draft.field,
                lineLimits = TextFieldLineLimits.MultiLine(),
                scrollState = rememberScrollState(),
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurface,
                ),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
                modifier = Modifier.weight(1f).fillMaxWidth().focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("code-field").semantics {
                        contentDescription = fieldLabel
                        if (problem != null) error(problem)
                    },
            )
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.6f))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val compactPadding = PaddingValues(horizontal = 10.dp)
                TextButton(
                    onClick = { draft.save() },
                    enabled = draft.dirty,
                    modifier = Modifier.testTag("code-apply"),
                    contentPadding = compactPadding,
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.toy_code_apply), Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = draft::discard,
                    enabled = draft.dirty,
                    modifier = Modifier.testTag("code-discard"),
                    contentPadding = compactPadding,
                ) {
                    Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.toy_code_discard_draft), Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (problem != null || !WindowInsets.isImeVisible) {
            Text(
                problem ?: stringResource(R.string.toy_code_hint),
                color = if (problem != null) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = if (problem != null) {
                    Modifier.testTag("code-problem").semantics { liveRegion = LiveRegionMode.Polite }
                } else Modifier.testTag("code-hint"),
            )
        }
    }
}

private data class CodeApplyFailure(val source: String, val message: String)

private fun TextFieldState.replaceWith(source: String) = edit {
    val previousSelection = selection
    replace(0, length, source)
    selection = previousSelection.coerceIn(0, length)
}
