package space.linuxct.glyphworks.toyengine.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*

private enum class ArtworkKind(val deleteTitle: Int) {
    FRAME(R.string.toy_delete_frame_title),
    ANIMATION(R.string.toy_delete_animation_title),
}

private data class ArtworkDeletion(val kind: ArtworkKind, val name: String, val fromButton: Boolean = false)

/**
 * A toy's animations. Drawing is not done here: "Open frame editor" opens the same frame and
 * animation editor that designs use, on this animation, and brings the result back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FramesEditor(holder: EditorHolder) {
    val scroll = rememberScrollState()
    var picked by remember { mutableStateOf<String?>(null) }
    var pendingDeletion by remember { mutableStateOf<ArtworkDeletion?>(null) }
    var returnTo by remember { mutableStateOf<ArtworkDeletion?>(null) }
    val target = pendingDeletion
    if (target != null) {
        val cancel = { pendingDeletion = null; returnTo = target }
        BackHandler(onBack = cancel)
        val title = stringResource(target.kind.deleteTitle, target.name)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).semantics { paneTitle = title },
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = cancel) { Text(stringResource(R.string.toy_builder_cancel)) }
                Button(
                    onClick = {
                        pendingDeletion = null
                        holder.run {
                            when (target.kind) {
                                ArtworkKind.FRAME -> holder.state.deleteFrame(target.name)
                                ArtworkKind.ANIMATION -> holder.state.deleteAnimation(target.name)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                    modifier = Modifier.testTag("confirm-artwork-delete"),
                ) { Text(stringResource(R.string.toy_delete)) }
            }
        }
        return
    }
    Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ArtworkList(holder, picked, onPick = { picked = it }, returnTo = returnTo, onReturn = { returnTo = null }) {
            holder.dismissAlert()
            pendingDeletion = it
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtworkList(
    holder: EditorHolder,
    picked: String?,
    onPick: (String) -> Unit,
    returnTo: ArtworkDeletion?,
    onReturn: () -> Unit,
    onDelete: (ArtworkDeletion) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev
    val state = holder.state
    val toy = state.toy
    val delete = stringResource(R.string.toy_delete)
    val requester = remember { FocusRequester() }
    fun origin(kind: ArtworkKind, name: String, fromButton: Boolean = false) =
        if (returnTo?.kind == kind && returnTo.name == name && returnTo.fromButton == fromButton) Modifier.focusRequester(requester) else Modifier
    if (returnTo != null) LaunchedEffect(returnTo) {
        requester.requestFocus()
        onReturn()
    }
    val animName = picked?.takeIf { it in toy.animation } ?: toy.animation.keys.firstOrNull()

    Text(stringResource(R.string.toy_animations), style = MaterialTheme.typography.titleLarge)
    Text(
        stringResource(if (toy.animation.isEmpty()) R.string.toy_no_animations else R.string.toy_frame_editor_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in toy.animation.keys) {
            val selected = n == animName
            val scheme = MaterialTheme.colorScheme
            Surface(
                modifier = origin(ArtworkKind.ANIMATION, n).minimumInteractiveComponentSize().combinedClickable(
                    role = Role.Button,
                    onClick = { onPick(n) },
                    onLongClickLabel = delete,
                    onLongClick = { onDelete(ArtworkDeletion(ArtworkKind.ANIMATION, n)) },
                ).semantics { this.selected = selected }.testTag("animation-$n"),
                shape = FilterChipDefaults.shape,
                color = if (selected) scheme.secondaryContainer else scheme.surface,
                contentColor = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant),
            ) {
                Text(n, Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        OutlinedButton(onClick = {
            val name = freshName("anim", toy.animation.keys)
            onPick(name)
            holder.editArtwork(name)
        }, modifier = Modifier.testTag("new-anim")) { Text(stringResource(R.string.toy_new_animation)) }
    }
    animName?.let { name ->
        val anim = toy.animation.getValue(name)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val first = toy.framedata[anim.frames.firstOrNull()]
            MatrixDisc(first?.toBuffer() ?: IntArray(CELLS), Modifier.size(72.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(pluralStringResource(R.plurals.toy_anim_steps_summary, anim.frames.size, anim.frames.size, ToySerializer.num(anim.dif)), style = MaterialTheme.typography.bodyMedium)
                Text(anim.frames.distinct().joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { holder.editArtwork(name) }, modifier = Modifier.testTag("edit-frames")) { Text(stringResource(R.string.toy_edit_frames)) }
            TextButton(
                onClick = { onDelete(ArtworkDeletion(ArtworkKind.ANIMATION, name, fromButton = true)) },
                modifier = origin(ArtworkKind.ANIMATION, name, fromButton = true).testTag("delete-anim"),
            ) { Text(delete) }
        }
    }

    // ---- frames: the pictures an animation or Show Frame uses ------------------------------------
    Text(stringResource(R.string.toy_frames), style = MaterialTheme.typography.titleLarge)
    val usesPolygons = remember(toy.code) {
        toy.code.lineSequence().any { "poly(" in it && !it.trimStart().startsWith('#') }
    }
    if (toy.framedata.isEmpty()) Text(
        stringResource(if (usesPolygons) R.string.toy_frames_none_polygons else R.string.toy_frames_none),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("frames-note"),
    ) else {
        if (usesPolygons) Text(stringResource(R.string.toy_frames_polygons_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("frames-note"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((n, f) in toy.framedata) Column(
                origin(ArtworkKind.FRAME, n).combinedClickable(
                    role = Role.Button,
                    onClick = { holder.editFrame(n) },
                    onLongClickLabel = delete,
                    onLongClick = { onDelete(ArtworkDeletion(ArtworkKind.FRAME, n)) },
                ).testTag("frame-$n"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MatrixDisc(f.toBuffer(), Modifier.size(64.dp))
                Text(n, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            val name = freshName("frame", toy.framedata.keys)
            if (holder.run { state.setFrame(name, ToyFrame()) } == space.linuxct.glyphworks.toyengine.editor.EditResult.Applied) holder.editFrame(name)
        }, modifier = Modifier.testTag("new-frame")) { Text(stringResource(R.string.toy_new_frame)) }
        // What the toy looks like a moment into its run, kept as a picture you can edit
        OutlinedButton(onClick = {
            val name = freshName("snapshot", toy.framedata.keys)
            holder.run { state.setFrame(name, ToyThumbnail.snapshot(toy)) }
        }, modifier = Modifier.testTag("snapshot")) { Text(stringResource(R.string.toy_snapshot)) }
    }
}

internal fun freshName(base: String, taken: Set<String>): String {
    var i = 1
    while ("$base$i" in taken) i++
    return "$base$i"
}
