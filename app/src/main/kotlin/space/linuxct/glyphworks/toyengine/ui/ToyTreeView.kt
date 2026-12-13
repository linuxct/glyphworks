package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.design.DemoTarget
import space.linuxct.glyphworks.ui.design.demoTarget
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.Hook
import space.linuxct.glyphworks.toyengine.editor.Slot
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.ui.theme.GlyphDropdownMenu

private val BlockGap = 6.dp

/** The collapsible logic tree: three hooks, each a vertical branch of steps with `+ Add Action` at the end. */
@Composable
fun ToyTreeView(holder: EditorHolder, modifier: Modifier = Modifier) {
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev
    val tree = holder.state.tree
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HookBranch(R.string.toy_hook_start, Hook.START, tree.start, holder)
        HookBranch(R.string.toy_hook_press, Hook.PRESS, tree.press, holder)
        HookBranch(R.string.toy_hook_tick, Hook.TICK, tree.tick, holder)
    }
}

@Composable
private fun HookBranch(title: Int, hook: Hook, nodes: List<TNode>, holder: EditorHolder) {
    var open by rememberSaveable(hook) { mutableStateOf(true) }
    Column(Modifier.testTag("hook-${hook.name}").demoTarget(DemoTarget.TOY_HOOK, hook.ordinal)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(if (open) R.string.toy_collapse else R.string.toy_expand))
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp))
        }
        if (open) NodeList(nodes, Slot.Root(hook), holder)
    }
}

/** A branch line down the left, one step per row, and the add slot at the bottom. */
@Composable
private fun NodeList(nodes: List<TNode>, slot: Slot, holder: EditorHolder) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier.padding(start = 10.dp).drawBehind {
            drawLine(line, Offset(0f, 0f), Offset(0f, size.height - 14.dp.toPx()), strokeWidth = 2.dp.toPx())
        }.padding(start = 14.dp),
        verticalArrangement = Arrangement.spacedBy(BlockGap),
    ) {
        for (n in nodes) NodeRow(n, holder)
        val adding = (holder.selection as? Selection.AddAt)?.slot == slot
        TextButton(
            onClick = { holder.selection = Selection.AddAt(slot) },
            modifier = Modifier.testTag("add-${slotTag(slot)}").then(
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
private fun NodeRow(n: TNode, holder: EditorHolder) {
    val selected = (holder.selection as? Selection.Edit)?.nodeId == n.id
    val title = stringResource(titleRes(actionOf(n)))
    val detail = detailOf(n)
    Column(verticalArrangement = Arrangement.spacedBy(BlockGap)) {
        Row(
            Modifier.fillMaxWidth()
                .background(
                    if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    RoundedCornerShape(10.dp),
                )
                .clickable { holder.selection = Selection.Edit(n.id) }
                .padding(start = 12.dp)
                .testTag("node-${n.id}")
                .semantics { contentDescription = "$title $detail" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            NodeMenu(n, holder)
        }
        // children
        when (n) {
            is TIf -> {
                n.branches.forEachIndexed { i, b ->
                    if (i > 0) BranchLabel(R.string.toy_branch_elif, ExprText(b.cond), "branch-edit-${n.id}-$i") { holder.selection = Selection.Edit(n.id) }
                    NodeList(b.body, Slot.Branch(n.id, i), holder)
                }
                n.orelse?.let { BranchLabel(R.string.toy_branch_else, "", "branch-edit-${n.id}-else") { holder.selection = Selection.Edit(n.id) }; NodeList(it, Slot.Else(n.id), holder) }
            }
            is TFor -> NodeList(n.body, Slot.Body(n.id), holder)
            is TWhile -> NodeList(n.body, Slot.Body(n.id), holder)
            else -> {}
        }
    }
}

private fun ExprText(e: Expr) = space.linuxct.glyphworks.toyengine.editor.ExprKinds.pretty(e)

@Composable
private fun BranchLabel(res: Int, detail: String, tag: String, onClick: () -> Unit) {
    // a row you can tap, like the if above it: it opens the same editor, with this branch's condition in it
    val text = stringResource(res) + if (detail.isEmpty()) "" else " $detail"
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
            .testTag(tag)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 2)
        Icon(Icons.Filled.Edit, stringResource(R.string.toy_edit_branch), Modifier.padding(end = 12.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NodeMenu(n: TNode, holder: EditorHolder) {
    var open by remember { mutableStateOf(false) }
    val state: ToyEditorState = holder.state
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp).testTag("menu-${n.id}")) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.toy_more))
        }
        GlyphDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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
