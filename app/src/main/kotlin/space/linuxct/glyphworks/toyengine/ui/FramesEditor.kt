package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog

private enum class ArtworkKind(val deleteTitle: Int) {
    FRAME(R.string.toy_delete_frame_title),
    ANIMATION(R.string.toy_delete_animation_title),
}

private data class ArtworkDeletion(val kind: ArtworkKind, val name: String)

/**
 * A toy's animations. Drawing is not done here: "Open frame editor" opens the same frame and
 * animation editor that designs use, on this animation, and brings the result back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FramesEditor(holder: EditorHolder) {
    // `holder` is the same object after every edit, so without reading its revision Compose would
    // skip this function and the lists would never redraw.
    @Suppress("UNUSED_VARIABLE") val rev = holder.rev
    val state = holder.state
    val toy = state.toy
    var picked by remember { mutableStateOf<String?>(null) }
    var pendingDeletion by remember { mutableStateOf<ArtworkDeletion?>(null) }
    val delete = stringResource(R.string.toy_delete)
    val animName = picked?.takeIf { it in toy.animation } ?: toy.animation.keys.firstOrNull()

    Text(stringResource(R.string.toy_animations), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.toy_frame_editor_hint), style = MaterialTheme.typography.bodySmall)
    if (toy.animation.isEmpty()) Text(stringResource(R.string.toy_no_animations), color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in toy.animation.keys) {
            val selected = n == animName
            val scheme = MaterialTheme.colorScheme
            Surface(
                modifier = Modifier.minimumInteractiveComponentSize().combinedClickable(
                    role = Role.Button,
                    onClick = { picked = n },
                    onLongClickLabel = delete,
                    onLongClick = { pendingDeletion = ArtworkDeletion(ArtworkKind.ANIMATION, n) },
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
            picked = name
            holder.editArtwork(name)
        }, modifier = Modifier.testTag("new-anim")) { Text(stringResource(R.string.toy_new_animation)) }
    }
    animName?.let { name ->
        val anim = toy.animation.getValue(name)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val first = toy.framedata[anim.frames.firstOrNull()]
            MatrixDisc(first?.toBuffer() ?: IntArray(CELLS), Modifier.size(72.dp))
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.toy_anim_steps_summary, anim.frames.size, ToySerializer.num(anim.dif)), style = MaterialTheme.typography.bodyMedium)
                Text(anim.frames.distinct().joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { holder.editArtwork(name) }, modifier = Modifier.testTag("edit-frames")) { Text(stringResource(R.string.toy_edit_frames)) }
            TextButton(
                onClick = { pendingDeletion = ArtworkDeletion(ArtworkKind.ANIMATION, name) },
                modifier = Modifier.testTag("delete-anim"),
            ) { Text(delete) }
        }
    }

    // ---- frames: the pictures an animation or Show Frame uses ------------------------------------
    Text(stringResource(R.string.toy_frames), style = MaterialTheme.typography.titleLarge)
    val usesPolygons = toy.code.contains("poly(")
    if (toy.framedata.isEmpty()) Text(
        stringResource(if (usesPolygons) R.string.toy_frames_none_polygons else R.string.toy_frames_none),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("frames-note"),
    ) else {
        if (usesPolygons) Text(stringResource(R.string.toy_frames_polygons_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("frames-note"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((n, f) in toy.framedata) androidx.compose.foundation.layout.Column(
                Modifier.combinedClickable(
                    role = Role.Button,
                    onClick = { holder.editFrame(n) },
                    onLongClickLabel = delete,
                    onLongClick = { pendingDeletion = ArtworkDeletion(ArtworkKind.FRAME, n) },
                ).testTag("frame-$n"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MatrixDisc(f.toBuffer(), Modifier.size(64.dp))
                Text(n, style = MaterialTheme.typography.labelSmall, maxLines = 1)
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
    pendingDeletion?.let { target ->
        GlyphAlertDialog(
            onDismissRequest = { pendingDeletion = null },
            title = { Text(stringResource(target.kind.deleteTitle, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeletion = null
                        holder.run {
                            when (target.kind) {
                                ArtworkKind.FRAME -> state.deleteFrame(target.name)
                                ArtworkKind.ANIMATION -> state.deleteAnimation(target.name)
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm-artwork-delete"),
                ) { Text(delete) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletion = null }) { Text(stringResource(R.string.toy_builder_cancel)) }
            },
        )
    }
}

internal fun freshName(base: String, taken: Set<String>): String {
    var i = 1
    while ("$base$i" in taken) i++
    return "$base$i"
}
