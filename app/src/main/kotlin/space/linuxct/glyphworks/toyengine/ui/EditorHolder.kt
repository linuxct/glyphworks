package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.*

/** What the bottom half shows. */
sealed interface Selection {
    data object None : Selection
    data class AddAt(val slot: Slot) : Selection
    data class Edit(val nodeId: Int) : Selection
    data object Frames : Selection
}

/**
 * Makes the plain [ToyEditorState] observable. Every edit goes through [run], which bumps [rev];
 * composables read [rev] so they redraw, and a blocked or rejected edit lands in [alert].
 */
class EditorHolder(val state: ToyEditorState, private val onChanged: (Toy) -> Unit = {}) {
    var rev by mutableIntStateOf(0)
        private set
    var selection by mutableStateOf<Selection>(Selection.None)
    var alert by mutableStateOf<Alert?>(null)

    /** Only explicit block edits and applied Code drafts count as the person's own choices. */
    internal var onUserEdit: ((before: Toy, after: Toy) -> Unit)? = null

    /** Opens the app's frame editor on animation [name] (set by the screen's host). */
    var editArtwork: (String) -> Unit = {}

    /** Opens the app's frame editor on the single frame [name]. */
    var editFrame: (String) -> Unit = {}

    data class Alert(val limit: Boolean, val message: String)

    fun run(op: () -> EditResult): EditResult {
        val r = runQuiet(userEdit = true, op)
        when (r) {
            is EditResult.Applied -> dismissAlert()
            is EditResult.Blocked -> alert = Alert(true, r.message)
            is EditResult.Rejected -> alert = Alert(false, r.reason)
        }
        return r
    }

    /** Like [run], but the caller shows the outcome itself. An assistant replacement
     * is not a user decision about the individual queries it contains. */
    fun runQuiet(userEdit: Boolean, op: () -> EditResult): EditResult {
        val before = state.toy
        val r = op()
        if (r is EditResult.Applied) {
            if (userEdit && before.code != state.code) onUserEdit?.invoke(before, state.toy)
            onChanged(state.toy)
        }
        rev++
        return r
    }

    /** Adds [node] at [slot] and opens it for editing. */
    fun add(slot: Slot, node: TNode) {
        if (run { state.insert(slot, node) } == EditResult.Applied) selection = Selection.Edit(node.id)
    }

    fun delete(id: Int) {
        if (run { state.delete(id) } == EditResult.Applied && (selection as? Selection.Edit)?.nodeId == id) selection = Selection.None
    }

    fun undo() = navigateHistory(state::undo)

    fun redo() = navigateHistory(state::redo)

    private fun navigateHistory(restore: () -> Boolean) {
        if (!restore()) return
        val sel = selection
        if (sel is Selection.Edit && state.find(sel.nodeId) == null) selection = Selection.None
        onChanged(state.toy)
        rev++
    }

    fun dismissAlert() { alert = null }
}
