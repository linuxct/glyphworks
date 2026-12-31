package space.linuxct.glyphworks.toyengine.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlin.math.roundToInt
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.ToyAssistantAction
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.ui.design.DemoTarget
import space.linuxct.glyphworks.ui.design.LocalDemoTargets
import space.linuxct.glyphworks.ui.design.PreviewVisibilityAction
import space.linuxct.glyphworks.ui.design.demoTarget
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog
import space.linuxct.glyphworks.ui.theme.GlyphDialogSurface

private val WARN_BG = Color(0xFFFFB300)

private enum class TopView { BLOCKS, CODE }
private enum class CodeExit { BLOCKS, FRAMES, ASSISTANT, PLAY, CLOSE }

/** Blocks and Code share the toy; the corner player only shows the last applied version. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToyEditorScreen(
    holder: EditorHolder,
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onTitleClick: (() -> Unit)? = null,
    onShow: (() -> Unit)? = null,
    toyId: String? = null,
) {
    var assistantOpen by rememberSaveable(toyId) { mutableStateOf(false) }
    var view by rememberSaveable { mutableStateOf(TopView.BLOCKS) }
    var pendingExit by rememberSaveable { mutableStateOf<CodeExit?>(null) }
    var leaveProblem by rememberSaveable { mutableStateOf("") }
    var refocusCode by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val draft = rememberToyCodeDraft(holder)

    fun proceed(exit: CodeExit) {
        when (exit) {
            CodeExit.BLOCKS -> view = TopView.BLOCKS
            CodeExit.FRAMES -> holder.selection = Selection.Frames
            CodeExit.ASSISTANT -> assistantOpen = true
            CodeExit.PLAY -> onShow?.invoke()
            CodeExit.CLOSE -> onClose()
        }
    }

    fun leave(exit: CodeExit) {
        if (view == TopView.CODE) {
            val problem = draft.save()
            focusManager.clearFocus()
            keyboard?.hide()
            if (problem != null) {
                leaveProblem = problem
                pendingExit = exit
                return
            }
        }
        proceed(exit)
    }

    BackHandler(enabled = !WindowInsets.isImeVisible) { leave(CodeExit.CLOSE) }
    // Home and app switching cannot be intercepted. Try saving, and keep any warning for return.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (view == TopView.CODE && pendingExit == null) {
            draft.save()?.let {
                leaveProblem = it
                pendingExit = CodeExit.CLOSE
            }
        }
    }
    var previewShown by rememberSaveable { mutableStateOf(true) }
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // Resize the code viewport above the IME without panning the window or moving the toolbar.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                IconButton(onClick = { leave(CodeExit.CLOSE) }, modifier = Modifier.testTag("editor-back")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.editor_close))
                }
                // Only wrap the actions when even a minimum rename target would no longer fit.
                // Long titles adapt to their slot instead of pushing the controls onto another line.
                Box(
                    Modifier.weight(1f).widthIn(min = 48.dp).heightIn(min = 48.dp).let { m ->
                        if (onTitleClick == null) m else m.clickable(
                            onClickLabel = stringResource(R.string.toy_builder_rename), onClick = onTitleClick,
                        )
                    }.testTag("toy-title"),
                ) {
                    Text(
                        title, modifier = Modifier.matchParentSize().wrapContentHeight(),
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ToySizeAction(holder.state.reading)
                    if (onShow != null) {
                        IconButton(onClick = { leave(CodeExit.PLAY) }, modifier = Modifier.testTag("show-on-matrix")) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = stringResource(R.string.editor_play))
                        }
                    }
                    PreviewVisibilityAction(previewShown) { previewShown = !previewShown }
                    if (toyId != null) {
                        ToyAssistantAction(
                            id = toyId, title = title, holder = holder, hasDraft = { draft.dirty },
                            open = assistantOpen, onOpen = { leave(CodeExit.ASSISTANT) },
                            onDismiss = { assistantOpen = false },
                        )
                    }
                    IconButton(onClick = holder::undo, enabled = holder.state.canUndo, modifier = Modifier.testTag("undo")) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = stringResource(R.string.editor_undo))
                    }
                    IconButton(onClick = holder::redo, enabled = holder.state.canRedo, modifier = Modifier.testTag("redo")) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = stringResource(R.string.editor_redo))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val actionPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    val showCode = view == TopView.BLOCKS
                    OutlinedButton(
                        onClick = { if (showCode) view = TopView.CODE else leave(CodeExit.BLOCKS) },
                        modifier = Modifier.weight(1f).align(Alignment.CenterVertically)
                            .testTag(if (showCode) "view-code" else "view-blocks"),
                        contentPadding = actionPadding,
                    ) {
                        Icon(
                            if (showCode) Icons.Outlined.Code else Icons.Outlined.AccountTree,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            stringResource(if (showCode) R.string.toy_switch_to_code else R.string.toy_switch_to_blocks),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                    val framesDescription = stringResource(R.string.toy_custom_frames_a11y)
                    OutlinedButton(
                        onClick = { leave(CodeExit.FRAMES) },
                        modifier = Modifier.weight(1f).align(Alignment.CenterVertically).testTag("frames-toggle")
                            .semantics { contentDescription = framesDescription },
                        contentPadding = actionPadding,
                    ) {
                        Icon(Icons.Outlined.BurstMode, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.toy_custom_frames), modifier = Modifier.padding(start = 6.dp))
                    }
                }
                if (previewShown && !assistantOpen) ToyCornerPreview(holder.state.toy, Modifier.demoTarget(DemoTarget.LIVE_PREVIEW))
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                when (view) {
                    TopView.BLOCKS -> ToyTreeView(holder, Modifier.fillMaxSize())
                    TopView.CODE -> ToyInlineCode(draft, focusRequester, Modifier.fillMaxSize())
                }
            }
        }
    }
    if (LocalDemoTargets.current != null) {
        // A modal sheet would open another window above the tutorial spotlight.
        if (holder.selection != Selection.None) ToyDemoDrawer(holder)
    } else if (holder.selection != Selection.None) ToySheet(
        onDismiss = { holder.dismissAlert(); holder.selection = Selection.None },
    ) {
        // Keep the active editor (including any draft, focus and scroll position) mounted.
        holder.alert?.let { alert ->
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    alert.message,
                    Modifier.weight(1f).heightIn(max = 144.dp).verticalScroll(rememberScrollState())
                        .testTag("alert-message").semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = holder::dismissAlert) { Text(stringResource(R.string.toy_ok)) }
            }
        }
        ToyDrawer(holder, Modifier.fillMaxSize())
        BackHandler(enabled = holder.alert != null, onBack = holder::dismissAlert)
    } else ToyEditorAlert(holder)
    pendingExit?.let { exit ->
        UnsavedCodeDialog(
            problem = leaveProblem,
            onEdit = { pendingExit = null; refocusCode = true },
            onDiscard = {
                draft.discard()
                pendingExit = null
                proceed(exit)
            },
        )
    }
    LaunchedEffect(refocusCode) {
        if (refocusCode) {
            focusRequester.requestFocus()
            refocusCode = false
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnsavedCodeDialog(problem: String, onEdit: () -> Unit, onDiscard: () -> Unit) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        DialogBackdropBlur()
        Box(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            GlyphDialogSurface(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.toy_code_unsaved_title), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.toy_code_unsaved_message), style = MaterialTheme.typography.bodyMedium)
                    Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(onClick = onDiscard, modifier = Modifier.testTag("code-exit-without-saving")) {
                            Text(stringResource(R.string.toy_code_exit_without_saving))
                        }
                        Button(onClick = onEdit, modifier = Modifier.testTag("code-edit-error")) {
                            Text(stringResource(R.string.toy_code_edit_error))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToyEditorAlert(holder: EditorHolder) {
    holder.alert?.let { a ->
        GlyphAlertDialog(
            onDismissRequest = holder::dismissAlert,
            title = { Text(stringResource(if (a.limit) R.string.toy_limit_title else R.string.toy_cannot_do_title)) },
            text = { Text(a.message, modifier = Modifier.testTag("alert-message")) },
            confirmButton = { TextButton(onClick = holder::dismissAlert) { Text(stringResource(R.string.toy_ok)) } },
        )
    }
}

@Composable
private fun ToySizeAction(reading: ToyBudget.Reading) {
    var showing by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val barColor = when (reading.level) {
        ToyBudget.Level.OK -> scheme.primary
        ToyBudget.Level.WARN -> WARN_BG
        ToyBudget.Level.FULL -> scheme.error
    }
    val fraction = reading.fraction.coerceIn(0f, 1f)
    val percent = stringResource(R.string.toy_budget_percent, (fraction * 100).roundToInt())
    val description = stringResource(R.string.toy_budget_a11y, reading.label)
    IconButton(
        onClick = { showing = true },
        modifier = Modifier.testTag("toy-size").semantics { contentDescription = description },
    ) {
        val ink = LocalContentColor.current
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { fraction },
                modifier = Modifier.matchParentSize(),
                color = ink,
                trackColor = ink.copy(alpha = 0.22f),
                strokeWidth = 1.5.dp,
            )
            Text(percent, style = MaterialTheme.typography.labelSmall, color = ink)
        }
    }
    if (showing) GlyphAlertDialog(
        onDismissRequest = { showing = false },
        title = { Text(stringResource(R.string.toy_size_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.toy_size_summary))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(reading.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("toy-size-reading"))
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.weight(1f).testTag("toy-size-progress"),
                        color = barColor,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { showing = false }) { Text(stringResource(R.string.toy_done)) } },
    )
}
