package space.linuxct.glyphworks.toyengine.editor

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.*
import kotlin.random.Random

class ToyEditorStateTest {
    private fun state(code: String = "", toy: Toy = Toy()) = ToyEditorState(toy.copy(code = code)) { 1_700_000_000L }
    private fun ToyEditorState.ok(r: EditResult) { assertEquals(EditResult.Applied, r) }
    private fun ToyEditorState.add(slot: Slot, action: Action): TNode {
        val (n, why) = starter(action); assertNotNull(why, n); ok(insert(slot, n!!)); return n
    }
    private val frames = mapOf("a" to ToyFrame(listOf(1)), "b" to ToyFrame(listOf(2)))

    @Test fun startsFromExistingCodeAndKeepsItCanonical() {
        val s = state("def on_start():\n x=1\ndef on_tick():\n x=x+1")
        assertEquals(1, s.tree.start.size); assertEquals(1, s.tree.tick.size)
        assertEquals("def on_start():\n x=1\ndef on_tick():\n x=x+1", ToyCode.serialize(s.tree.toProgram()))
    }

    @Test fun addingEveryActionInEverySlotProducesParsableCode() {
        val s = ToyEditorState(Toy(framedata = frames, animation = mapOf("r" to ToyAnimation(listOf("a", "b"), 0.1))))
        val p = s.add(Slot.Root(Hook.START), Action.CREATE_POLY)
        val iff = s.add(Slot.Root(Hook.TICK), Action.IF) as TIf
        s.ok(s.insert(Slot.Branch(iff.id, 0), s.starter(Action.SET_VAR).first!!))
        val whl = s.add(Slot.Root(Hook.PRESS), Action.WHILE) as TWhile
        s.add(Slot.Body(whl.id), Action.MOVE_POLY)
        val fe = s.add(Slot.Root(Hook.TICK), Action.FOR_EACH) as TFor
        s.add(Slot.Body(fe.id), Action.STOP)
        s.add(Slot.Root(Hook.START), Action.SHOW_FRAME)
        s.add(Slot.Root(Hook.START), Action.PLAY_ANIM)
        s.add(Slot.Branch(iff.id, 0), Action.SHOW_NUMBER)
        s.add(Slot.Root(Hook.PRESS), Action.SHOW_TEXT)
        // an else only exists once the If has one
        assertTrue(s.insert(Slot.Else(iff.id), s.starter(Action.STOP).first!!) is EditResult.Rejected)
        s.ok(s.replace(TIf(iff.id, (s.find(iff.id) as TIf).branches, emptyList())))
        s.ok(s.insert(Slot.Else(iff.id), s.starter(Action.STOP).first!!))
        val program = ToyCode.parse(s.code)
        assertEquals(program, s.tree.toProgram())
        assertEquals(s.code, ToyCode.serialize(program))
        assertNotNull(s.find(p.id))
        assertEquals(12, s.nodeCount())
    }

    @Test fun aThirdWebEndpointCannotMakeTheSavedToyUnreadable() {
        val state = state("def on_start():\n x=web_json(\"https://example.org/a\",\"value\",0)\n y=web_json(\"https://example.org/b\",\"value\",0)\n z=0")
        val previous = state.toy
        val target = state.tree.start.last() as TSet
        val newValue = ExprKinds.default(ExprKind.WEB_JSON, state.context())
        val result = state.replace(TSet(target.id, target.target, newValue))
        assertTrue(result is EditResult.Rejected)
        assertEquals(previous, state.toy)
        assertSame(target, state.find(target.id))
        assertFalse(state.canUndo)
    }

    @Test fun startersExplainWhenTheyCannotBeMade() {
        val s = ToyEditorState(Toy())
        assertNull(s.starter(Action.MOVE_POLY).first); assertEquals("Create a polygon first.", s.starter(Action.MOVE_POLY).second)
        assertEquals("Add a frame first.", s.starter(Action.SHOW_FRAME).second)
        assertEquals("Add an animation first.", s.starter(Action.PLAY_ANIM).second)
        assertNotNull(s.starter(Action.STOP).first)
    }

    @Test fun startersPickFreshNames() {
        val s = state("def on_start():\n x=1\n p=poly((1,1))\n o=2")
        assertEquals("x2", ((s.starter(Action.SET_VAR).first as TSet).target as Name).id)
        assertEquals("p2", ((s.starter(Action.CREATE_POLY).first as TSet).target as Name).id)
        assertEquals("o2", (s.starter(Action.FOR_EACH).first as TFor).v)
    }

    @Test fun contextFindsVariablesPolysAndTags() {
        val s = state(
            "def on_start():\n n=0\n d=poly((1,1),tag=\"dino\")\n c=poly((5,5),tag=\"cactus\")\ndef on_tick():\n for o in polys(\"cactus\"):\n  m=n+1",
            Toy(framedata = frames, animation = mapOf("r" to ToyAnimation(listOf("a"), 0.1))),
        )
        val c = s.context()
        assertEquals(listOf("n", "m", "d", "c", "o"), c.vars)
        assertEquals(listOf("d", "c", "o"), c.polyVars)
        assertEquals(listOf("dino", "cactus"), c.tags)
        assertEquals(listOf("a", "b"), c.frames); assertEquals(listOf("r"), c.animations)
    }

    @Test fun replaceDeleteDuplicateMove() {
        val s = state("def on_start():\n a=1\n b=2\n if a:\n  c=3\n  d=4")
        val a = s.tree.start[0] as TSet; val iff = s.tree.start[2] as TIf
        s.ok(s.replace(TSet(a.id, Name("a"), IntLit(99))))
        assertTrue(s.code.contains("a=99"))
        s.ok(s.move(a.id, +1)); assertTrue(s.code.indexOf("b=2") < s.code.indexOf("a=99"))
        assertFalse(s.canMove(a.id, -5)); assertTrue(s.canMove(a.id, -1))
        s.ok(s.move(a.id, -1)); assertTrue(s.code.indexOf("a=99") < s.code.indexOf("b=2"))
        s.ok(s.move(a.id, -1))   // already first: nothing changes, still a valid edit
        val before = s.tree.start.size
        s.ok(s.duplicate(iff.id))
        assertEquals(before + 1, s.tree.start.size)
        val ids = ArrayList<Int>()
        fun walk(l: List<TNode>) { for (n in l) { ids.add(n.id); walk(ToyEditorState.children(n)) } }
        walk(s.tree.start)
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(2, Regex("if a:").findAll(s.code).count())
        s.ok(s.delete(iff.id)); assertEquals(1, Regex("if a:").findAll(s.code).count())
        assertTrue(s.delete(424242) is EditResult.Rejected)
        assertTrue(s.insert(Slot.Body(424242), a) is EditResult.Rejected)
        assertTrue(s.replace(TSet(31337, Name("q"), IntLit(1))) is EditResult.Rejected)
    }

    @Test fun historyRestoresWholeToysAndTheirBlockIdentities() {
        val s = state("def on_start():\n a=1")
        val versions = buildList {
            fun capture() { add(Triple(s.toy, s.tree, s.reading)) }
            capture()
            s.ok(s.setFrames(frames)); capture()
            s.ok(s.setAnimation("run", ToyAnimation(listOf("a", "b"), 0.2))); capture()
            s.ok(s.setArtwork("run", mapOf("c" to ToyFrame(listOf(3))), ToyAnimation(listOf("c"), 0.1), setOf("b"))); capture()
            s.add(Slot.Root(Hook.TICK), Action.PLAY_ANIM); capture()
            s.ok(s.setCode("def on_press():\n stop()")); capture()
            s.ok(s.deleteAnimation("run")); capture()
            s.ok(s.deleteFrame("c")); capture()
            s.ok(s.setAuthor("Author")); capture()
        }
        fun assertVersion(index: Int) {
            val (toy, tree, reading) = versions[index]
            assertEquals(toy, s.toy)
            assertSame(tree, s.tree)
            assertEquals(reading, s.reading)
        }
        assertFalse(s.canRedo)
        for (i in versions.lastIndex - 1 downTo 0) {
            assertTrue(s.canUndo)
            assertTrue(s.undo())
            assertVersion(i)
        }
        assertFalse(s.canUndo)
        assertFalse(s.undo())
        for (i in 1..versions.lastIndex) {
            assertTrue(s.canRedo)
            assertTrue(s.redo())
            assertVersion(i)
        }
        assertFalse(s.canRedo)
        assertFalse(s.redo())
    }

    @Test fun blockedAndUnchangedEditsPreserveRedoButANewEditDiscardsIt() {
        val s = state("def on_start():\n a=1")
        s.ok(s.setFrame("a", frames.getValue("a")))
        assertTrue(s.undo())
        assertTrue(s.setAnimation("run", ToyAnimation(listOf("a"), 0.2)) is EditResult.Rejected)
        assertTrue(s.setCode("def on_start():\n s=\"" + "x".repeat(ToyBudget.MAX_BYTES) + "\"") is EditResult.Blocked)
        s.ok(s.setCode(s.code))
        s.ok(s.move(s.tree.start[0].id, -1))
        assertTrue(s.redo())
        assertEquals(frames.getValue("a"), s.toy.framedata["a"])

        assertTrue(s.undo())
        s.ok(s.setFrame("b", frames.getValue("b")))
        assertFalse(s.canRedo)
        assertFalse(s.redo())
        assertEquals(setOf("b"), s.toy.framedata.keys)
    }

    @Test fun typingCoalescesOnlyUntilAnotherEditOrHistoryNavigation() {
        val s = state("def on_start():\n a=1")
        val id = s.tree.start[0].id
        fun type(value: Long) = s.ok(s.replace(TSet(id, Name("a"), IntLit(value)), coalesce = true))
        type(2)
        type(3)
        s.ok(s.setAuthor("Author"))
        type(4)
        assertTrue(s.undo())
        assertEquals("def on_start():\n a=3", s.code)
        assertEquals("Author", s.toy.author)
        assertTrue(s.redo())
        type(5)
        assertTrue(s.undo())
        assertEquals("def on_start():\n a=4", s.code)
        assertTrue(s.undo())
        assertTrue(s.undo())
        assertEquals("", s.toy.author)
        assertTrue(s.undo())
        assertEquals("def on_start():\n a=1", s.code)
        assertFalse(s.canUndo)
    }

    @Test fun addingBlocksAfterUndoingRawCodeCannotReuseRestoredIds() {
        val s = state("def on_start():\n a=1\n b=2\n c=3")
        s.ok(s.setCode("def on_start():\n a=1"))
        assertTrue(s.undo())
        val n = s.add(Slot.Root(Hook.START), Action.SET_VAR)
        assertSame(n, s.find(n.id))
        assertEquals(4, s.tree.start.map { it.id }.toSet().size)
        assertFalse(s.canRedo)
    }

    @Test fun modifiedIsStampedOnEdit() {
        val s = state()
        s.add(Slot.Root(Hook.START), Action.STOP)
        assertEquals(1_700_000_000L, s.toy.modified)
    }

    @Test fun framesAndAnimationsHaveRules() {
        val s = ToyEditorState(Toy())
        s.ok(s.setFrame("a", ToyFrame(listOf(1)))); s.ok(s.setFrame("b", ToyFrame(listOf(2))))
        assertTrue(s.setFrame("bad name", ToyFrame()) is EditResult.Rejected)
        assertTrue(s.setAnimation("r", ToyAnimation(listOf("zzz"), 0.1)) is EditResult.Rejected)
        assertTrue(s.setAnimation("r", ToyAnimation(listOf("a"), 0.0)) is EditResult.Rejected)
        s.ok(s.setAnimation("r", ToyAnimation(listOf("a", "b"), 0.2)))
        assertTrue("used by an animation", s.deleteFrame("a") is EditResult.Rejected)
        s.add(Slot.Root(Hook.START), Action.SHOW_FRAME)   // show_frame("a")
        s.add(Slot.Root(Hook.START), Action.PLAY_ANIM)
        assertTrue(s.deleteAnimation("r") is EditResult.Rejected)
        val show = s.tree.start[0].id; val play = s.tree.start[1].id
        s.ok(s.delete(play)); s.ok(s.deleteAnimation("r"))
        assertTrue("still shown by code", s.deleteFrame("a") is EditResult.Rejected)
        s.ok(s.delete(show)); s.ok(s.deleteFrame("a")); s.ok(s.deleteFrame("b"))
        assertTrue(s.toy.framedata.isEmpty())
        repeat(ToyJson.MAX_FRAMES) { s.ok(s.setFrame("f$it", ToyFrame())) }
        assertTrue(s.setFrame("one-too-many", ToyFrame()) is EditResult.Rejected)
        s.ok(s.setFrame("f0", ToyFrame(listOf(5))))   // replacing an existing one is fine at the limit
    }

    @Test fun theCapBlocksAdditionsButNeverDeletions() {
        val s = ToyEditorState(Toy(framedata = mapOf("a" to ToyFrame(listOf(1)))))
        var guard = 0
        while (guard++ < 400) {
            val r = s.insert(Slot.Root(Hook.START), TSet(s.newId(), Name("variable_name_${guard}"), Bin("+", IntLit(123456), IntLit(654321))))
            if (r is EditResult.Blocked) break
            assertEquals(EditResult.Applied, r)
        }
        assertTrue("never reached the cap", guard < 400)
        val full = s.reading.bytes
        assertTrue(full <= 5120 && full > 5000)
        val codeAtCap = s.code
        // a refused edit leaves the toy exactly as it was, however many times it is tried
        repeat(3) {
            val r = s.insert(Slot.Root(Hook.START), TSet(s.newId(), Name("another_long_variable_name"), Bin("+", IntLit(123456), IntLit(654321))))
            assertTrue(r is EditResult.Blocked)
            assertEquals(codeAtCap, s.code); assertEquals(full, s.reading.bytes)
        }
        // frames and animations obey the same cap
        assertTrue(s.setFrame("zzz", ToyFrame((0 until 100).toList())) is EditResult.Blocked)
        // delete one and room appears at once
        s.ok(s.delete(s.tree.start.last().id))
        assertTrue(s.reading.bytes < full)
        s.ok(s.insert(Slot.Root(Hook.TICK), s.starter(Action.STOP).first!!))
    }

    @Test fun loadReplacesTheToyAndClearsHistory() {
        val s = state("def on_start():\n a=1")
        s.add(Slot.Root(Hook.TICK), Action.STOP)
        s.add(Slot.Root(Hook.PRESS), Action.STOP)
        assertTrue(s.undo())
        s.load(Toy(code = "def on_press():\n b=2\n c=3"))
        assertFalse(s.canUndo)
        assertFalse(s.canRedo)
        assertEquals(2, s.tree.press.size)
        val n = s.add(Slot.Root(Hook.PRESS), Action.SET_VAR)
        assertTrue(n.id > s.tree.press[1].id)
    }

    @Test fun randomEditSequencesKeepEveryInvariant() {
        val r = Random(2026)
        val s = ToyEditorState(Toy(framedata = frames, animation = mapOf("r" to ToyAnimation(listOf("a", "b"), 0.1))))
        fun allIds(): List<Int> { val out = ArrayList<Int>(); fun w(l: List<TNode>) { for (n in l) { out.add(n.id); w(ToyEditorState.children(n)) } }; w(s.tree.start); w(s.tree.press); w(s.tree.tick); return out }
        fun slots(): List<Slot> {
            val out = arrayListOf<Slot>(Slot.Root(Hook.START), Slot.Root(Hook.PRESS), Slot.Root(Hook.TICK))
            fun w(l: List<TNode>) { for (n in l) { when (n) { is TIf -> { n.branches.indices.forEach { out.add(Slot.Branch(n.id, it)) }; if (n.orelse != null) out.add(Slot.Else(n.id)) }; is TFor, is TWhile -> out.add(Slot.Body(n.id)); else -> {} }; w(ToyEditorState.children(n)) } }
            w(s.tree.start); w(s.tree.press); w(s.tree.tick); return out
        }
        repeat(2500) { step ->
            when (r.nextInt(7)) {
                0, 1, 2 -> { val (n, _) = s.starter(Action.entries[r.nextInt(Action.entries.size)]); if (n != null) s.insert(slots().random(r), n) }
                3 -> allIds().randomOrNull(r)?.let { s.delete(it) }
                4 -> allIds().randomOrNull(r)?.let { s.duplicate(it) }
                5 -> allIds().randomOrNull(r)?.let { s.move(it, if (r.nextBoolean()) 1 else -1) }
                else -> if (r.nextInt(3) == 0) s.undo() else (allIds().randomOrNull(r)?.let { id -> (s.find(id) as? TIf)?.let { n -> s.replace(TIf(n.id, n.branches, if (n.orelse == null) emptyList() else null)) } })
            }
            val ids = allIds()
            assertEquals("duplicate ids at step $step", ids.size, ids.toSet().size)
            val parsed = ToyCode.parse(s.code)
            assertEquals(parsed, s.tree.toProgram())
            assertEquals(s.code, ToyCode.serialize(parsed))
            assertTrue(s.reading.bytes <= ToyBudget.MAX_BYTES)
            assertEquals(ToyBudget.measure(s.toy), s.reading)
        }
        assertTrue(s.nodeCount() > 5)
    }
}

class ToyEditorCodeTest {
    private fun state(code: String = "") = ToyEditorState(Toy(code = code)) { 1L }

    @Test fun typedCodeReplacesTheLogicAsOneUndoStep() {
        val s = state("def on_start():\n x=1")
        assertEquals(EditResult.Applied, s.setCode("def on_start():\n  x=2\n  y=3\ndef on_tick():\n  x=x+1"))
        assertEquals("def on_start():\n x=2\n y=3\ndef on_tick():\n x=x+1", s.code)
        assertEquals(2, s.tree.start.size); assertEquals(1, s.tree.tick.size)
        assertTrue(s.undo()); assertEquals("def on_start():\n x=1", s.code); assertFalse(s.undo())
    }

    @Test fun aMistakeIsRefusedWithItsLineAndChangesNothing() {
        val s = state("def on_start():\n x=1")
        val r = s.setCode("def on_start():\n  x=\n") as EditResult.Rejected
        assertTrue(r.reason, r.reason.contains("line 2"))
        assertEquals("def on_start():\n x=1", s.code); assertFalse(s.canUndo)
        for (bad in listOf("x=1", "def foo():\n pass", "def on_start():\n  nope()", "def on_start():\n  if x:\n  y=1", "\tdef on_start():\n pass")) assertTrue(bad, s.setCode(bad) is EditResult.Rejected)
    }

    @Test fun codeThatChangesNothingIsNotAnEdit() {
        val s = state("def on_start():\n x=1")
        assertEquals(EditResult.Applied, s.setCode("def on_start():\n    x = 1   # same thing\n"))
        assertFalse(s.canUndo)
    }

    @Test fun clearingTheCodeIsAllowed() {
        val s = state("def on_start():\n x=1")
        assertEquals(EditResult.Applied, s.setCode("")); assertEquals("", s.code); assertTrue(s.undo())
    }

    @Test fun overTheCapItIsBlockedAndTheEditorKeepsWorking() {
        val s = state("def on_start():\n x=1")
        val before = s.tree.start.single().id
        assertTrue(s.setCode("def on_start():\n s=\"" + "x".repeat(5300) + "\"") is EditResult.Blocked)
        assertEquals("def on_start():\n x=1", s.code)
        // ids still never collide after a refused replacement
        assertEquals(EditResult.Applied, s.insert(Slot.Root(Hook.TICK), s.starter(Action.STOP).first!!))
        val ids = (s.tree.start + s.tree.press + s.tree.tick).map { it.id }
        assertEquals(ids.size, ids.toSet().size); assertTrue(before in ids)
    }

    @Test fun nodesAddedAfterTypedCodeGetFreshIds() {
        val s = state()
        s.setCode("def on_start():\n  a=1\n  b=2\n  c=3")
        s.insert(Slot.Root(Hook.START), s.starter(Action.STOP).first!!)
        val ids = s.tree.start.map { it.id }; assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun everyBuiltInToyCanBeEditedAsText() {
        for (sample in ToySamples.all()) {
            val s = ToyEditorState(sample.toy) { 1L }
            val asText = space.linuxct.glyphworks.toyengine.ui.ToyCodeFormat.pretty(sample.toy.code)
            assertEquals("${sample.name} reads back unchanged", EditResult.Applied, s.setCode(asText))
            assertEquals(sample.toy.code, s.code); assertFalse(s.canUndo)
        }
    }

    @Test fun waitAndGameModeAreActionsOfTheirOwn() {
        val s = state()
        val w = s.starter(Action.WAIT).first!!; val g = s.starter(Action.GAME_MODE).first!!
        s.insert(Slot.Root(Hook.START), w); s.insert(Slot.Root(Hook.START), g)
        assertEquals("def on_start():\n wait(1.0)\n game_mode(True)", s.code)
        assertEquals(Action.WAIT, space.linuxct.glyphworks.toyengine.ui.actionOf(s.tree.start[0]))
        assertEquals(Action.GAME_MODE, space.linuxct.glyphworks.toyengine.ui.actionOf(s.tree.start[1]))
        assertEquals("1.0 s", space.linuxct.glyphworks.toyengine.ui.detailOf(s.tree.start[0]))
        assertEquals("on", space.linuxct.glyphworks.toyengine.ui.detailOf(s.tree.start[1]))
    }
}

class ToyCodeFormatTest {
    @Test fun prettyIndentsByTwoAndStillMeansTheSame() {
        val code = "def on_start():\n a=1\n if a:\n  b=2\n  if b:\n   c=3\n else:\n  d=4"
        val pretty = space.linuxct.glyphworks.toyengine.ui.ToyCodeFormat.pretty(code)
        assertEquals("def on_start():\n  a=1\n  if a:\n    b=2\n    if b:\n      c=3\n  else:\n    d=4", pretty)
        assertEquals(ToyCode.parse(code), ToyCode.parse(pretty))
        assertEquals(code, ToyCode.serialize(ToyCode.parse(pretty)))
    }
}
