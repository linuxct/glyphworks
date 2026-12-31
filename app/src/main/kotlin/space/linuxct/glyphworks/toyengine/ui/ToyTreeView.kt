package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.design.DemoTarget
import space.linuxct.glyphworks.ui.design.demoTarget
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.Hook
import space.linuxct.glyphworks.toyengine.editor.Slot
import space.linuxct.glyphworks.toyengine.editor.EditResult
import space.linuxct.glyphworks.ui.theme.GlyphDropdownMenu

private val BlockGap = 6.dp

/** The collapsible logic tree: three hooks, each a vertical branch of steps with `+ Add Action` at the end. */
@Composable
fun ToyTreeView(holder: EditorHolder, modifier: Modifier = Modifier) {
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev
    val tree = holder.state.tree
    BlockDragHost(holder, modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HookBranch(R.string.toy_hook_start, Hook.START, tree.start, Hook.START.fn in tree.disabledHooks, holder)
            HookBranch(R.string.toy_hook_press, Hook.PRESS, tree.press, Hook.PRESS.fn in tree.disabledHooks, holder)
            HookBranch(R.string.toy_hook_tick, Hook.TICK, tree.tick, Hook.TICK.fn in tree.disabledHooks, holder)
        }
    }
}

@Composable
private fun HookBranch(title: Int, hook: Hook, nodes: List<TNode>, disabled: Boolean, holder: EditorHolder) {
    var open by rememberSaveable(hook) { mutableStateOf(true) }
    val label = stringResource(title)
    val slot = Slot.Root(hook)
    Column(Modifier.testTag("hook-${hook.name}").demoTarget(DemoTarget.TOY_HOOK, hook.ordinal)) {
        val header = if (open) Modifier else Modifier.blockGap(slot, nodes.size)
        Row(header.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).blockState(disabled).clickable { open = !open },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(if (open) R.string.toy_collapse else R.string.toy_expand))
                BlockText(label, disabled, Modifier.padding(start = 4.dp))
            }
            if (nodes.isNotEmpty() || disabled) {
                BlockMenu(holder, label, "hook-${hook.name}", disabled) { holder.state.setDisabled(slot, !disabled) }
            }
        }
        if (open) NodeList(nodes, slot, holder, disabled)
    }
}

@Composable
private fun Modifier.blockState(disabled: Boolean, inherited: Boolean = false): Modifier {
    if (!disabled) return this
    val label = stringResource(if (inherited) R.string.toy_disabled_by_parent else R.string.toy_disabled)
    return semantics { stateDescription = label }
}

@Composable
private fun BlockText(
    text: String,
    disabled: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleSmall,
    color: Color = Color.Unspecified,
) {
    Text(
        text, modifier, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
        color = if (disabled) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f) else color,
        textDecoration = if (disabled) TextDecoration.LineThrough else null,
    )
}

/** A branch line down the left, one step per row, and the add slot at the bottom. */
@Composable
private fun NodeList(nodes: List<TNode>, slot: Slot, holder: EditorHolder, inherited: Boolean) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier.padding(start = 10.dp).drawBehind {
            drawLine(line, Offset(0f, 0f), Offset(0f, size.height - 14.dp.toPx()), strokeWidth = 2.dp.toPx())
        }.padding(start = 14.dp),
        verticalArrangement = Arrangement.spacedBy(BlockGap),
    ) {
        nodes.forEachIndexed { index, node ->
            NodeRow(node, holder, inherited, slot, index, nodes.getOrNull(index - 1))
        }
        val adding = (holder.selection as? Selection.AddAt)?.slot == slot
        TextButton(
            onClick = { holder.selection = Selection.AddAt(slot) },
            modifier = Modifier.blockGap(slot, nodes.size).testTag("add-${slotTag(slot)}").then(
                if (slot is Slot.Root) Modifier.demoTarget(DemoTarget.TOY_ADD, slot.hook.ordinal) else Modifier,
            ),
        ) {
            Text(
                stringResource(R.string.toy_add_action),
                color = if (adding) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

internal fun slotTag(s: Slot): String = when (s) {
    is Slot.Root -> s.hook.name
    is Slot.Body -> "body${s.nodeId}"
    is Slot.Branch -> "branch${s.nodeId}-${s.index}"
    is Slot.Else -> "else${s.nodeId}"
}

@Composable
private fun NodeRow(n: TNode, holder: EditorHolder, inherited: Boolean, parent: Slot, index: Int, previous: TNode?) {
    val disabled = inherited || n.disabled
    val selected = (holder.selection as? Selection.Edit)?.nodeId == n.id
    val title = stringResource(titleRes(actionOf(n)))
    val call = (n as? TDo)?.call as? Call
    val detail = if (call?.fn == "show_number") {
        stringResource(R.string.toy_number_summary, detailOf(n), ToySerializer.expr(call.args[1]))
    } else detailOf(n)
    Column(
        modifier = if (draggingBlock(n.id)) Modifier.alpha(0.35f) else Modifier,
        verticalArrangement = Arrangement.spacedBy(BlockGap),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(
                    if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(10.dp),
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).blockState(disabled, inherited)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.toy_drawer_edit_title)) {
                        holder.selection = Selection.Edit(n.id)
                    }
                    .blockGap(parent, index, n, previous)
                    .testTag("node-${n.id}")
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                BlockText(title, disabled)
                if (detail.isNotEmpty()) BlockText(
                    detail, disabled, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BlockMenu(holder, title, n.id.toString(), disabled, inherited, n) { holder.state.setDisabled(n.id, !n.disabled) }
        }
        // children
        when (n) {
            is TIf -> {
                n.branches.forEachIndexed { i, b ->
                    val slot = Slot.Branch(n.id, i)
                    if (i > 0) BranchLabel(
                        holder, n.id, slot, stringResource(R.string.toy_branch_elif) + " " + expressionSummary(b.cond),
                        "${n.id}-$i", b.disabled, disabled,
                    )
                    NodeList(b.body, slot, holder, disabled || b.disabled)
                }
                n.orelse?.let {
                    val slot = Slot.Else(n.id)
                    BranchLabel(holder, n.id, slot, stringResource(R.string.toy_branch_else), "${n.id}-else", n.elseDisabled, disabled)
                    NodeList(it, slot, holder, disabled || n.elseDisabled)
                }
            }
            is TFor -> NodeList(n.body, Slot.Body(n.id), holder, disabled)
            is TWhile -> NodeList(n.body, Slot.Body(n.id), holder, disabled)
            else -> {}
        }
    }
}

@Composable
private fun BranchLabel(holder: EditorHolder, id: Int, slot: Slot, text: String, tag: String, off: Boolean, inherited: Boolean) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f).heightIn(min = 48.dp).blockState(inherited || off, inherited)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.toy_edit_branch)) {
                    holder.selection = Selection.Edit(id)
                }
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
                .testTag("branch-edit-$tag"),
            contentAlignment = Alignment.CenterStart,
        ) { BlockText(text, inherited || off) }
        if (!inherited) BlockMenu(holder, text, "branch-$tag", off) { holder.state.setDisabled(slot, !off) }
    }
}

@Composable
private fun BlockMenu(
    holder: EditorHolder, title: String, tag: String, disabled: Boolean,
    inherited: Boolean = false, n: TNode? = null, toggle: () -> EditResult,
) {
    var open by remember(tag) { mutableStateOf(false) }
    val state = holder.state
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("menu-$tag")) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.toy_step_options, title))
        }
        GlyphDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val label = when {
                inherited -> R.string.toy_disabled_by_parent
                disabled -> R.string.toy_enable
                else -> R.string.toy_disable
            }
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                enabled = !inherited,
                onClick = { open = false; holder.run(toggle) },
            )
            if (n == null) return@GlyphDropdownMenu
            DropdownMenuItem(
                text = { Text(stringResource(R.string.toy_move_up)) },
                enabled = state.canMove(n.id, -1),
                onClick = { open = false; holder.run { state.move(n.id, -1) } },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.toy_move_down)) },
                enabled = state.canMove(n.id, +1),
                onClick = { open = false; holder.run { state.move(n.id, +1) } },
            )
            DropdownMenuItem(text = { Text(stringResource(R.string.toy_duplicate)) }, onClick = { open = false; holder.run { state.duplicate(n.id) } })
            DropdownMenuItem(text = { Text(stringResource(R.string.toy_delete)) }, onClick = { open = false; holder.delete(n.id) })
        }
    }
}
