package space.linuxct.glyphworks.toyengine.ui

import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.EditResult
import java.io.File

/** One trip to the frame editor: put the animation in a scratch store, then read back what was left. */
object ToyArtworkSession {
    /** Writes a fresh scratch copy of animation [name]. Call off the main thread. */
    fun begin(scratch: File, toy: Toy, name: String): Boolean {
        scratch.deleteRecursively()
        return DesignStore(scratch).save(ToyDesignBridge.toDesign(toy, name))
    }

    /** What the editor left, converted; null if there is nothing there (the editor never opened). */
    fun finish(scratch: File, toy: Toy, name: String): ToyDesignBridge.Back? {
        val design = DesignStore(scratch).load(ToyDesignBridge.SCRATCH_ID) ?: return null
        scratch.deleteRecursively()
        return ToyDesignBridge.fromDesign(toy, name, design)
    }

    /** Writes a scratch copy holding frame [name] alone. Call off the main thread. */
    fun beginFrame(scratch: File, toy: Toy, name: String): Boolean {
        scratch.deleteRecursively()
        return DesignStore(scratch).save(ToyDesignBridge.frameToDesign(toy, name))
    }

    /** The frames the editor left for [name]; null if there is nothing there. */
    fun finishFrames(scratch: File, toy: Toy, name: String): Map<String, ToyFrame>? {
        val design = DesignStore(scratch).load(ToyDesignBridge.SCRATCH_ID) ?: return null
        scratch.deleteRecursively()
        return ToyDesignBridge.framesFromDesign(toy, name, design)
    }

    /** Puts the frames into the toy as one undoable step, skipping any that did not change. */
    fun applyFrames(holder: EditorHolder, frames: Map<String, ToyFrame>?) {
        if (frames == null) return
        val toy = holder.state.toy
        val changed = frames.filter { (n, f) -> toy.framedata[n]?.let { sameImage(it, f) } != true }
        if (changed.isNotEmpty()) holder.run { holder.state.setFrames(changed) }
    }

    /** Puts [back] into the toy as one undoable step, unless nothing changed. */
    fun apply(holder: EditorHolder, name: String, back: ToyDesignBridge.Back?) {
        when (back) {
            null -> Unit
            is ToyDesignBridge.Back.Rejected -> holder.run { EditResult.Rejected(back.reason) }
            is ToyDesignBridge.Back.Ok -> {
                val toy = holder.state.toy
                val unchanged = toy.animation[name] == back.animation &&
                    back.frames.all { (n, f) -> toy.framedata[n]?.let { sameImage(it, f) } == true }
                // a brand-new animation that was never drawn on is not worth keeping
                val untouchedNew = name !in toy.animation && back.frames.values.all { it.pixels.isEmpty() } && back.animation.frames.size == 1
                if (!unchanged && !untouchedNew) holder.run { holder.state.setArtwork(name, back.frames, back.animation, back.removed) }
            }
        }
    }

    private fun sameImage(a: ToyFrame, b: ToyFrame) = a.toBuffer().contentEquals(b.toBuffer())
}
