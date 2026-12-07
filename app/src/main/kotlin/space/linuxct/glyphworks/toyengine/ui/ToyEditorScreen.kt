package space.linuxct.glyphworks.toyengine.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import space.linuxct.glyphworks.toyengine.editor.EditResult
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.dialogSurface
import space.linuxct.glyphworks.ui.theme.modalBackdrop

private val WARN_BG = Color(0xFFFFB300)
private val WARN_INK = Color(0xFF3A2A00)

/**
 * The builder. The top is the logic tree, the raw code, or the live preview; everything you edit
 * opens in a bottom sheet over it. The header carries the live `X.X / 5.0 KB` badge.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToyEditorScreen(holder: EditorHolder, title: String, onClose: () -> Unit, onExport: () -> Unit, modifier: Modifier = Modifier, onTitleClick: (() -> Unit)? = null, onShow: (() -> Unit)? = null) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // The keyboard is left out on purpose: the sheet handles it, and the screen under it must not jump.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text(stringResource(R.string.toy_close)) }
                Text(
                    title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    modifier = Modifier.weight(1f).let { m -> if (onTitleClick != null) m.clickable(onClick = onTitleClick) else m }.testTag("toy-title"),
                )
                if (onShow != null) TextButton(onClick = onShow, modifier = Modifier.testTag("show-on-matrix")) { Text(stringResource(R.string.toy_show_on_matrix)) }
                TextButton(onClick = { holder.undo() }, enabled = holder.state.canUndo.also { @Suppress("UNUSED_EXPRESSION") holder.rev }, modifier = Modifier.testTag("undo")) { Text(stringResource(R.string.toy_undo)) }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { BudgetBadge(holder) }
                IconButton(onClick = onExport) {
                    Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.create_export))
                }
            }
            FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = holder.view == TopView.BLOCKS, onClick = { holder.view = TopView.BLOCKS }, label = { Text(stringResource(R.string.toy_view_blocks)) }, modifier = Modifier.testTag("view-blocks"))
                FilterChip(selected = holder.view == TopView.CODE, onClick = { holder.view = TopView.CODE }, label = { Text(stringResource(R.string.toy_view_code)) }, modifier = Modifier.testTag("view-code"))
                FilterChip(selected = holder.view == TopView.PREVIEW, onClick = { holder.view = TopView.PREVIEW }, label = { Text(stringResource(R.string.toy_view_preview)) }, modifier = Modifier.testTag("view-preview"))
                FilterChip(selected = holder.selection == Selection.Frames, onClick = { holder.selection = if (holder.selection == Selection.Frames) Selection.None else Selection.Frames }, label = { Text(stringResource(R.string.toy_frames_title)) }, modifier = Modifier.testTag("frames-toggle"))
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
                @Suppress("UNUSED_VARIABLE") val rev = holder.rev
                when (holder.view) {
                    TopView.BLOCKS -> ToyTreeView(holder, Modifier.fillMaxSize())
                    TopView.CODE -> CodeView(holder.state.code, onEdit = { holder.codeEditing = true })
                    TopView.PREVIEW -> ToyPreviewPanel(holder.state.toy, Modifier.fillMaxSize())
                }
            }
        }
    }
    if (holder.selection != Selection.None) ToySheet(
        onDismiss = { holder.selection = Selection.None },
        modifier = Modifier.modalBackdrop(holder.alert != null),
    ) {
        ToyDrawer(holder, Modifier.fillMaxSize())
    }
    if (holder.codeEditing) CodeEditorSheet(holder) { holder.codeEditing = false }
    holder.alert?.let { a ->
        DialogBackdropBlur()
        AlertDialog(
            containerColor = dialogSurface(),
            onDismissRequest = holder::dismissAlert,
            title = { Text(stringResource(if (a.limit) R.string.toy_limit_title else R.string.toy_cannot_do_title)) },
            text = { Text(a.message, modifier = Modifier.testTag("alert-message")) },
            confirmButton = { TextButton(onClick = holder::dismissAlert) { Text(stringResource(R.string.toy_ok)) } },
        )
    }
}

/** `X.X / 5.0 KB`. Re-measured off the main thread 300 ms after the last edit; amber from 4.0 KB, red when full. */
@Composable
fun BudgetBadge(holder: EditorHolder) {
    val rev = holder.rev
    var reading by remember { mutableStateOf(holder.state.reading) }
    LaunchedEffect(rev) {
        val toy = holder.state.toy
        delay(300)
        reading = withContext(Dispatchers.Default) { ToyBudget.measure(toy) }
    }
    val (bg, ink) = when (reading.level) {
        ToyBudget.Level.OK -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        ToyBudget.Level.WARN -> WARN_BG to WARN_INK
        ToyBudget.Level.FULL -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.onError
    }
    val label = reading.label
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(
            label, color = ink, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("budget-badge").semantics { contentDescription = label },
        )
        LinearProgressIndicator(progress = { reading.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = if (reading.level == ToyBudget.Level.OK) MaterialTheme.colorScheme.primary else bg)
    }
}

@Composable
private fun CodeView(code: String, onEdit: () -> Unit) {
    val context = LocalContext.current
    val copied = stringResource(R.string.toy_copied)
    val pretty = remember(code) { ToyCodeFormat.pretty(code) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onEdit, modifier = Modifier.testTag("edit-code")) { Text(stringResource(R.string.toy_edit_code)) }
            OutlinedButton(onClick = {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("toy", pretty))
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.testTag("copy-code")) { Text(stringResource(R.string.toy_copy_code)) }
        }
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                pretty.ifEmpty { "\u2014" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("code-text"),
            )
        }
    }
}

/** Edit the toy's code as text. Apply checks it; a mistake is shown under the text and changes nothing. */
@Composable
private fun CodeEditorSheet(holder: EditorHolder, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(ToyCodeFormat.pretty(holder.state.code)) }
    var problem by remember { mutableStateOf<String?>(null) }
    ToySheet(onDismiss, tag = "code-sheet", fraction = 0.92f) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.toy_code_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("code-cancel")) { Text(stringResource(R.string.toy_code_cancel)) }
            Button(onClick = {
                when (val r = holder.runQuiet { holder.state.setCode(text) }) {
                    is EditResult.Applied -> onDismiss()
                    is EditResult.Blocked -> problem = r.message
                    is EditResult.Rejected -> problem = r.reason
                }
            }, modifier = Modifier.testTag("code-apply")) { Text(stringResource(R.string.toy_code_apply)) }
        }
        Text(stringResource(R.string.toy_code_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it; problem = null },
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            isError = problem != null,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).testTag("code-field"),
        )
        problem?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp).testTag("code-problem"))
        }
    }
}
