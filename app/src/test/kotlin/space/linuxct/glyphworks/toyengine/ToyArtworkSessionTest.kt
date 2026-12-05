package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.linuxct.glyphworks.core.design.*
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.toyengine.ui.EditorHolder
import space.linuxct.glyphworks.toyengine.ui.ToyArtworkSession
import java.io.File

class ToyArtworkSessionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scratch get() = File(tmp.root, "toy-edit")
    private val toy = Toy(
        framedata = mapOf("a" to ToyFrame(listOf(1, 2)), "b" to ToyFrame(listOf(3))),
        animation = mapOf("run" to ToyAnimation(listOf("a", "b"), 0.2)),
    )

    private fun holder(t: Toy = toy) = EditorHolder(ToyEditorState(t) { 1L })

    @Test fun theEditorOpensTheScratchDesignThroughTheRealStore() {
        assertTrue(ToyArtworkSession.begin(scratch, toy, "run"))
        val d = DesignStore(scratch).load(ToyDesignBridge.SCRATCH_ID)!!
        assertEquals("run", d.name); assertEquals(2, d.variantFor(PokemonCodename.BELLSPROUT)!!.frames.size)
        assertFalse("never touches the app's own designs", File(tmp.root, "designs").exists())
    }

    @Test fun leavingWithoutChangesChangesNothingAndCleansUp() {
        ToyArtworkSession.begin(scratch, toy, "run")
        val back = ToyArtworkSession.finish(scratch, toy, "run")
        val h = holder(); val before = h.state.toy
        ToyArtworkSession.apply(h, "run", back)
        assertEquals(before, h.state.toy); assertFalse(h.state.canUndo)
        assertFalse(scratch.exists())
    }

    @Test fun drawingInTheEditorComesBackAsOneUndoableStep() {
        ToyArtworkSession.begin(scratch, toy, "run")
        val store = DesignStore(scratch)
        val d = store.load(ToyDesignBridge.SCRATCH_ID)!!
        val v = d.variantFor(PokemonCodename.BELLSPROUT)!!
        val top = d.levels.last()
        val drawn = DesignFrames.encode(IntArray(169).also { it[100] = top }, d.levels, 13)!!
        store.save(d.copy(variants = mapOf("bellsprout" to v.copy(frames = v.frames + DesignFrame(200, drawn)))))
        val h = holder()
        ToyArtworkSession.apply(h, "run", ToyArtworkSession.finish(scratch, toy, "run"))
        assertEquals(3, h.state.toy.animation["run"]!!.frames.size)
        assertEquals(listOf(100), h.state.toy.framedata[h.state.toy.animation["run"]!!.frames.last()]!!.pixels)
        assertTrue(h.state.canUndo); h.undo()
        assertEquals(toy.animation, h.state.toy.animation)
    }

    @Test fun anAnimationNeverDrawnOnIsNotCreated() {
        ToyArtworkSession.begin(scratch, toy, "fresh")
        val h = holder()
        ToyArtworkSession.apply(h, "fresh", ToyArtworkSession.finish(scratch, toy, "fresh"))
        assertFalse(h.state.toy.animation.containsKey("fresh")); assertFalse(h.state.canUndo)
    }

    @Test fun nothingLeftBehindMeansNothingToApply() {
        assertNull(ToyArtworkSession.finish(scratch, toy, "run"))
        val h = holder(); ToyArtworkSession.apply(h, "run", null); assertEquals(toy, h.state.toy)
    }

    @Test fun overTheCapNothingIsAppliedAndThePersonIsTold() {
        ToyArtworkSession.begin(scratch, toy, "run")
        val store = DesignStore(scratch); val d = store.load(ToyDesignBridge.SCRATCH_ID)!!
        val v = d.variantFor(PokemonCodename.BELLSPROUT)!!
        val many = List(50) { i ->
            val lit = kotlin.random.Random(i).let { r -> (0 until 169).shuffled(r).take(70).toSet() }   // 50 different pictures
            DesignFrame(200, DesignFrames.encode(IntArray(169) { c -> if (c in lit) d.levels.last() else 0 }, d.levels, 13)!!)
        }
        store.save(d.copy(variants = mapOf("bellsprout" to v.copy(frames = many))))
        val h = holder()
        ToyArtworkSession.apply(h, "run", ToyArtworkSession.finish(scratch, toy, "run"))
        assertEquals(toy.framedata, h.state.toy.framedata)
        assertTrue(h.alert!!.limit)
    }
}

class ToyFrameSessionTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scratch get() = File(tmp.root, "toy-edit")
    private val toy = Toy(framedata = mapOf("a" to ToyFrame(listOf(1, 2)), "b" to ToyFrame(listOf(3))))
    private fun holder() = EditorHolder(ToyEditorState(toy) { 1L })

    @Test fun leavingTheFrameEditorWithoutChangesChangesNothing() {
        assertTrue(ToyArtworkSession.beginFrame(scratch, toy, "a"))
        val h = holder(); ToyArtworkSession.applyFrames(h, ToyArtworkSession.finishFrames(scratch, toy, "a"))
        assertEquals(toy, h.state.toy); assertFalse(h.state.canUndo); assertFalse(scratch.exists())
    }

    @Test fun drawingOnAFrameReplacesThatFrameInOneUndoStep() {
        ToyArtworkSession.beginFrame(scratch, toy, "a")
        val store = DesignStore(scratch); val d = store.load(ToyDesignBridge.SCRATCH_ID)!!
        val v = d.variantFor(PokemonCodename.BELLSPROUT)!!
        val drawn = DesignFrames.encode(IntArray(169).also { it[100] = d.levels.last() }, d.levels, 13)!!
        store.save(d.copy(variants = mapOf("bellsprout" to v.copy(frames = listOf(DesignFrame(200, drawn))))))
        val h = holder(); ToyArtworkSession.applyFrames(h, ToyArtworkSession.finishFrames(scratch, toy, "a"))
        assertEquals(listOf(100), h.state.toy.framedata["a"]!!.pixels); assertEquals(toy.framedata["b"], h.state.toy.framedata["b"])
        h.undo(); assertEquals(toy.framedata, h.state.toy.framedata)
    }

    @Test fun nothingLeftBehindMeansNothingToApply() {
        assertNull(ToyArtworkSession.finishFrames(scratch, toy, "a"))
        val h = holder(); ToyArtworkSession.applyFrames(h, null); assertEquals(toy, h.state.toy)
    }
}
