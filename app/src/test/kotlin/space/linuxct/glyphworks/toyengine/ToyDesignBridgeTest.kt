package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.core.design.*
import space.linuxct.glyphworks.toyengine.editor.EditResult
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import kotlin.random.Random

class ToyDesignBridgeTest {
    private fun frame(vararg ids: Int, b: Int = 100, o: Map<Int, Int> = emptyMap()) = ToyFrame(ids.toList(), b, o)
    private val toy = Toy(
        author = "me",
        framedata = mapOf("a" to frame(1, 2, 3), "b" to frame(4, 5, b = 50, o = mapOf(5 to 20)), "c" to frame(7, b = 75)),
        animation = mapOf("run" to ToyAnimation(listOf("a", "b", "b", "c"), 0.2, loop = false)),
    )

    private fun ok(b: ToyDesignBridge.Back) = b as ToyDesignBridge.Back.Ok

    @Test fun openingAndClosingUnchangedChangesNothing() {
        val d = ToyDesignBridge.toDesign(toy, "run")
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", d))
        assertEquals(toy.animation["run"], back.animation)
        for ((n, f) in toy.framedata) assertEquals(n, f, back.frames[n])
        assertTrue(back.removed.isEmpty())
    }

    @Test fun holdsBecomeOneLongerFrameAndBack() {
        val d = ToyDesignBridge.toDesign(toy, "run")
        val frames = d.variantFor(PokemonCodename.BELLSPROUT)!!.frames
        assertEquals(3, frames.size)
        assertEquals(listOf(200, 400, 200), frames.map { it.durationMs })
        assertEquals(DesignKind.DYNAMIC, d.kind); assertFalse(d.loop)
    }

    @Test fun theEditorsPaletteIsTheToysOwnBrightnessValues() {
        val d = ToyDesignBridge.toDesign(toy, "run")
        assertEquals(listOf(0, 20, 50, 75, 100).map { Math.round(it * 4095 / 100.0).toInt() }, d.levels)
        assertTrue(DesignCodec.validate(d) is DesignCodec.Result.Ok)
        assertEquals(setOf(0, 2048, 4095), ToyDesignBridge.toDesign(Toy(framedata = mapOf("x" to frame(1)), animation = mapOf("x" to ToyAnimation(listOf("x"), 0.1))), "x").levels.toSet())
    }

    @Test fun everyBrightnessPercentSurvivesTheTripExactly() {
        val t = Toy(framedata = mapOf("x" to ToyFrame((0..30).toList(), 100, (0..30).associateWith { it * 3 + 1 }.filterValues { it <= 100 })), animation = mapOf("x" to ToyAnimation(listOf("x"), 0.1)))
        val back = ok(ToyDesignBridge.fromDesign(t, "x", ToyDesignBridge.toDesign(t, "x")))
        assertEquals(t.framedata["x"]!!.toBuffer().toList(), back.frames["x"]!!.toBuffer().toList())
    }

    @Test fun tooManyBrightnessValuesAreSharedNotLost() {
        val t = Toy(framedata = mapOf("x" to ToyFrame((0..80).toList(), 100, (0..80).associateWith { it + 1 }.filterValues { it < 100 })), animation = mapOf("x" to ToyAnimation(listOf("x"), 0.1)))
        val d = ToyDesignBridge.toDesign(t, "x")
        assertTrue(d.levels.size <= 36); assertTrue(DesignCodec.validate(d) is DesignCodec.Result.Ok)
        val back = ok(ToyDesignBridge.fromDesign(t, "x", d)).frames["x"]!!
        assertEquals(t.framedata["x"]!!.pixels, back.pixels)
    }

    @Test fun aNewAnimationOpensAsOneBlankFrame() {
        val d = ToyDesignBridge.toDesign(toy, "fresh")
        assertEquals(1, d.variantFor(PokemonCodename.BELLSPROUT)!!.frames.size)
        assertEquals("one frame still opens as an animation so frames can be added", DesignKind.DYNAMIC, d.kind)
        val back = ok(ToyDesignBridge.fromDesign(toy, "fresh", d))
        assertEquals(listOf("fresh_1"), back.animation.frames); assertTrue(back.frames["fresh_1"]!!.pixels.isEmpty())
    }

    private fun edited(f: (List<DesignFrame>) -> List<DesignFrame>): Design {
        val d = ToyDesignBridge.toDesign(toy, "run")
        val v = d.variantFor(PokemonCodename.BELLSPROUT)!!
        return d.copy(variants = mapOf(PokemonCodename.BELLSPROUT.codename to v.copy(frames = f(v.frames))))
    }
    private fun cells(d: Design, vararg lit: Int): String {
        val top = d.levels.last()
        return DesignFrames.encode(IntArray(169).also { lit.forEach { i -> it[i] = top } }, d.levels, 13)!!
    }

    @Test fun anEditedFrameKeepsItsNameSoShowFrameStillPointsAtIt() {
        val d0 = ToyDesignBridge.toDesign(toy, "run")
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0], it[1].copy(cells = cells(d0, 10, 11)), it[2]) }))
        assertEquals(listOf("a", "b", "b", "c"), back.animation.frames)
        assertEquals(listOf(10, 11), back.frames["b"]!!.pixels)
    }

    @Test fun anInsertedFrameGetsANewNameAndTheRestKeepTheirs() {
        val d0 = ToyDesignBridge.toDesign(toy, "run")
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0], DesignFrame(200, cells(d0, 50)), it[1], it[2]) }))
        assertEquals(listOf("a", "run_1", "b", "b", "c"), back.animation.frames)
        assertEquals(toy.framedata["b"], back.frames["b"]); assertEquals(toy.framedata["c"], back.frames["c"])
    }

    @Test fun deletingAFrameReportsItRemovedAndDuplicatesShareOneName() {
        val d0 = ToyDesignBridge.toDesign(toy, "run")
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0], it[0]) }))
        assertEquals(listOf("a", "a"), back.animation.frames); assertEquals(setOf("b", "c"), back.removed)
        assertEquals(1, back.frames.size)
    }

    @Test fun reorderingMovesTheFramesAndTheirNamesTogether() {
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { it.reversed() }))
        assertEquals(listOf("c", "b", "b", "a"), back.animation.frames)
        for ((n, f) in toy.framedata) assertEquals(f, back.frames[n])
    }

    @Test fun uneventimingBecomesAStepDelayWithRepeats() {
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0].copy(durationMs = 300), it[1].copy(durationMs = 100), it[2].copy(durationMs = 200)) }))
        assertEquals(0.1, back.animation.dif, 1e-9)
        assertEquals(listOf("a", "a", "a", "b", "c", "c"), back.animation.frames)
    }

    @Test fun timingBelowTheRuntimeMinimumIsRaised() {
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { it.map { f -> f.copy(durationMs = 20) } }))
        assertEquals(0.05, back.animation.dif, 1e-9); assertEquals(3, back.animation.frames.size)
    }

    @Test fun absurdTimingCannotExplodeTheStepCount() {
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0].copy(durationMs = 20), it[1].copy(durationMs = 60_000)) }))
        assertTrue(back.animation.frames.size <= 240); assertTrue(back.animation.dif > 0)
    }

    @Test fun loopComesBackFromTheDesign() {
        val d = ToyDesignBridge.toDesign(toy, "run").copy(loop = true)
        assertTrue(ok(ToyDesignBridge.fromDesign(toy, "run", d)).animation.loop)
    }

    @Test fun anEmptyOrUnreadableDesignIsRefused() {
        val d = ToyDesignBridge.toDesign(toy, "run")
        assertTrue(ToyDesignBridge.fromDesign(toy, "run", d.copy(variants = emptyMap())) is ToyDesignBridge.Back.Rejected)
        assertTrue(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0].copy(cells = "zz")) }) is ToyDesignBridge.Back.Rejected)
    }

    @Test fun applyingGoesThroughTheBudgetAsOneUndoStep() {
        val s = ToyEditorState(toy)
        val d0 = ToyDesignBridge.toDesign(toy, "run")
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", edited { listOf(it[0], DesignFrame(200, cells(d0, 50))) }))
        assertEquals(EditResult.Applied, s.setArtwork("run", back.frames, back.animation, back.removed))
        // the new frame stands where b stood, so it is b now; c was only used here
        assertEquals(listOf("a", "b"), s.toy.animation["run"]!!.frames)
        assertEquals(listOf(50), s.toy.framedata["b"]!!.pixels)
        assertFalse(s.toy.framedata.containsKey("c"))
        assertTrue(s.undo()); assertEquals(toy.framedata, s.toy.framedata)
    }

    @Test fun framesTheCodeStillShowAreNotDeleted() {
        val t = toy.copy(code = "def on_start():\n show_frame(\"c\")")
        val s = ToyEditorState(t)
        val d0 = ToyDesignBridge.toDesign(t, "run")
        val back = ok(ToyDesignBridge.fromDesign(t, "run", ToyDesignBridge.toDesign(t, "run").let { d -> d.copy(variants = mapOf("bellsprout" to d.variantFor(PokemonCodename.BELLSPROUT)!!.let { v -> v.copy(frames = v.frames.take(1)) })) }))
        assertEquals(EditResult.Applied, s.setArtwork("run", back.frames, back.animation, back.removed))
        assertTrue(s.toy.framedata.containsKey("c")); assertFalse(s.toy.framedata.containsKey("b"))
    }

    @Test fun anEditThatBustsTheCapIsBlockedWhole() {
        val s = ToyEditorState(toy)
        val big = (0 until 60).map { DesignFrame(100, cells(ToyDesignBridge.toDesign(toy, "run"), *IntArray(40) { k -> (it * 7 + k) % 169 })) }
        val d = ToyDesignBridge.toDesign(toy, "run").let { d -> d.copy(variants = mapOf("bellsprout" to DesignVariant(big))) }
        val back = ok(ToyDesignBridge.fromDesign(toy, "run", d))
        val before = s.toy
        val r = s.setArtwork("run", back.frames, back.animation, back.removed)
        assertTrue(r is EditResult.Blocked); assertEquals(before, s.toy)
    }

    @Test fun randomEditsAlwaysComeBackValid() {
        val r = Random(11)
        repeat(300) {
            val t = Toy(framedata = (1..r.nextInt(1, 6)).associate { "f$it" to ToyFrame(List(r.nextInt(0, 30)) { r.nextInt(169) }.distinct().sorted(), listOf(100, 50, 33, 80)[r.nextInt(4)]) },
                animation = emptyMap())
            val names = t.framedata.keys.toList()
            val anim = ToyAnimation(List(r.nextInt(1, 8)) { names[r.nextInt(names.size)] }, listOf(0.05, 0.1, 0.25, 1.0)[r.nextInt(4)], r.nextBoolean())
            val withAnim = t.copy(animation = mapOf("m" to anim))
            val back = ok(ToyDesignBridge.fromDesign(withAnim, "m", ToyDesignBridge.toDesign(withAnim, "m")))
            // same picture at every step, same speed
            assertEquals(anim.dif, back.animation.dif, 1e-9)
            assertEquals(anim.frames.map { withAnim.framedata[it]!!.toBuffer().toList() }, back.animation.frames.map { back.frames[it]!!.toBuffer().toList() })
            assertEquals(anim.loop, back.animation.loop)
            ToyEditorState(withAnim).also { assertEquals(EditResult.Applied, it.setArtwork("m", back.frames, back.animation, back.removed)) }
        }
    }
}

class ToyFramesTest {
    private fun frame(vararg ids: Int, b: Int = 100, o: Map<Int, Int> = emptyMap()) = ToyFrame(ids.toList(), b, o)
    private val toy = Toy(framedata = mapOf("a" to frame(1, 2, 3), "b" to frame(4, 5, b = 50, o = mapOf(5 to 20))))

    @Test fun aRenderBecomesAFrameWithTheCommonBrightnessAsItsDefault() {
        val f = ToyFrames.fromPercent(IntArray(169).also { it[3] = 100; it[4] = 100; it[5] = 40; it[6] = 100 })
        assertEquals(listOf(3, 4, 5, 6), f.pixels); assertEquals(100, f.defaultBrightness); assertEquals(mapOf(5 to 40), f.overrides)
        assertEquals(ToyFrame(), ToyFrames.fromPercent(IntArray(169)))
    }

    @Test fun aSnapshotOfAPolygonToyIsThePictureItDrawsNow() {
        val hopper = ToySamples.all().first { it.name == "Hopper" }.toy
        val snap = ToyThumbnail.snapshot(hopper, 700)
        assertTrue("the ground, the runner and the score dot", snap.pixels.size >= 8)
        assertEquals(snap, ToyThumbnail.snapshot(hopper, 700))                         // repeatable
        val frames = ToyEditorState(hopper.copy(framedata = emptyMap()))
        assertEquals(EditResult.Applied, frames.setFrame("snapshot1", snap))
        val rt = ToyRuntime(frames.toy.copy(code = "def on_start():\n show_frame(\"snapshot1\")"), ToyClock { 0 }).also { it.start() }
        assertEquals("showing the snapshot reproduces the picture", ToyThumbnail.cells(hopper, 700).map { it > 0 }, rt.render().map { it > 0 })
    }

    @Test fun everyStarterToyHasASnapshotThatFitsAndRoundTrips() {
        for (s in ToySamples.all()) {
            val snap = ToyThumbnail.snapshot(s.toy)
            val state = ToyEditorState(s.toy)
            assertEquals(s.name, EditResult.Applied, state.setFrame("snapshot1", snap))
            assertEquals(snap, (ToyJson.decode(ToyJson.encode(state.toy)) as ToyJson.Result.Ok).toy.framedata["snapshot1"])
        }
    }

    @Test fun aSingleFrameOpensAsOneFrameAndComesBackInPlace() {
        val d = ToyDesignBridge.frameToDesign(toy, "b")
        assertEquals("b", d.name); assertEquals(1, d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames.size)
        assertEquals(space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC, d.kind)
        val back = ToyDesignBridge.framesFromDesign(toy, "b", d)!!
        assertEquals(setOf("b"), back.keys); assertEquals(toy.framedata["b"]!!.toBuffer().toList(), back["b"]!!.toBuffer().toList())
    }

    @Test fun framesAddedInTheEditorBecomeNewFramesAndNothingIsLost() {
        val d = ToyDesignBridge.frameToDesign(toy, "a")
        val v = d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!
        val two = d.copy(variants = mapOf("bellsprout" to v.copy(frames = v.frames + v.frames + v.frames)))
        val back = ToyDesignBridge.framesFromDesign(toy, "a", two)!!
        assertEquals(listOf("a", "a_2", "a_3"), back.keys.toList())
        val taken = toy.copy(framedata = toy.framedata + ("a_2" to ToyFrame()))
        assertEquals(listOf("a", "a_3", "a_4"), ToyDesignBridge.framesFromDesign(taken, "a", two)!!.keys.toList())
    }

    @Test fun unreadableOrEmptyEditorOutputIsNull() {
        val d = ToyDesignBridge.frameToDesign(toy, "a")
        assertNull(ToyDesignBridge.framesFromDesign(toy, "a", d.copy(variants = emptyMap())))
        val v = d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!
        assertNull(ToyDesignBridge.framesFromDesign(toy, "a", d.copy(variants = mapOf("bellsprout" to v.copy(frames = listOf(v.frames[0].copy(cells = "zz")))))))
    }

    @Test fun setFramesIsOneUndoStepAndGuardedByTheCap() {
        val s = ToyEditorState(toy)
        assertEquals(EditResult.Applied, s.setFrames(mapOf("c" to frame(9), "d" to frame(10))))
        assertEquals(setOf("a", "b", "c", "d"), s.toy.framedata.keys); assertTrue(s.undo()); assertEquals(setOf("a", "b"), s.toy.framedata.keys)
        assertTrue(s.setFrames(mapOf("bad name" to frame(1))) is EditResult.Rejected)
        val big = (1..60).associate { "f$it" to ToyFrame((0 until 100).toList()) }
        assertTrue(s.setFrames(big) is EditResult.Blocked); assertEquals(setOf("a", "b"), s.toy.framedata.keys)
    }
}

class AnimationDesignTest {
    private fun frame(vararg ids: Int, b: Int = 100) = ToyFrame(ids.toList(), b)
    private val shared = Toy(
        author = "ann", framedata = mapOf("f1" to frame(1, 2), "f2" to frame(3, b = 50)),
        animation = mapOf("main" to ToyAnimation(listOf("f1", "f2"), 0.2, loop = true)),
        code = "def on_start():\n play_anim(\"main\")",
    )

    @Test fun aSharedAnimationBecomesAValidEditableDesign() {
        val d = ToyDesignBridge.animationDesign(shared, "Sunrise", "ann")
        assertEquals("Sunrise", d.name); assertEquals("ann", d.author); assertTrue(d.loop)
        assertEquals(space.linuxct.glyphworks.core.design.KeyMode.PLAY_PAUSE, d.keyMode)
        assertTrue(space.linuxct.glyphworks.core.design.DesignCodec.validate(d) is space.linuxct.glyphworks.core.design.DesignCodec.Result.Ok)
        assertEquals(listOf(200, 200), d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames.map { it.durationMs })
        assertTrue("a fresh id, never one the sharer chose", space.linuxct.glyphworks.core.design.DesignCodec.isSafeId(d.id))
        assertNotEquals(d.id, ToyDesignBridge.animationDesign(shared, "Sunrise", "ann").id)
    }

    @Test fun disabledPressActionsDoNotTurnOffLoopingPlayback() {
        val once = shared.copy(code = "def on_press():\n #play_anim(\"main\",0.2,False)")
        assertEquals(space.linuxct.glyphworks.core.design.KeyMode.PLAY_PAUSE, ToyDesignBridge.animationDesign(once, "x", "").keyMode)
    }

    @Test fun aPressToPlayAnimationStaysPressToPlay() {
        val once = shared.copy(animation = mapOf("main" to ToyAnimation(listOf("f1", "f2"), 0.2, loop = false)), code = "def on_start():\n show_frame(\"f1\")\ndef on_press():\n play_anim(\"main\",0.2,False)")
        assertEquals(space.linuxct.glyphworks.core.design.KeyMode.PLAY_ONCE, ToyDesignBridge.animationDesign(once, "x", "").keyMode)
    }

    @Test fun aStaticDesignSharedAsOneFrameComesBackAsOneFrame() {
        val still = Toy(framedata = mapOf("f1" to frame(5, 6)), code = "def on_start():\n show_frame(\"f1\")")
        val d = ToyDesignBridge.animationDesign(still, "Still", "")
        assertEquals(1, d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames.size)
        assertTrue(space.linuxct.glyphworks.core.design.DesignCodec.validate(d) is space.linuxct.glyphworks.core.design.DesignCodec.Result.Ok)
    }

    @Test fun garbageIsStillAValidDesign() {
        val d = ToyDesignBridge.animationDesign(Toy(), "  " + "n".repeat(200), "a".repeat(200))
        assertTrue(d.name.length <= 64 && d.author.length <= 64)
        assertTrue(space.linuxct.glyphworks.core.design.DesignCodec.validate(d) is space.linuxct.glyphworks.core.design.DesignCodec.Result.Ok)
    }

    @Test fun anAnimationSurvivesBeingSharedAndInstalled() {
        // design -> (share) toy file -> (install) design, picture for picture and beat for beat
        fun cells(vararg lit: Int) = space.linuxct.glyphworks.core.design.DesignFrames.encode(IntArray(169).also { lit.forEach { i -> it[i] = 4095 } }, listOf(0, 2048, 4095), 13)!!
        val original = space.linuxct.glyphworks.core.design.Design(
            id = "0123456789abcdef0123456789abcdef", name = "Wave", author = "me", createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-01-01T00:00:00Z",
            kind = space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC, loop = true,
            variants = mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(listOf(
                space.linuxct.glyphworks.core.design.DesignFrame(120, cells(10, 11)), space.linuxct.glyphworks.core.design.DesignFrame(240, cells(20)), space.linuxct.glyphworks.core.design.DesignFrame(120, cells(30, 31, 32)),
            ))),
        )
        val file = (ToyImport.fromDesign(original) as ToyImport.Result.Ok).toy
        val text = ToyJson.encode(file); assertTrue(text.toByteArray().size <= 5120)
        val installed = ToyDesignBridge.animationDesign((ToyJson.decode(text) as ToyJson.Result.Ok).toy, original.name, original.author)
        val a = original.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames
        val b = installed.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames
        assertEquals(a.map { it.durationMs }, b.map { it.durationMs })
        fun lit(d: space.linuxct.glyphworks.core.design.Design, f: space.linuxct.glyphworks.core.design.DesignFrame) =
            space.linuxct.glyphworks.core.design.DesignFrames.decode(f.cells, d.levels, 13)!!.withIndex().filter { it.value > 0 }.map { it.index }
        assertEquals(a.map { lit(original, it) }, b.map { lit(installed, it) })
        assertEquals(original.loop, installed.loop)
    }
}
