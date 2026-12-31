package space.linuxct.glyphworks.toyengine.editor

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.ui.EditorHolder

class BlockMoveTest {
    private val start = Slot.Root(Hook.START)
    private fun state(code: String) = ToyEditorState(Toy(code = code)) { 1L }

    @Test fun `an if moves as one subtree into and out of a loop with all branches and switches intact`() {
        val code = """
            def on_start():
             if False:
              x=1
             #elif True:
              #x=2
             else:
              #stop()
              x=3
             for p in polys():
              pass
        """.trimIndent()
        val s = state(code)
        val parent = s.tree.start.first()
        val loop = s.tree.start.last()
        assertEquals(EditResult.Applied, s.moveTo(parent.id, Slot.Body(loop.id), 0))
        val nested = s.code
        assertSame(parent, (s.tree.start.single() as TFor).body.single())
        assertEquals(ToyCode.parse(nested), s.tree.toProgram())
        assertNull(Harness(nested).start().v("x"))
        assertTrue(s.undo())
        assertFalse(s.canUndo)
        assertEquals(code, s.code)
        assertTrue(s.redo())
        assertEquals(nested, s.code)
        assertEquals(EditResult.Applied, s.moveTo(parent.id, start, 1))
        assertSame(parent, s.tree.start.last())
        assertTrue(s.code.contains("for p in polys():\n  pass\n if False:"))
        assertEquals(3L, Harness(s.code).start().v("x"))
    }

    @Test fun `insertion uses the original gap in either direction and no-op moves do not dirty history`() {
        val s = state("def on_start():\n a=1\n b=2\n c=3\n d=4")
        val initial = s.toy
        for (index in 1..2) assertEquals(EditResult.Applied, s.moveTo(2, start, index))
        assertSame(initial, s.toy)
        assertFalse(s.canUndo)
        assertEquals(EditResult.Applied, s.moveTo(2, start, 4))
        assertEquals(listOf(1, 3, 4, 2), s.tree.start.map { it.id })
        assertEquals(EditResult.Applied, s.moveTo(2, start, 0))
        assertEquals(listOf(2, 1, 3, 4), s.tree.start.map { it.id })
        assertEquals(EditResult.Applied, s.moveTo(1, Slot.Root(Hook.PRESS), 0))
        assertEquals(1, s.tree.press.single().id)
        assertEquals(1L, Harness(s.code).start().press().v("a"))
    }

    @Test fun `every conditional arm accepts a loop and its children without changing the others`() {
        val s = state("def on_start():\n if False:\n  pass\n elif True:\n  pass\n else:\n  pass\n while every(0.1,False):\n  x=1")
        val loop = s.tree.start.last()
        for (slot in listOf(Slot.Branch(1, 0), Slot.Else(1), Slot.Branch(1, 1))) {
            assertEquals(EditResult.Applied, s.moveTo(loop.id, slot, 0))
            val condition = s.tree.start.single() as TIf
            val branch = if (slot is Slot.Branch) condition.branches[slot.index].body else condition.orelse!!
            assertSame(loop, branch.single())
            assertEquals(3, s.nodeCount())
            assertEquals(ToyCode.parse(s.code), s.tree.toProgram())
        }
        assertEquals(EditResult.Applied, s.moveTo(3, Slot.Branch(1, 1), 1))
        assertEquals(1L, Harness(s.code).start().v("x"))
    }

    @Test fun `self descendants missing rows and stale destinations cannot lose or duplicate blocks`() {
        val s = state("def on_start():\n if True:\n  while every(1,False):\n   for p in polys():\n    stop()\n else:\n  pass")
        val tree = s.tree
        for (slot in listOf(Slot.Branch(1, 0), Slot.Else(1), Slot.Body(2), Slot.Body(3), Slot.Body(4), Slot.Branch(1, 2), Slot.Else(42))) {
            assertTrue(slot.toString(), s.moveTo(1, slot, 0) is EditResult.Rejected)
        }
        assertTrue(s.moveTo(42, start, 0) is EditResult.Rejected)
        assertTrue(s.moveTo(2, start, -1) is EditResult.Rejected)
        assertTrue(s.moveTo(2, start, 2) is EditResult.Rejected)
        assertSame(tree, s.tree)
        assertFalse(s.canUndo)
    }

    @Test fun `moving a downloaded read out of a disabled block cannot grant it access`() {
        val key = "android.os.Build.MODEL"
        val s = state("def on_start():\n #if True:\n  #name=system_read(\"$key\",\"?\")\n #stop()\n pass")
        val prefs = FakePrefs()
        val editor = EditorHolder(s).apply { onUserEdit = { before, after -> ToyAccess.recordEdit(prefs, "copy", before, after) } }
        assertTrue(ToyRequests.from(s.toy).keys.isEmpty())
        assertEquals(EditResult.Applied, editor.run { s.moveTo(2, start, 2) })
        val requests = ToyRequests.from(s.toy)
        assertEquals(listOf(key), requests.customKeys)
        assertFalse(ToyAccess.allowed(prefs, "copy", requests))
        assertEquals(EditResult.Applied, editor.run { s.moveTo(2, Slot.Branch(1, 0), 0) })
        assertTrue(ToyRequests.from(s.toy).keys.isEmpty())
        assertTrue(s.find(3)!!.disabled)
    }

    @Test fun `moves over nesting or byte limits are refused atomically`() {
        val deep = state(buildString {
            append("def on_start():")
            repeat(2) {
                repeat(24) { append("\n" + " ".repeat(it + 1) + "if True:") }
                append("\n" + " ".repeat(25) + "x=1")
            }
        })
        val before = deep.tree
        val error = deep.moveTo(26, Slot.Branch(24, 0), 1) as EditResult.Rejected
        assertTrue(error.reason.contains("deep"))
        assertSame(before, deep.tree)
        assertFalse(deep.canUndo)

        val empty = Toy(code = "def on_start():\n if True:\n  x=1\n y=\"\"", modified = 1L)
        val payload = "x".repeat(ToyBudget.MAX_BYTES - ToyBudget.measure(empty).bytes)
        val full = empty.copy(code = empty.code.replace("\"\"", "\"$payload\""))
        val s = ToyEditorState(full) { 1L }
        assertTrue(s.moveTo(3, Slot.Branch(1, 0), 1) is EditResult.Blocked)
        assertSame(full, s.toy)
        assertFalse(s.canUndo)
    }
}
