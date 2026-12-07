package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import space.linuxct.glyphworks.core.design.*
import java.io.File

class ToyImportTest {
    private fun cellsOf(vararg lit: Pair<Int, Char>): String {
        val c = CharArray(169) { '0' }; lit.forEach { (i, ch) -> c[i] = ch }; return String(c)
    }

    private fun design(frames: List<DesignFrame>, kind: DesignKind = DesignKind.DYNAMIC, key: KeyMode = KeyMode.PLAY_PAUSE, loop: Boolean = true, levels: List<Int> = DEFAULT_LEVELS) = Design(
        id = "abc", author = "me", createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-07-30T12:00:00Z",
        kind = kind, keyMode = key, loop = loop, levels = levels,
        variants = mapOf("bellsprout" to DesignVariant(frames)),
    )

    private fun ok(r: ToyImport.Result) = (r as ToyImport.Result.Ok)

    @Test fun levelsBecomePercentagesWithTheCommonOneAsDefault() {
        val f = ToyImport.toFrame(IntArray(169).also { it[3] = 4095; it[4] = 4095; it[5] = 2048; it[6] = 0 })
        assertEquals(listOf(3, 4, 5), f.pixels); assertEquals(100, f.defaultBrightness); assertEquals(mapOf(5 to 50), f.overrides)
        assertEquals(ToyFrame(), ToyImport.toFrame(IntArray(169)))
        val dim = ToyImport.toFrame(IntArray(169).also { it[0] = 2048; it[1] = 2048 })
        assertEquals(50, dim.defaultBrightness); assertTrue(dim.overrides.isEmpty())
    }

    @Test fun staticDesignKeepsOnlyItsFirstFrame() {
        val d = design(listOf(DesignFrame(120, cellsOf(10 to '2')), DesignFrame(120, cellsOf(11 to '2'))), kind = DesignKind.STATIC)
        val r = ok(ToyImport.fromDesign(d))
        assertEquals(listOf("f1"), r.toy.framedata.keys.toList()); assertTrue(r.toy.animation.isEmpty())
        val rt = ToyRuntime(r.toy, ToyClock { 0 }); rt.start()
        assertEquals(100, rt.render()[10]); assertEquals(0, rt.render()[11])
        assertEquals("me", r.toy.author); assertEquals(java.time.Instant.parse("2026-07-30T12:00:00Z").epochSecond, r.toy.modified)
    }

    @Test fun dynamicDesignBecomesAnAnimationThatPlaysOnStart() {
        val d = design(listOf(DesignFrame(100, cellsOf(1 to '2')), DesignFrame(300, cellsOf(2 to '2')), DesignFrame(200, cellsOf(3 to '2'))), loop = true)
        val toy = ok(ToyImport.fromDesign(d)).toy
        // 100, 300 and 200 ms: a 100 ms step, with the long frames held for 3 and 2 steps
        assertEquals(ToyAnimation(listOf("f1", "f2", "f2", "f2", "f3", "f3"), 0.1, true), toy.animation["main"])
        var t = 0L
        val rt = ToyRuntime(toy, ToyClock { t }); rt.start()
        assertEquals(100, rt.render()[1])
        t = 100; rt.advance(); assertEquals(100, rt.render()[2])
        t = 350; rt.advance(); assertEquals("f2 is held for its full 300 ms", 100, rt.render()[2])
        t = 400; rt.advance(); assertEquals(100, rt.render()[3])
        t = 600; rt.advance(); assertEquals(100, rt.render()[1])   // looped
    }

    @Test fun playOnceDesignWaitsForAPress() {
        val d = design(listOf(DesignFrame(100, cellsOf(1 to '2')), DesignFrame(100, cellsOf(2 to '2'))), key = KeyMode.PLAY_ONCE)
        val toy = ok(ToyImport.fromDesign(d)).toy
        var t = 0L
        val rt = ToyRuntime(toy, ToyClock { t }); rt.start()
        assertEquals(100, rt.render()[1]); t = 500; rt.advance(); assertEquals(100, rt.render()[1])
        rt.press(); t = 600; rt.advance(); assertEquals(100, rt.render()[2]); assertTrue(rt.vars.isEmpty() && rt.errors.isEmpty())
        t = 1000; rt.advance(); assertEquals(100, rt.render()[2]); assertEquals(1, rt.render().count { it > 0 })  // played once, held
    }

    @Test fun designWithoutThirteenByThirteenArtworkIsRefused() {
        val d = design(emptyList())
        assertTrue(ToyImport.fromDesign(d) is ToyImport.Result.Invalid)
        assertTrue(ToyImport.fromDesign(d.copy(variants = emptyMap())) is ToyImport.Result.Invalid)
    }

    @Test fun oversizedDesignsDropTrailingFramesToFit() {
        val frames = List(120) { i -> DesignFrame(100, String(CharArray(169) { c -> if ((c + i) % 2 == 0) '2' else '1' })) }
        val r = ok(ToyImport.fromDesign(design(frames, levels = listOf(0, 1000, 4095))))
        assertTrue(r.framesDropped > 0)
        assertTrue(ToyBudget.measure(r.toy).bytes <= ToyBudget.MAX_BYTES)
        assertEquals(120 - r.framesDropped, r.toy.framedata.size)
        assertTrue(ToyJson.decode(ToyJson.encode(r.toy)) is ToyJson.Result.Ok)
    }

    @Test fun smallFramesStillRespectTheReadersFrameCountLimit() {
        val result = ok(ToyImport.fromDesign(design(List(ToyJson.MAX_FRAMES + 1) { DesignFrame(100, cellsOf(it to '2')) })))
        assertEquals(1, result.framesDropped)
        assertEquals(result.toy, (ToyJson.decode(ToyJson.encode(result.toy)) as ToyJson.Result.Ok).toy)
    }

    @Test fun importedToyAlwaysSurvivesTheJsonRoundTrip() {
        val d = design(List(3) { DesignFrame(120, cellsOf(it to '1', 50 to '2')) })
        val toy = ok(ToyImport.fromDesign(d)).toy
        assertEquals(toy, (ToyJson.decode(ToyJson.encode(toy)) as ToyJson.Result.Ok).toy)
    }

    @Test fun importsTheRealDesignShippedInDocs() {
        val f = File("../docs/designs/dark-knight.json")
        assumeTrue(f.exists())
        val r = ok(ToyImport.fromText(f.readText()))
        assertEquals(1, r.toy.framedata.size)
        assertTrue(r.toy.framedata["f1"]!!.pixels.isNotEmpty())
        assertTrue(ToyBudget.measure(r.toy).bytes <= ToyBudget.MAX_BYTES)
    }

    @Test fun nonDesignsAndGarbageAreRefusedWithAReason() {
        for (s in listOf("", "{}", "[1]", "not json", "{\"format\":\"nope\"}", "{\"v\":1}")) {
            val r = ToyImport.fromText(s)
            assertTrue(s, r is ToyImport.Result.Invalid && r.reason.isNotBlank())
        }
    }
}

class ImportTimingTest {
    private fun cells(vararg lit: Int) = space.linuxct.glyphworks.core.design.DesignFrames.encode(IntArray(169).also { lit.forEach { i -> it[i] = 4095 } }, listOf(0, 2048, 4095), 13)!!
    private fun design(vararg ms: Int) = space.linuxct.glyphworks.core.design.Design(
        id = "0123456789abcdef0123456789abcdef", createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-01-01T00:00:00Z",
        kind = space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC, loop = true,
        variants = mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(ms.mapIndexed { i, d -> space.linuxct.glyphworks.core.design.DesignFrame(d, cells(i + 1)) })),
    )
    private fun anim(d: space.linuxct.glyphworks.core.design.Design) = (ToyImport.fromDesign(d) as ToyImport.Result.Ok).toy.animation["main"]!!

    @Test fun evenTimingIsOneStepPerFrame() {
        assertEquals(ToyAnimation(listOf("f1", "f2", "f3"), 0.12, true), anim(design(120, 120, 120)))
    }

    @Test fun unevenTimingKeepsEveryFramesFullDuration() {
        val a = anim(design(120, 240, 120))
        assertEquals(0.12, a.dif, 1e-9); assertEquals(listOf("f1", "f2", "f2", "f3"), a.frames)
    }

    @Test fun veryShortFramesAreRaisedToTheRuntimesMinimumNotDropped() {
        val a = anim(design(20, 20, 20))
        assertEquals(0.05, a.dif, 1e-9); assertEquals(3, a.frames.size)
    }

    @Test fun absurdTimingCannotExplodeTheStepCount() {
        val a = anim(design(20, 60_000, 20))
        assertTrue(a.frames.size <= 240); assertTrue(a.dif >= 0.05)
        assertEquals(setOf("f1", "f2", "f3"), a.frames.toSet())
    }

    @Test fun theTotalLengthIsKeptToTheNearestStep() {
        for (ms in listOf(intArrayOf(100, 200, 700), intArrayOf(120, 360), intArrayOf(80, 80, 160, 240), intArrayOf(1000, 50))) {
            val a = anim(design(*ms)); val total = a.frames.size * a.dif * 1000
            assertEquals(ms.sum().toDouble(), total, a.dif * 1000 * ms.size)
        }
    }
}
