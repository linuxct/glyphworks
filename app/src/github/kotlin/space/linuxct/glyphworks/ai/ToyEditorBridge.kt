package space.linuxct.glyphworks.ai

import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.ai.GlyphToolContext
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyDesignBridge
import space.linuxct.glyphworks.toyengine.editor.EditResult
import space.linuxct.glyphworks.toyengine.ui.EditorHolder
import space.linuxct.glyphworks.toyengine.ui.Selection

/** All reads and commits run on the editor thread. The scratch panel has no library entry. */
internal class ToyEditorBridge(
    id: String,
    private val title: () -> String,
    private val holder: EditorHolder,
    private val hasDraft: () -> Boolean,
) : GlyphEditorBridge {
    val chatId = FeedIds.toy(id)
    val current get() = holder.state.toy
    private val panel = ToyDesignBridge.toDesign(Toy(), "art")

    override fun snapshot() = GlyphToolContext(
        design = panel.copy(id = chatId, name = title()),
        openVariant = PokemonCodename.BELLSPROUT,
        toy = current,
    )

    override fun apply(design: Design) = GlyphApplyResult.Refused("Only a complete toy can be applied here.")

    fun matches(expected: Toy) = current == expected && !hasDraft() && holder.selection == Selection.None

    fun replace(expected: Toy, next: Toy): String? {
        if (!matches(expected)) return "The user is editing the toy or it changed. Keep their work and ask them to retry."
        return when (val result = holder.runQuiet(userEdit = false) {
            holder.state.replaceContent(next.code, next.framedata, next.animation)
        }) {
            EditResult.Applied -> null
            is EditResult.Blocked -> result.message
            is EditResult.Rejected -> result.reason
        }
    }

    fun revert(before: Toy, after: Toy) {
        if (!matches(after)) return
        // Use the ordinary history entry, so the builder's Redo key works after a chat undo.
        // A recreated activity may have loaded the same toy from disk with no undo stack.
        if (holder.state.undoTarget == before) holder.undo() else replace(after, before)
    }
}
