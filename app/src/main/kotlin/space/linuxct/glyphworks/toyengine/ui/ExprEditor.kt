package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.EditorContext
import space.linuxct.glyphworks.toyengine.editor.ExprKind
import space.linuxct.glyphworks.toyengine.editor.ExprKinds
import space.linuxct.glyphworks.ui.SettingsLink

internal val DATA_KINDS = listOf(ExprKind.SYSTEM_READ, ExprKind.WEB_JSON)
internal val TEXT_KINDS = listOf(ExprKind.TEXT, ExprKind.VARIABLE, ExprKind.MATH) + DATA_KINDS
val CONDITION_KINDS = listOf(ExprKind.COMPARE, ExprKind.LOGIC, ExprKind.NOT, ExprKind.TOUCHING, ExprKind.POLY_PROP, ExprKind.ANIM_DONE, ExprKind.SENSOR, ExprKind.BOOL, ExprKind.VARIABLE) + DATA_KINDS
val NUMBER_KINDS = listOf(ExprKind.NUMBER, ExprKind.VARIABLE, ExprKind.POLY_PROP, ExprKind.RANDOM, ExprKind.SENSOR, ExprKind.MATH) + DATA_KINDS
val VALUE_KINDS = NUMBER_KINDS + listOf(ExprKind.BOOL, ExprKind.TEXT)
val COORD_KINDS = listOf(ExprKind.NUMBER, ExprKind.RANDOM, ExprKind.SENSOR, ExprKind.VARIABLE, ExprKind.MATH) + DATA_KINDS

/** Pick the shape of an expression, then fill in its parts without typing syntax. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExprEditor(
    expr: Expr,
    ctx: EditorContext,
    kinds: List<ExprKind>,
    onChange: (Expr) -> Unit,
    modifier: Modifier = Modifier,
    depth: Int = 0,
) {
    val kind = ExprKinds.kindOf(expr)
    val textOnly = kinds == TEXT_KINDS
    val choose = LocalValuePicker.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingsLink(
            title = stringResource(if (textOnly && kind == ExprKind.MATH) R.string.toy_join_text
                else kind?.let(::kindRes) ?: R.string.toy_value_choose),
            summary = if (kind in DATA_KINDS) expressionSummary(expr) else null,
        ) { choose(ValueRequest(expr, ctx, kinds, onChange)) }
        if (kind == null) {
            Text(stringResource(R.string.toy_custom_expr, ExprKinds.pretty(expr)), style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        when (kind) {
            ExprKind.NUMBER -> NumberField(expr, onChange)
            ExprKind.TEXT -> if (textOnly) {
                OutlinedTextField(
                    value = (expr as StrLit).v, onValueChange = { onChange(StrLit(it)) },
                    label = { Text(stringResource(R.string.toy_text_message)) },
                    maxLines = 3, modifier = Modifier.fillMaxWidth(),
                )
            } else TextField((expr as StrLit).v, ctx.tags, onChange = { onChange(StrLit(it)) })
            ExprKind.BOOL -> BooleanChips(expr as BoolLit, onChange)
            ExprKind.SYSTEM_READ, ExprKind.WEB_JSON -> Unit
            ExprKind.VARIABLE -> NamePicker((expr as Name).id, ctx.vars, R.string.toy_no_variables) { onChange(Name(it)) }
            ExprKind.POLY_PROP -> {
                val a = expr as Attr
                NamePicker((a.obj as Name).id, ctx.polyVars, R.string.toy_no_polys) { onChange(Attr(Name(it), a.name)) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (p in ExprKinds.POLY_PROPS) FilterChip(selected = a.name == p, onClick = { onChange(Attr(a.obj, p)) }, label = { Text(p) })
                }
            }
            ExprKind.RANDOM -> {
                val c = expr as Call
                Operand(R.string.toy_min, depth) { ExprEditor(c.args[0], ctx, COORD_KINDS, { onChange(c.copy(args = listOf(it, c.args[1]))) }, depth = depth + 1) }
                Operand(R.string.toy_max, depth) { ExprEditor(c.args[1], ctx, COORD_KINDS, { onChange(c.copy(args = listOf(c.args[0], it))) }, depth = depth + 1) }
            }
            ExprKind.MATH, ExprKind.COMPARE, ExprKind.LOGIC -> {
                val b = expr as Bin
                val join = textOnly && kind == ExprKind.MATH
                val ops = when (kind) { ExprKind.MATH -> ExprKinds.MATH_OPS; ExprKind.COMPARE -> ExprKinds.COMPARE_OPS; else -> ExprKinds.LOGIC_OPS }
                val operandKinds = when {
                    join -> TEXT_KINDS
                    kind == ExprKind.LOGIC -> CONDITION_KINDS
                    kind == ExprKind.COMPARE -> VALUE_KINDS
                    else -> NUMBER_KINDS
                }
                Operand(null, depth) { ExprEditor(b.l, ctx, operandKinds, { onChange(b.copy(l = it)) }, depth = depth + 1) }
                if (!join) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (op in ops) FilterChip(selected = b.op == op, onClick = { onChange(b.copy(op = op)) }, label = { Text(op) })
                }
                Operand(null, depth) { ExprEditor(b.r, ctx, operandKinds, { onChange(b.copy(r = it)) }, depth = depth + 1) }
            }
            ExprKind.NOT -> Operand(null, depth) { ExprEditor((expr as Unary).e, ctx, CONDITION_KINDS, { onChange(Unary("not", it)) }, depth = depth + 1) }
            ExprKind.TOUCHING -> {
                val m = expr as MethodCall
                Text(stringResource(R.string.toy_touching_a), style = MaterialTheme.typography.labelMedium)
                NamePicker((m.obj as Name).id, ctx.polyVars, R.string.toy_no_polys) { onChange(m.copy(obj = Name(it))) }
                Text(stringResource(R.string.toy_touching_b), style = MaterialTheme.typography.labelMedium)
                NamePicker((m.args[0] as Name).id, ctx.polyVars, R.string.toy_no_polys) { onChange(m.copy(args = listOf(Name(it)))) }
            }
            ExprKind.ANIM_DONE -> Unit
            ExprKind.SENSOR -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val current = (expr as Call).fn
                for (s in ExprKinds.SENSOR_ORDER) FilterChip(
                    selected = current == s, onClick = { onChange(Call(s, emptyList())) },
                    label = { Text(stringResource(sensorRes(s))) },
                    modifier = Modifier.testTag("sensor-$s"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BooleanChips(expr: BoolLit, onChange: (Expr) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in listOf(true, false)) FilterChip(
            selected = expr.v == b, onClick = { onChange(BoolLit(b)) },
            label = { Text(stringResource(if (b) R.string.toy_true else R.string.toy_false)) },
        )
    }
}

@Composable
private fun Operand(@androidx.annotation.StringRes label: Int?, depth: Int, content: @Composable () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            label?.let { Text(stringResource(it), style = MaterialTheme.typography.labelMedium) }
            content()
        }
    }
}

@Composable
fun NumberField(expr: Expr, onChange: (Expr) -> Unit, modifier: Modifier = Modifier) {
    var text by remember(expr) { mutableStateOf(ExprKinds.numberText(expr) ?: "") }
    val parsed = ExprKinds.parseNumber(text)
    OutlinedTextField(
        value = text,
        onValueChange = { t -> text = t; ExprKinds.parseNumber(t)?.let(onChange) },
        singleLine = true,
        isError = parsed == null,
        supportingText = if (parsed == null) ({ Text(stringResource(R.string.toy_not_a_number)) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.width(160.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextField(value: String, suggestions: List<String>, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (suggestions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (s in suggestions) FilterChip(selected = value == s, onClick = { onChange(s) }, label = { Text(s) })
        }
        OutlinedTextField(value = value, onValueChange = { if (it.length <= 32) onChange(it) }, singleLine = true)
    }
}

/** Chips for names that already exist, so nobody types a name that is not there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NamePicker(current: String, names: List<String>, @androidx.annotation.StringRes emptyHint: Int, onPick: (String) -> Unit) {
    if (names.isEmpty() && current.isEmpty()) { Text(stringResource(emptyHint), style = MaterialTheme.typography.bodySmall); return }
    val all = if (current in names || current.isEmpty()) names else names + current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in all) FilterChip(selected = n == current, onClick = { onPick(n) }, label = { Text(n) })
    }
}
