package space.linuxct.glyphworks.toyengine.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.Bin
import space.linuxct.glyphworks.toyengine.BoolLit
import space.linuxct.glyphworks.toyengine.Call
import space.linuxct.glyphworks.toyengine.Expr
import space.linuxct.glyphworks.toyengine.IntLit
import space.linuxct.glyphworks.toyengine.StrLit
import space.linuxct.glyphworks.toyengine.ToySources
import space.linuxct.glyphworks.toyengine.editor.EditorContext
import space.linuxct.glyphworks.toyengine.editor.ExprKind
import space.linuxct.glyphworks.toyengine.editor.ExprKinds
import space.linuxct.glyphworks.toyengine.net.JsonLoad
import space.linuxct.glyphworks.toyengine.net.ToyJsonClient
import space.linuxct.glyphworks.ui.SettingsDivider
import space.linuxct.glyphworks.ui.SettingsLink
import space.linuxct.glyphworks.ui.theme.GlyphSegmentedRow
import space.linuxct.glyphworks.ui.theme.glyphSegmentedColors
import space.linuxct.glyphworks.ui.theme.glyphSegmentedIcon
import space.linuxct.glyphworks.ui.theme.glyphSegmentedShape

/** A nested operand opens the same sheet as a top-level value, with its own replacement callback. */
internal class ValueRequest(
    val expr: Expr,
    val context: EditorContext,
    val kinds: List<ExprKind>,
    val onChange: (Expr) -> Unit,
)

internal val LocalValuePicker = staticCompositionLocalOf<(ValueRequest) -> Unit> { error("No block editor") }

@Composable
internal fun ValuePicker(
    request: ValueRequest,
    modifier: Modifier,
    onBack: () -> Unit,
    load: suspend (String) -> JsonLoad = { ToyJsonClient().browse(it) },
    onApply: (Expr) -> Unit,
) {
    val current = ExprKinds.kindOf(request.expr)
    val textOnly = request.kinds == TEXT_KINDS
    var editing by remember { mutableStateOf(current?.takeIf { it in DATA_KINDS }) }
    var fromChoices by remember { mutableStateOf(editing == null) }
    val pages = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    val back = {
        focus.clearFocus()
        if (editing == null || !fromChoices) onBack() else editing = null
    }
    BackHandler(onBack = back)
    val source = editing
    Column(modifier) {
        if (source != ExprKind.SYSTEM_READ) ValueHeader(source, back)
        pages.SaveableStateProvider(source?.name ?: "choices") {
            if (source == null) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    for (kind in DATA_KINDS) {
                        if (kind !in request.kinds) continue
                        val title = stringResource(kindRes(kind))
                        if (current == kind) {
                            SettingsLink(title, expressionSummary(request.expr), icon = Icons.Outlined.Edit) { editing = kind }
                        } else {
                            val hint = if (kind == ExprKind.SYSTEM_READ) R.string.toy_value_system_hint else R.string.toy_value_web_hint
                            SettingsLink(title, stringResource(hint)) { editing = kind }
                        }
                    }
                    if (request.kinds.any { it !in DATA_KINDS }) SettingsDivider()
                    for (kind in request.kinds) {
                        if (kind in DATA_KINDS) continue
                        if (textOnly && kind == ExprKind.VARIABLE && request.context.vars.isEmpty()) continue
                        val join = textOnly && kind == ExprKind.MATH
                        val title = stringResource(if (join) R.string.toy_join_text else kindRes(kind))
                        if (kind == current) SettingsLink(title, icon = Icons.Outlined.Check, onClick = onBack)
                        else SettingsLink(title) {
                            onApply(when {
                                join -> Bin("+", request.expr, StrLit(""))
                                textOnly && kind == ExprKind.TEXT -> StrLit("")
                                else -> ExprKinds.convert(request.expr, kind, request.context)
                            })
                        }
                    }
                }
            } else {
                val original = if (current == source) request.expr as Call else null
                SourceDraft(source, original, textOnly, load, back, changeType = if (fromChoices) null else ({
                    focus.clearFocus()
                    fromChoices = true
                    editing = null
                })) { value ->
                    focus.clearFocus()
                    if (value == original) onBack() else onApply(value)
                }
            }
        }
    }
}

@Composable
internal fun ValueHeader(kind: ExprKind?, back: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back, modifier = Modifier.testTag("value-back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.onb_back))
        }
        Text(stringResource(kind?.let(::kindRes) ?: R.string.toy_value_choose), Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge)
        action()
    }
}

private val literalKinds = listOf(ExprKind.NUMBER, ExprKind.TEXT, ExprKind.BOOL)

/** Nothing is committed until the source, path and fallback are all valid together. */
@Composable
private fun ColumnScope.SourceDraft(
    kind: ExprKind,
    original: Call?,
    textOnly: Boolean,
    load: suspend (String) -> JsonLoad,
    back: () -> Unit,
    changeType: (() -> Unit)?,
    apply: (Call) -> Unit,
) {
    val web = kind == ExprKind.WEB_JSON
    val initial = original?.args?.last() ?: if (textOnly) StrLit("") else IntLit(0)
    var source by rememberSaveable { mutableStateOf((original?.args?.first() as? StrLit)?.v.orEmpty()) }
    var path by rememberSaveable { mutableStateOf(if (web) (original?.args?.get(1) as? StrLit)?.v.orEmpty() else "") }
    var type by rememberSaveable { mutableStateOf(checkNotNull(ExprKinds.kindOf(initial))) }
    var number by rememberSaveable { mutableStateOf(ExprKinds.numberText(initial) ?: "0") }
    var text by rememberSaveable { mutableStateOf((initial as? StrLit)?.v.orEmpty()) }
    var flag by rememberSaveable { mutableStateOf((initial as? BoolLit)?.v ?: false) }
    val syntaxValid = remember(source, path) {
        if (web) ToySources.validUrl(source) && ToySources.validPath(path) else ToySources.validKey(source)
    }
    val builtIn = !web && source in ToySources.keys
    val scope = if (!web && !builtIn) rememberReadScope(source) else null
    val member = scope?.selected
    val valid = syntaxValid && (web || builtIn || member != null)
    val resultKind = when {
        web -> type
        member != null -> ExprKinds.androidResultKind(member.type)
        builtIn -> checkNotNull(ExprKinds.kindOf(ToySources.defaultFor(source)))
        else -> type
    }
    val wrongType = textOnly && resultKind != ExprKind.TEXT
    val fallback = remember(resultKind, text, flag, number) {
        when (resultKind) {
            ExprKind.TEXT -> StrLit(text)
            ExprKind.BOOL -> BoolLit(flag)
            else -> ExprKinds.parseNumber(number)
        }
    }
    val editFallback: @Composable () -> Unit = {
        if (web || resultKind == ExprKind.BOOL) {
            Text(stringResource(R.string.toy_data_fallback), style = MaterialTheme.typography.titleSmall)
        }
        if (web) {
            LiteralSelector(literalKinds.indexOf(type), literalKinds.size, { stringResource(kindRes(literalKinds[it])) }) {
                type = literalKinds[it]
            }
        }
        if (resultKind == ExprKind.BOOL) {
            LiteralSelector(if (flag) 1 else 0, 2, { stringResource(if (it == 1) R.string.toy_true else R.string.toy_false) }) {
                flag = it == 1
            }
        } else {
            val numeric = resultKind == ExprKind.NUMBER
            OutlinedTextField(
                value = if (numeric) number else text,
                onValueChange = { if (numeric) number = it else text = it },
                label = { Text(stringResource(if (web) R.string.toy_fallback_value else R.string.toy_data_fallback)) },
                singleLine = numeric, maxLines = if (numeric) 1 else 3,
                keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
                isError = fallback == null,
                supportingText = if (fallback == null) ({ Text(stringResource(R.string.toy_not_a_number)) }) else null,
                modifier = Modifier.fillMaxWidth().testTag("data-fallback"),
            )
        }
    }
    val pane = Modifier.fillMaxWidth().weight(1f)
    if (web) {
        Column(pane.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WebSourceEditor(source, path, { source = it }, { path = it }, load) { field, sample ->
                path = field
                type = when (sample) {
                    is String -> ExprKind.TEXT
                    is Boolean -> ExprKind.BOOL
                    else -> ExprKind.NUMBER
                }
            }
            if (valid || original != null) editFallback()
        }
    } else {
        // Search text is not a reading. Keep the last real source while the user is typing
        // so a different reading gets its own default, but a custom fallback survives.
        var lastSource by rememberSaveable { mutableStateOf(source) }
        SystemSourceEditor(source, scope, resultKind, back, onSourceChange = { key ->
            if (valid) {
                lastSource = source
                type = resultKind
            }
            if (key in ToySources.keys) {
                val previous = if (lastSource.isBlank() || fallback == null) null
                    else Call("system_read", listOf(StrLit(lastSource), fallback))
                when (val suggested = ExprKinds.systemRead(key, previous).args.last()) {
                    is BoolLit -> flag = suggested.v
                    is StrLit -> text = suggested.v
                    else -> number = checkNotNull(ExprKinds.numberText(suggested))
                }
            }
            source = key
        }, modifier = pane.padding(horizontal = 20.dp), fallback = { if (!wrongType) editFallback() })
    }
    if (valid && wrongType) Text(
        stringResource(R.string.toy_text_source_error), modifier = Modifier.padding(horizontal = 20.dp),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = if (changeType == null) Arrangement.End else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (changeType != null) TextButton(
            onClick = changeType, modifier = Modifier.weight(1f, fill = false),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
        ) {
            Text(stringResource(R.string.toy_change_value_type))
        }
        Button(
            onClick = {
                val value = fallback ?: return@Button
                apply(if (web) Call("web_json", listOf(StrLit(source), StrLit(path), value))
                    else Call("system_read", listOf(StrLit(source), value)))
            },
            enabled = valid && !wrongType && fallback != null,
            modifier = Modifier.testTag("value-apply"),
        ) { Text(stringResource(R.string.toy_code_apply)) }
    }
}

@Composable
private fun LiteralSelector(selected: Int, count: Int, title: @Composable (Int) -> String, onPick: (Int) -> Unit) {
    GlyphSegmentedRow(selected, count, Modifier.fillMaxWidth(), onCard = true) {
        repeat(count) { index ->
            val active = index == selected
            SegmentedButton(
                selected = active, onClick = { onPick(index) }, shape = glyphSegmentedShape(index, count),
                colors = glyphSegmentedColors(active, onCard = true), icon = glyphSegmentedIcon(active),
            ) { Text(title(index)) }
        }
    }
}
