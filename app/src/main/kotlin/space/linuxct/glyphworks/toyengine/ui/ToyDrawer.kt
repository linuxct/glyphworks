package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.design.DemoTarget
import space.linuxct.glyphworks.ui.design.demoTarget
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.*
import space.linuxct.glyphworks.ui.theme.GlyphSlider

private val AMBER = Color(0xFFFFB300)
private val AMBER_INK = Color(0xFF3A2A00)

/** The bottom half: pick an action to add, or edit the parameters of the selected step. */
@Composable
fun ToyDrawer(holder: EditorHolder, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState()) {
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev
    val state = holder.state
    Column(modifier.verticalScroll(scroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (val sel = holder.selection) {
            Selection.None -> Text(stringResource(R.string.toy_drawer_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            is Selection.AddAt -> ActionChips(holder, sel.slot)
            Selection.Frames -> FramesEditor(holder)
            is Selection.Edit -> {
                val node = state.find(sel.nodeId)
                if (node == null) Text(stringResource(R.string.toy_drawer_hint))
                else NodeEditor(node, holder)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionChips(holder: EditorHolder, slot: Slot) {
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev   // availability depends on what the toy has now
    var hint by remember(slot) { mutableStateOf<String?>(null) }
    Text(stringResource(R.string.toy_drawer_add_title), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in Action.entries) {
            val (node, why) = holder.state.starter(a)
            AssistChip(
                onClick = { if (node != null) holder.add(slot, node) else hint = why },
                label = { Text(stringResource(titleRes(a))) },
                modifier = Modifier.testTag("chip-${a.name}").demoTarget(DemoTarget.TOY_ACTION, a.ordinal),
            )
        }
    }
    hint?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun Label(res: Int) = Text(stringResource(res), style = MaterialTheme.typography.labelLarge)

/** One editor per kind of step. Every change commits at once, so the tree and the byte count follow along. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodeEditor(node: TNode, holder: EditorHolder) {
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev   // names offered by the chips come from the whole toy
    val state = holder.state
    val ctx = state.context()
    fun commit(n: TNode) { holder.run { state.replace(n, coalesce = true) } }
    Text(stringResource(titleRes(actionOf(node))), style = MaterialTheme.typography.titleMedium)
    when (node) {
        is TIf -> {
            node.branches.forEachIndexed { i, b ->
                Label(if (i == 0) R.string.toy_branch_if else R.string.toy_branch_elif)
                ExprEditor(b.cond, ctx, CONDITION_KINDS, { c -> commit(TIf(node.id, node.branches.mapIndexed { j, x -> if (j == i) TBranch(c, x.body) else x }, node.orelse)) })
                if (i > 0) TextButton(onClick = { commit(TIf(node.id, node.branches.filterIndexed { j, _ -> j != i }, node.orelse)) }) { Text(stringResource(R.string.toy_remove_branch)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { commit(TIf(node.id, node.branches + TBranch(BoolLit(true), emptyList()), node.orelse)) }) { Text(stringResource(R.string.toy_add_elif)) }
                if (node.orelse == null) OutlinedButton(onClick = { commit(TIf(node.id, node.branches, emptyList())) }) { Text(stringResource(R.string.toy_add_else)) }
                else TextButton(onClick = { commit(TIf(node.id, node.branches, null)) }) { Text(stringResource(R.string.toy_remove_branch)) }
            }
        }
        is TWhile -> {
            // Mode and its warning come first so they are on screen the moment the loop is added
            Label(R.string.toy_while_mode)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((m, res) in listOf(LoopMode.HOLD to R.string.toy_mode_hold, LoopMode.ASYNC to R.string.toy_mode_async)) FilterChip(
                    selected = node.mode == m, onClick = { commit(TWhile(node.id, node.cond, node.every, m, node.body)) },
                    label = { Text(stringResource(res)) }, modifier = Modifier.testTag("mode-${m.name}"),
                )
            }
            Text(stringResource(if (node.mode == LoopMode.HOLD) R.string.toy_mode_hold_hint else R.string.toy_mode_async_hint), style = MaterialTheme.typography.bodySmall)
            if (node.mode == LoopMode.ASYNC) AsyncWarning()
            Label(R.string.toy_while_every)
            NumberField(FloatLit(node.every).takeIf { node.every % 1.0 != 0.0 } ?: IntLit(node.every.toLong()), onChange = { e ->
                val v = (e as? IntLit)?.v?.toDouble() ?: (e as? FloatLit)?.v
                if (v != null && v > 0 && v <= 3600) commit(TWhile(node.id, node.cond, v, node.mode, node.body))
            })
            Label(R.string.toy_condition)
            ExprEditor(node.cond, ctx, CONDITION_KINDS, { commit(TWhile(node.id, it, node.every, node.mode, node.body)) })
        }
        is TFor -> {
            Label(R.string.toy_for_tag)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = node.tag == null, onClick = { commit(TFor(node.id, node.v, null, node.body)) }, label = { Text(stringResource(R.string.toy_for_any)) })
                for (t in ctx.tags) FilterChip(selected = node.tag == t, onClick = { commit(TFor(node.id, node.v, t, node.body)) }, label = { Text(t) })
            }
        }
        is TSet -> if ((node.value as? Call)?.fn == "poly") PolyEditor(node, ctx, ::commit) else SetEditor(node, ctx, ::commit)
        is TDo -> DoEditor(node, ctx, state, ::commit)
    }
}

@Composable
fun AsyncWarning() {
    Text(
        stringResource(R.string.toy_async_warning),
        color = AMBER_INK,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.fillMaxWidth().background(AMBER, RoundedCornerShape(8.dp)).padding(10.dp).testTag("async-warning"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetEditor(node: TSet, ctx: EditorContext, commit: (TNode) -> Unit) {
    Label(R.string.toy_set_target)
    val target = node.target
    val polyTarget = target as? Attr
    val name = (polyTarget?.obj as? Name)?.id ?: (target as? Name)?.id ?: ""
    // a new or existing variable name, or a poly's x / y
    var text by remember(node.id) { mutableStateOf(if (polyTarget == null) name else "") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (v in ctx.vars) FilterChip(selected = polyTarget == null && name == v, onClick = { text = v; commit(TSet(node.id, Name(v), node.value)) }, label = { Text(v) })
        for (p in ctx.polyVars) for (axis in listOf("x", "y")) FilterChip(
            selected = polyTarget != null && name == p && polyTarget.name == axis,
            onClick = { commit(TSet(node.id, Attr(Name(p), axis), node.value)) },
            label = { Text("$p.$axis") },
        )
    }
    if (polyTarget == null) OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            if (isVarName(t)) commit(TSet(node.id, Name(t), node.value))
        },
        label = { Text(stringResource(R.string.toy_var_name)) },
        isError = !isVarName(text), singleLine = true,
    )
    Label(R.string.toy_set_to)
    ExprEditor(node.value, ctx, VALUE_KINDS, { commit(TSet(node.id, node.target, it)) })
}

internal fun isVarName(t: String) = Regex("[A-Za-z_][A-Za-z0-9_]{0,23}").matches(t) && t !in ToyCode.RESERVED

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PolyEditor(node: TSet, ctx: EditorContext, commit: (TNode) -> Unit) {
    val call = node.value as Call
    val name = (node.target as? Name)?.id ?: ""
    var nameText by remember(node.id) { mutableStateOf(name) }
    OutlinedTextField(
        value = nameText,
        onValueChange = { t -> nameText = t; if (isVarName(t)) commit(TSet(node.id, Name(t), node.value)) },
        label = { Text(stringResource(R.string.toy_poly_name)) }, isError = !isVarName(nameText), singleLine = true,
    )
    val tag = (call.kwargs.firstOrNull { it.first == "tag" }?.second as? StrLit)?.v
    val brightness = (call.kwargs.firstOrNull { it.first == "brightness" }?.second as? IntLit)?.v?.toInt() ?: 100
    fun with(points: List<Expr> = call.args, tag: String? = (call.kwargs.firstOrNull { it.first == "tag" }?.second as? StrLit)?.v, brightness: Int = (call.kwargs.firstOrNull { it.first == "brightness" }?.second as? IntLit)?.v?.toInt() ?: 100) {
        val kw = buildList { if (!tag.isNullOrEmpty()) add("tag" to StrLit(tag)); if (brightness != 100) add("brightness" to IntLit(brightness.toLong())) }
        commit(TSet(node.id, node.target, Call("poly", points, kw)))
    }
    Label(R.string.toy_poly_tag)
    var newTag by remember(node.id) { mutableStateOf(if (tag != null && tag !in ctx.tags) tag else "") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = tag.isNullOrEmpty(), onClick = { newTag = ""; with(tag = null) }, label = { Text(stringResource(R.string.toy_poly_no_tag)) })
        for (t in ctx.tags) FilterChip(selected = tag == t, onClick = { newTag = ""; with(tag = t) }, label = { Text(t) })
    }
    OutlinedTextField(
        value = newTag, onValueChange = { t -> if (t.length <= 24 && t.all { it.isLetterOrDigit() || it == '_' || it == '-' }) { newTag = t; with(tag = t.ifEmpty { null }) } },
        label = { Text(stringResource(R.string.toy_poly_new_tag)) }, singleLine = true,
    )
    Text(stringResource(R.string.toy_poly_brightness, brightness), style = MaterialTheme.typography.labelLarge)
    GlyphSlider(value = brightness.toFloat(), onValueChange = { with(brightness = it.toInt().coerceIn(0, 100)) }, valueRange = 0f..100f)
    call.args.forEachIndexed { i, p ->
        val pt = p as? Point ?: return@forEachIndexed
        Row(
            modifier = if (i == call.args.lastIndex) Modifier.demoTarget(DemoTarget.TOY_POINT, 0) else Modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.toy_point_n, i + 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (call.args.size > 1) TextButton(onClick = { with(points = call.args.filterIndexed { j, _ -> j != i }) }) { Text(stringResource(R.string.toy_remove_point)) }
        }
        Label(R.string.toy_coord_x)
        ExprEditor(pt.x, ctx, COORD_KINDS, { x -> with(points = call.args.mapIndexed { j, q -> if (j == i) Point(x, pt.y) else q }) })
        Label(R.string.toy_coord_y)
        ExprEditor(pt.y, ctx, COORD_KINDS, { y -> with(points = call.args.mapIndexed { j, q -> if (j == i) Point(pt.x, y) else q }) })
    }
    OutlinedButton(
        onClick = { with(points = call.args + Point(IntLit(6), IntLit(6))) },
        modifier = Modifier.testTag("add-point").demoTarget(DemoTarget.TOY_POINT, 1),
    ) { Text(stringResource(R.string.toy_add_point)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoEditor(node: TDo, ctx: EditorContext, state: ToyEditorState, commit: (TNode) -> Unit) {
    when (val c = node.call) {
        is MethodCall -> {
            Label(R.string.toy_move_which)
            NamePicker((c.obj as? Name)?.id ?: "", ctx.polyVars, R.string.toy_no_polys) { commit(TDo(node.id, c.copy(obj = Name(it)))) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((m, res) in listOf("move" to R.string.toy_move_by, "set_pos" to R.string.toy_move_to, "destroy" to R.string.toy_move_destroy)) FilterChip(
                    selected = c.name == m,
                    onClick = { commit(TDo(node.id, MethodCall(c.obj, m, if (m == "destroy") emptyList() else if (c.args.size == 2) c.args else listOf(IntLit(0), IntLit(0))))) },
                    label = { Text(stringResource(res)) },
                    modifier = Modifier.testTag("method-$m").demoTarget(DemoTarget.TOY_MOVE, res),
                )
            }
            if (c.name != "destroy" && c.args.size == 2) {
                Label(R.string.toy_coord_x)
                ExprEditor(c.args[0], ctx, COORD_KINDS, { commit(TDo(node.id, c.copy(args = listOf(it, c.args[1])))) })
                Label(R.string.toy_coord_y)
                ExprEditor(c.args[1], ctx, COORD_KINDS, { commit(TDo(node.id, c.copy(args = listOf(c.args[0], it)))) },
                    modifier = Modifier.demoTarget(DemoTarget.TOY_MOVE))
            }
        }
        is Call -> when (c.fn) {
            "show_frame" -> {
                Label(R.string.toy_pick_frame)
                NamePicker((c.args.firstOrNull() as? StrLit)?.v ?: "", ctx.frames, R.string.toy_none_available) { commit(TDo(node.id, Call("show_frame", listOf(StrLit(it))))) }
            }
            "play_anim" -> {
                Label(R.string.toy_pick_anim)
                val rest = c.args.drop(1)
                NamePicker((c.args.firstOrNull() as? StrLit)?.v ?: "", ctx.animations, R.string.toy_none_available) { commit(TDo(node.id, Call("play_anim", listOf<Expr>(StrLit(it)) + rest))) }
                val override = rest.isNotEmpty()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(checked = override, onCheckedChange = { on ->
                        val a = c.args.first()
                        val anim = state.toy.animation[(a as? StrLit)?.v]
                        commit(TDo(node.id, Call("play_anim", if (on) listOf(a, FloatLit(anim?.dif ?: 0.1), BoolLit(anim?.loop ?: true)) else listOf(a))))
                    }, modifier = Modifier.testTag("play-override"))
                    Text(stringResource(R.string.toy_play_override), style = MaterialTheme.typography.bodySmall)
                }
                if (override && rest.size == 2) {
                    Label(R.string.toy_play_dif)
                    NumberField(rest[0], { commit(TDo(node.id, Call("play_anim", listOf(c.args[0], it, rest[1])))) })
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Switch(checked = (rest[1] as? BoolLit)?.v ?: true, onCheckedChange = { commit(TDo(node.id, Call("play_anim", listOf(c.args[0], rest[0], BoolLit(it))))) })
                        Label(R.string.toy_play_loop)
                    }
                }
            }
            "wait" -> {
                Label(R.string.toy_wait_seconds)
                ExprEditor(c.args.firstOrNull() ?: FloatLit(1.0), ctx, NUMBER_KINDS, { commit(TDo(node.id, Call("wait", listOf(it)))) })
                Text(stringResource(R.string.toy_wait_hint), style = MaterialTheme.typography.bodySmall)
            }
            "game_mode" -> {
                val on = (c.args.firstOrNull() as? BoolLit)?.v != false
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((v, res) in listOf(true to R.string.toy_game_on, false to R.string.toy_game_off)) FilterChip(
                        selected = on == v, onClick = { commit(TDo(node.id, Call("game_mode", listOf(BoolLit(v))))) },
                        label = { Text(stringResource(res)) }, modifier = Modifier.testTag("game-$v"),
                    )
                }
                Text(stringResource(R.string.toy_game_hint), style = MaterialTheme.typography.bodySmall)
            }
            "stop" -> Text(stringResource(R.string.toy_stop_hint), style = MaterialTheme.typography.bodySmall)
            else -> Text(ExprKinds.pretty(c))
        }
        else -> Text(ExprKinds.pretty(c))
    }
}
