package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.editor.EditResult
import space.linuxct.glyphworks.toyengine.editor.Hook
import space.linuxct.glyphworks.toyengine.editor.Slot
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.toyengine.ui.ToyCodeFormat

class DisabledBlocksTest {
    private fun roundTrip(source: String): String {
        val parsed = ToyCode.parse(source)
        val compact = ToyCode.serialize(parsed)
        assertEquals(parsed, ToyTree.from(parsed).toProgram())
        assertEquals(parsed, ToyCode.parse(compact))
        assertEquals(parsed, ToyCode.parse(ToyCodeFormat.pretty(compact)))
        val exported = ToyJson.encode(Toy(code = compact))
        val loaded = (ToyJson.decode(exported) as ToyJson.Result.Ok).toy
        assertEquals(compact, ToyCode.serialize(ToyEditorState(loaded).tree.toProgram()))
        return compact
    }

    @Test fun `comments survive reload but neither conditions nor disabled side effects run`() {
        val source = roundTrip("""
            # a note, not a statement
            def on_start():
              title = 'Room #3'  # trailing note
              n = 1
              # if 1/0:
                # n=2
              # elif True:
                # stop()
              # else:
                # wait(4)
              # while every_bg(0.05,True):
                # game_mode(True)
              #for o in polys():
                #o.destroy()
              # n = 3
              n=n+4
            #def on_press():
              #n=100
            def on_tick():
              #n=n+1
        """.trimIndent())
        assertFalse(source.contains("trailing note"))
        val h = Harness(source).start().press().run(2_000)
        assertEquals("Room #3", h.v("title"))
        assertEquals(5L, h.v("n"))
        assertFalse(h.rt.stopped || h.rt.keyCapture)
        assertNull(h.rt.nextEventTime)
        assertEquals(emptyList<String>(), h.rt.errors)
    }

    @Test fun `commenting an entire elif lets execution continue to the next branch`() {
        val source = roundTrip("""
            def on_start():
              if False:
                n=0
              # elif 1/0:
              #   n=1
              elif True:
                n=2
              # else:
                # n=3
        """.trimIndent())
        val h = Harness(source).start()
        assertEquals(2L, h.v("n"))
        assertTrue(h.rt.errors.isEmpty())
        val editor = ToyEditorState(Toy(code = source))
        assertEquals(EditResult.Applied, editor.setDisabled(Slot.Branch(1, 2), true))
        assertNull(Harness(editor.code).start().v("n"))
        assertEquals(EditResult.Applied, editor.setDisabled(Slot.Else(1), false))
        assertEquals(3L, Harness(roundTrip(editor.code)).start().v("n"))
    }

    @Test fun `incomplete comments and stray branches report the original line without changing the last good toy`() {
        val state = ToyEditorState(Toy(code = "def on_start():\n n=7"))
        val original = state.toy
        for ((bad, line) in listOf(
            "def on_start():\n #if True:\n  x=1" to 3,
            "def on_start():\n #if True:\n  #x=1\n else:\n  x=2" to 4,
            "def on_start():\n if True:\n  x=1\n #else:\n  x=2" to 5,
            "def on_start():\n #while every(1,True):\n  #x=2\n  stop()" to 4,
            "def on_start():\n ##x=2" to 2,
            "def on_start():\n #x=1\n  #y=3" to 3,
            "def on_start():\n #elif False:\n  #stop()" to 2,
            "#def on_tick():\n x=1" to 2,
            "def on_start():\n #if True:\n  ##for o in polys():\n   #o.destroy()" to 4,
            "def on_start():\n #if True:\n #x=2" to 3,
            "def on_start():\n #else:\n  #pass" to 2,
        )) {
            val rejected = state.setCode(bad) as EditResult.Rejected
            assertTrue("$bad: ${rejected.reason}", rejected.reason.startsWith("line $line:"))
            assertSame(original, state.toy)
            assertFalse(state.canUndo)
        }
    }

    @Test fun `a disabled last child keeps the selected branch empty instead of falling through`() {
        val state = ToyEditorState(Toy(code = "def on_start():\n if True:\n  x=1\n else:\n  x=2\n y=3"))
        assertEquals(EditResult.Applied, state.setDisabled(2, true))
        assertTrue(state.code.contains("  #x=1\n  pass\n else:"))
        val h = Harness(roundTrip(state.code)).start()
        assertNull(h.v("x"))
        assertEquals(3L, h.v("y"))
        assertEquals(EditResult.Applied, state.setDisabled(2, false))
        assertFalse(state.code.contains("pass"))
        assertEquals(1L, Harness(state.code).start().v("x"))
    }

    @Test fun `nested switches survive replace insert duplicate move undo and restoring a parent`() {
        val state = ToyEditorState(Toy(code = "def on_start():\n if True:\n  x=1\n  y=2\n z=3"))
        fun ok(edit: EditResult) = assertEquals(EditResult.Applied, edit)
        ok(state.setDisabled(2, true))
        ok(state.setDisabled(1, true))
        ok(state.replace(TSet(2, Name("x"), IntLit(7))))
        ok(state.insert(Slot.Branch(1, 0), TSet(state.newId(), Name("added"), IntLit(4))))
        assertEquals(listOf("z"), state.context().vars)
        ok(state.duplicate(1))
        val copy = state.tree.start[1] as TIf
        assertTrue(copy.disabled)
        assertTrue(copy.branches[0].body[0].disabled)
        ok(state.move(copy.id, 1))
        val saved = roundTrip(state.code)
        assertEquals(mapOf("z" to 3L), Harness(saved).start().rt.vars)
        ok(state.setDisabled(1, false))
        assertEquals(mapOf("y" to 2L, "added" to 4L, "z" to 3L), Harness(state.code).start().rt.vars)
        assertTrue(state.undo())
        assertEquals(saved, state.code)
        assertTrue(state.redo())
        ok(state.setDisabled(2, false))
        assertEquals(7L, Harness(state.code).start().v("x"))
        ok(state.setDisabled(Slot.Root(Hook.START), true))
        ok(state.delete(4))
        assertTrue(Harness(roundTrip(state.code)).start().rt.vars.isEmpty())
        ok(state.setDisabled(Slot.Root(Hook.START), false))
        assertEquals(7L, Harness(state.code).start().v("x"))
    }

    @Test fun `disabled calls do not subscribe or count against source limits and reactivation is atomic`() {
        val code = buildString {
            appendLine("def on_start():")
            appendLine(" #if system_read(\"android.os.PowerManager.isPowerSaveMode\",False):")
            appendLine("  #v=system_read(\"weather.temperature_c\",-1)")
            appendLine("  #c=system_read(\"cell.bars\",-1)")
            for (i in 1..3) appendLine("  #n=web_json(\"https://example.org/$i\",\"value\",0)")
            append(" x=123")
        }
        val state = ToyEditorState(Toy(code = roundTrip(code)))
        val requests = ToyRequests.from(state.toy)
        assertTrue(requests.feeds.isEmpty() && requests.keys.isEmpty())
        assertFalse(requests.needsConsent || requests.needsWeather || requests.needsCellular)
        val before = state.toy
        val failure = state.setDisabled(1, false) as EditResult.Rejected
        assertTrue(failure.reason.contains("two URLs"))
        assertSame(before, state.toy)
        assertFalse(state.canUndo)
        assertEquals(EditResult.Applied, state.delete(6))
        assertEquals(EditResult.Applied, state.setDisabled(1, false))
        val next = ToyRequests.from(state.toy)
        assertEquals(2, next.feeds.size)
        assertTrue(next.needsConsent && next.needsWeather && next.needsCellular)
    }

    @Test fun `a complete selection prefixed before its indentation is still a disabled tree`() {
        val source = roundTrip("def on_tick():\n#  if True:\n#    stop()\n  n=5")
        val h = Harness(source).start().run(100)
        assertFalse(h.rt.stopped)
        assertEquals(5L, h.v("n"))
    }
}
