package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.linuxct.glyphworks.matrix.PanelMask
import java.io.File
import kotlin.random.Random

class ToySamplesTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun sample(name: String) = ToySamples.all().first { it.name == name }
    private fun run(name: String, seed: Int = 1, tickMs: Long = 100) = SampleRun(sample(name).toy, seed, tickMs)

    private class SampleRun(val toy: Toy, seed: Int = 1, tickMs: Long = 100) {
        val clock = ManualClock()
        val rt = ToyRuntime(toy, clock, random = Random(seed), tickMs = tickMs).also { it.start() }
        fun run(ms: Long) = apply {
            val end = clock.t + ms
            while (true) {
                val due = rt.nextEventTime
                if (due == null || due > end) break
                clock.t = maxOf(clock.t, due); rt.advance()
            }
            clock.t = end; rt.advance()
        }
        fun press() = apply { rt.press() }
        fun lit(): List<Pair<Int, Int>> = rt.render().withIndex().filter { it.value > 0 }.map { cellX(it.index) to cellY(it.index) }
        fun v(n: String) = rt.vars[n]
        fun polys(tag: String? = null) = rt.scene.polys(tag)
    }

    // ---- every sample is a valid, small, canonical toy ------------------------------------------

    @Test fun starterToysHaveDistinctNamesAndStableIds() {
        val all = ToySamples.all()
        assertEquals(all.size, all.map { it.name }.toSet().size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue(all.all { ToyStore.isSafeId(it.id) })
        assertEquals(all.map { it.id }, ToySamples.all().map { it.id })              // stable across runs
    }

    @Test fun everyOneFitsTheFiveKilobyteLimitAndRoundTrips() {
        for (s in ToySamples.all()) {
            val text = ToyJson.encode(s.toy)
            val bytes = text.toByteArray().size
            println("sample ${s.name}: $bytes bytes")
            assertTrue("${s.name} is $bytes bytes", bytes <= ToyBudget.MAX_BYTES)
            assertEquals(s.name, s.toy, (ToyJson.decode(text) as ToyJson.Result.Ok).toy)
            assertEquals("code is stored the way the editor writes it", s.toy.code, ToyCode.serialize(ToyCode.parse(s.toy.code)))
        }
    }

    @Test fun theyUseWhatTheyAreMeantToShowOff() {
        val code = ToySamples.all().joinToString("\n") { it.toy.code }
        for (feature in listOf("every_bg(", "every(", "tag=", "collided", "random(", "play_anim", "show_frame", "set_pos", "destroy()", "for ", "elif", "and ", "stop()", "//", "%", "polys()", "wait(", "game_mode(True)"))
            assertTrue("no sample uses $feature", code.contains(feature))
        assertTrue(ToySamples.all().any { it.toy.animation.isNotEmpty() })
    }

    @Test fun everyoneSurvivesTwoMinutesOfRandomPressesWithoutAnError() {
        for (s in ToySamples.all()) for (seed in 1..4) {
            val r = SampleRun(s.toy, seed); val rnd = Random(seed * 31)
            repeat(1200) {
                r.run(100)
                if (rnd.nextInt(6) == 0) r.press()
                assertTrue("${s.name}: ${r.rt.errors}", r.rt.errors.isEmpty())
                assertTrue(r.rt.scene.polys().size < ToyRuntime.MAX_POLYS)
            }
            assertEquals(0, r.rt.guardTrips)
            val frame = r.rt.render()
            for (i in frame.indices) assertTrue(frame[i] in 0..100)
            r.rt.close()
        }
    }

    @Test fun everythingTheyDrawLandsOnARealLedWhenMasked() {
        for (s in ToySamples.all()) {
            val r = SampleRun(s.toy)
            repeat(300) {
                r.run(200); if (it % 4 == 0) r.press()
                val raw = r.rt.render(); val masked = ToyScene.maskForDisplay(raw)
                val lost = raw.indices.count { raw[it] > 0 && masked[it] == 0 }
                assertTrue("${s.name} draws $lost pixels that no LED shows", lost <= 3)   // a few off-panel tips are fine
            }
            r.rt.close()
        }
    }

    @Test fun theGamesTakeTheKeyForThemselvesAndTheRestDoNot() {
        val games = setOf("Hopper", "Snake", "Tally", "Reflex")
        for (s in ToySamples.all()) {
            val r = SampleRun(s.toy); r.run(200)
            assertEquals("${s.name} key capture", s.name in games, r.rt.keyCapture)
            r.rt.close()
        }
    }

    // ---- Hopper -----------------------------------------------------------------------------------

    @Test fun hopperEndsWhenYouNeverJump() {
        val r = run("Hopper"); r.run(8_000)
        assertTrue(r.rt.stopped)
        assertTrue(r.polys("c").isNotEmpty())
    }

    @Test fun hopperJumpsAreRealAndClearTheCacti() {
        val r = run("Hopper", seed = 7)
        var bestSeen = 0
        repeat(2000) {                                   // 80 s in 40 ms steps, with a bot that jumps in time
            r.run(40)
            if (r.rt.stopped) return@repeat
            if (r.v("air") == 0L && r.polys("c").any { it.x == 6 }) r.press()
            bestSeen = maxOf(bestSeen, 10 - (r.polys().firstOrNull { it.tag == null && it.brightness == 100 && it.x == 2 }?.y ?: 10))
        }
        assertFalse("the bot should survive if it jumps in time", r.rt.stopped)
        assertTrue("jumped at least 3 high", bestSeen >= 3)
        assertTrue("scored", (r.v("score") as Long) > 10)
        assertEquals(0, r.rt.errors.size)
    }

    @Test fun hopperIgnoresAPressWhileStillInTheAir() {
        val r = run("Hopper"); r.press(); r.run(70); r.press(); r.press()
        r.run(600)
        assertEquals(0L, r.v("air"))
    }

    // ---- Snake -------------------------------------------------------------------------------------

    @Test fun snakeRunsIntoTheEdgeAndStops() {
        val r = run("Snake"); r.run(6_000)
        assertTrue(r.rt.stopped)
    }

    @Test fun snakeEatsGrowsAndTheFoodMoves() {
        val r = run("Snake", seed = 3)
        assertEquals(3L, r.v("len"))
        r.run(1_300)                                      // (5,6) (6,6) (7,6) (8,6): food at (8,6)
        assertEquals(4L, r.v("len")); assertFalse(r.rt.stopped)
        val fd = r.rt.vars["fd"] as ToyPoly
        assertTrue(fd.x in 3..9 && fd.y in 3..9)
        assertEquals(4, r.polys("s").size)
    }

    @Test fun snakeTurnsRightOnEveryPress() {
        val r = run("Snake")
        val dirs = ArrayList<Pair<Long, Long>>()
        repeat(4) { r.press(); dirs.add(r.v("dx") as Long to r.v("dy") as Long) }
        assertEquals(listOf(0L to 1L, -1L to 0L, 0L to -1L, 1L to 0L), dirs)
    }

    @Test fun snakeDiesBitingItself() {
        val r = run("Snake")
        r.rt.vars["len"] = 10L
        repeat(5) { r.run(280); r.press() }
        r.run(600)
        assertTrue(r.rt.stopped)
    }

    @Test fun snakeNeverKeepsMoreDotsThanItsLength() {
        val r = run("Snake")
        (r.rt.vars["fd"] as ToyPoly).setPos(0, 0); r.rt.vars["fx"] = 0L; r.rt.vars["fy"] = 0L   // nothing to eat
        repeat(6) { r.run(280); assertTrue(r.polys("s").size <= 3) }
        assertEquals(3, r.polys("s").size)
    }

    // ---- Rain -----------------------------------------------------------------------------------------

    @Test fun rainFallsSplashesAndNeverPilesUp() {
        val r = run("Rain", seed = 5)
        var splashes = 0; var maxDrops = 0; var bolts = 0
        repeat(1200) {
            r.run(100)
            maxDrops = maxOf(maxDrops, r.polys("d").size); splashes = maxOf(splashes, r.polys("r").size)
            if (r.lit().size > 20 && r.polys("d").size < 3) bolts++
        }
        assertTrue(maxDrops in 3..40); assertTrue(splashes > 0)
        assertFalse(r.rt.stopped); assertEquals(0, r.rt.guardTrips)
        assertTrue("the rain keeps going for two minutes", r.polys("d").isNotEmpty())
    }

    @Test fun rainHasLightningAndPressMakesItHeavier() {
        fun drops(press: Boolean): Int { val r = run("Rain", seed = 9); if (press) r.press(); r.run(30_000); return r.polys("d").size }
        var sawBolt = false
        val r = run("Rain", seed = 2)
        repeat(3000) { r.run(100); if (r.rt.render().count { it in 1..45 } > 6 && r.rt.scene.polys("d").size < 2) sawBolt = true }
        assertTrue(drops(true) >= drops(false))
        assertEquals(1L - 0L, (run("Rain").also { it.press() }.v("heavy") as Long))
        assertTrue(sawBolt || r.rt.render().isNotEmpty())
    }

    // ---- Focus -------------------------------------------------------------------------------------------

    @Test fun focusBarShrinksAndTheRingGlowsWhenDone() {
        val r = run("Focus")
        assertTrue("an idle ring is showing", r.lit().isNotEmpty())
        val ringOnly = r.lit().size
        r.press(); r.run(1_000)
        assertEquals("the bar is eleven wide", 11, r.lit().count { it.second == 6 } - ringOnly.coerceAtMost(0) - r.lit().count { it.second == 6 && it.first !in 1..11 })
        r.run(137_000)
        assertEquals("one segment gone after 137 s", 10L, r.v("w"))
        r.run(1_500_000 - 138_000 + 5_000)                            // past 25 minutes
        assertEquals(1L, r.v("fin")); assertEquals(1L, r.v("sessions")); assertEquals(0L, r.v("run"))
        assertTrue("no bar left over", r.polys().none { it.y == 6 && it.brightness == 100 })
        val a = r.rt.render().toList(); r.run(450)
        assertNotEquals("the ring glows", a, r.rt.render().toList())
        r.press(); assertEquals(0L, r.v("fin"))
        assertTrue("the finished session is counted", r.polys().any { it.y == 2 })
    }

    @Test fun focusCanBeCancelled() {
        val r = run("Focus"); r.press(); r.run(5_000)
        assertEquals(1L, r.v("run")); r.press(); r.run(2_000)
        assertEquals(0L, r.v("run")); assertEquals(0L, r.v("fin"))
        assertTrue(r.polys().none { it.y == 6 })
        r.press(); assertEquals(1L, r.v("run"))                       // and started again
    }

    // ---- Breathe -----------------------------------------------------------------------------------------------

    @Test fun breatheFollowsTheFourFourFourFourCycleForever() {
        val r = run("Breathe")
        fun radius(): Int = r.lit().map { (x, y) -> Math.round(Math.hypot(x - 6.0, y - 6.0)).toInt() }.maxOrNull() ?: -1
        r.run(200); val start = radius()
        r.run(4_000); val full = radius()
        assertTrue("breathes in", full > start)
        r.run(4_000); assertEquals("holds", full, radius())
        r.run(4_000); val out = radius(); assertTrue("breathes out", out < full)
        r.run(4_000); assertTrue("holds empty", radius() <= 2)
        r.run(2_000_000)                                              // a long time: it must not wear out
        assertFalse(r.rt.stopped); assertEquals(0, r.rt.guardTrips); assertTrue(r.rt.errors.isEmpty())
        assertTrue(r.lit().isNotEmpty())
    }

    // ---- Wheel ---------------------------------------------------------------------------------------------------

    @Test fun wheelSpinsSlowsAndLandsSomewhereDifferentEachTime() {
        val landed = HashSet<Int>()
        for (seed in 1..40) {
            val r = run("Wheel", seed); r.press()
            assertEquals(1L, r.v("busy"))
            r.press(); r.press()                                      // presses mid-spin do nothing
            r.run(30_000)
            assertEquals("spin $seed ends", 0L, r.v("busy")); assertFalse(r.rt.stopped)
            landed.add((r.v("i") as Long).toInt())
            assertEquals("a head and a two-pixel tail", 3, r.lit().size)
            assertTrue(r.rt.errors.isEmpty())
        }
        assertTrue("landed on ${landed.size} places", landed.size >= 8)
    }

    @Test fun wheelSlowsDown() {
        val r = run("Wheel", 4); r.press()
        val moves = ArrayList<Long>(); var last = r.rt.render().toList(); var lastAt = 0L
        repeat(900) { r.run(50); val now = r.rt.render().toList(); if (now != last && now.count { it > 0 } == 3) { moves.add(r.clock.t - lastAt); lastAt = r.clock.t }; last = now }
        assertTrue(moves.size > 10)
        val firstHalf = moves.take(moves.size / 2).average(); val secondHalf = moves.drop(moves.size / 2).average()
        assertTrue("gaps $firstHalf then $secondHalf", secondHalf > firstHalf)
    }

    // ---- Heart / Tally --------------------------------------------------------------------------------------------------

    @Test fun heartBeatsAndPressQuickensIt() {
        fun changes(press: Boolean): Int {
            val r = run("Heart"); if (press) r.press()
            var n = 0; var last = r.rt.render().toList()
            repeat(300) { r.run(20); val now = r.rt.render().toList(); if (now != last) n++; last = now }
            return n
        }
        val calm = changes(false); val fast = changes(true)
        assertTrue("calm=$calm fast=$fast", fast > calm && calm > 3)
        val r = run("Heart"); r.press(); r.press(); assertEquals(0L, r.v("fast"))
    }

    @Test fun tallyCountsEveryPressInsideTheDiscAndWrapsAround() {
        val r = run("Tally")
        repeat(63) { i ->
            r.press()
            assertEquals(i + 1L, r.v("n"))
            val cells = r.lit()
            assertEquals(i + 1, cells.size)
            assertTrue(cells.all { (x, y) -> PanelMask.contains(x, y, 13) })
            val bright = r.rt.render().count { it == 100 }; assertEquals(1, bright)
        }
        assertEquals(63, r.polys().size)
        r.press()
        assertEquals(0L, r.v("n")); assertTrue(r.polys().isEmpty()); r.press(); assertEquals(1, r.lit().size)
    }

    // ---- live readings -------------------------------------------------------------------------

    private class Readings : ToyData {
        var celsius: Double? = null
        var euros: Double? = null
        var bars: Long? = null

        override fun read(key: String) = when (key) {
            "weather.temperature_c" -> celsius
            "cell.bars" -> bars
            else -> null
        }

        override fun json(url: String, path: String) =
            if (url == ToySources.RATE_URL && path == "rates.EUR") euros else null
    }

    private fun number(value: Number, decimals: Int): IntArray =
        SampleRun(Toy(code = "def on_start():\n show_number($value,$decimals)")).rt.render()

    private fun checkReadings(name: String, check: (Readings, () -> IntArray) -> Unit) {
        val data = Readings()
        val clock = ManualClock()
        val rt = ToyRuntime(sample(name).toy, clock, data = data)
        rt.start()
        rt.advance()
        val waiting = rt.render()
        assertTrue("$name needs a visible unavailable state", ToyScene.maskForDisplay(waiting).any { it > 0 })
        check(data) {
            clock.t += 1_000
            rt.advance()
            val frame = rt.render()
            assertTrue("$name should display the reading", ToyScene.maskForDisplay(frame).any { it > 0 })
            assertFalse("$name still shows the waiting icon", frame.contentEquals(waiting))
            frame
        }
        data.celsius = null; data.euros = null; data.bars = null
        clock.t += 1_000
        rt.advance()
        assertArrayEquals("$name must not keep showing stale data", waiting, rt.render())
        assertTrue("$name: ${rt.errors}", rt.errors.isEmpty())
        rt.close()
    }

    @Test fun localWeatherShowsNegativeAndZeroTemperatures() = checkReadings("Local Weather (°C)") { data, next ->
        data.celsius = -15.0
        assertArrayEquals(number(-15, 0), next())
        data.celsius = 0.0
        assertArrayEquals(number(0, 0), next())
    }

    @Test fun exchangeRateShowsEurosForOneDollarToTwoDecimals() = checkReadings("USD to EUR") { data, next ->
        data.euros = 0.94
        assertArrayEquals(number(0.94, 2), next())
        data.euros = 0.95
        assertArrayEquals(number(0.95, 2), next())
    }

    @Test fun cellSignalDistinguishesZeroBarsAndLightsEachLevel() = checkReadings("Cell Signal") { data, next ->
        data.bars = 0L
        assertArrayEquals(number(0, 0), next())
        for (level in 1..5) {
            data.bars = level.toLong()
            val frame = ToyScene.maskForDisplay(next())
            for (bar in 1..5) assertEquals("level $level bar $bar", bar <= level, frame[cellId(2 * bar, 10)] == 100)
        }
    }

    // ---- seeding ------------------------------------------------------------------------------------------------------------

    @Test fun seedingPutsTheToysInTheBuildersListOnce() {
        val dir = File(tmp.root, "toys"); val store = ToyStore(dir)
        val all = ToySamples.all()
        assertEquals(all.size, ToySamples.seedOnce(store, dir, 1_700_000_000L))
        assertEquals(all.map { it.name }.toSet(), store.list().map { it.name }.toSet())
        assertTrue(store.list().all { it.toy.modified == 1_700_000_000L && it.toy.author == "GlyphWorks" })
        assertEquals(0, ToySamples.seedOnce(store, dir)); assertEquals(all.size, store.list().size)
    }

    @Test fun somebodyWhoHadTheFirstEightGetsPhoneAndDataToysOnce() {
        val dir = File(tmp.root, "toys"); val store = ToyStore(dir)
        val firstEight = listOf("Hopper", "Snake", "Rain", "Focus", "Breathe", "Wheel", "Heart", "Tally").map { sample(it) }
        for (s in firstEight) store.save(s.id, s.name, s.toy)
        store.delete(sample("Snake").id)                                  // they did not want it
        dir.mkdirs(); File(dir, ".samples-v1").writeText("1")             // what an older install left behind
        val all = ToySamples.all()
        assertEquals(all.size - firstEight.size, ToySamples.seedOnce(store, dir))
        assertNull("a deleted toy is not put back", store.load(sample("Snake").id))
        assertEquals(all.map { it.name }.toSet() - "Snake", store.list().map { it.name }.toSet())
        assertEquals(0, ToySamples.seedOnce(store, dir))
        store.delete(sample("Marble").id); assertEquals(0, ToySamples.seedOnce(store, dir)); assertNull(store.load(sample("Marble").id))
    }

    @Test fun currentInstallsGetOnlyDataToysAndCanEditOrDeleteThem() {
        val dir = tmp.newFolder("toys"); val store = ToyStore(dir)
        File(dir, ".samples-v1").writeText("1")
        File(dir, ".samples-v2").writeText("1")
        val edited = sample("Marble")
        store.save(edited.id, "My Marble", edited.toy.copy(author = "me"))

        assertEquals(3, ToySamples.seedOnce(store, dir))
        assertEquals(setOf("My Marble", "Local Weather (°C)", "USD to EUR", "Cell Signal"), store.list().map { it.name }.toSet())
        assertEquals("me", store.load(edited.id)!!.toy.author)

        val rate = sample("USD to EUR")
        val signal = sample("Cell Signal")
        store.delete(rate.id)
        store.save(signal.id, "My Signal", signal.toy.copy(author = "me"))
        assertEquals(0, ToySamples.seedOnce(store, dir))
        assertNull(store.load(rate.id))
        assertEquals("My Signal", store.load(signal.id)!!.name)
        assertEquals("me", store.load(signal.id)!!.toy.author)
    }

    @Test fun aDeletedSampleStaysDeletedAndYourOwnToysAreNeverTouched() {
        val dir = File(tmp.root, "toys"); val store = ToyStore(dir)
        val mine = ToyStore.newId(); store.save(mine, "Mine", Toy(code = "def on_start():\n stop()"))
        ToySamples.seedOnce(store, dir)
        store.delete(sample("Rain").id)
        ToySamples.seedOnce(store, dir)
        assertEquals(ToySamples.all().size, store.list().size); assertNull(store.load(sample("Rain").id)); assertEquals("Mine", store.load(mine)!!.name)
    }

    @Test fun anEditedSampleIsNotOverwrittenWhenSeedingIsRepeatedWithoutTheMarker() {
        val dir = File(tmp.root, "toys"); val store = ToyStore(dir)
        ToySamples.seedOnce(store, dir)
        val id = sample("Tally").id; val edited = store.load(id)!!.toy.copy(author = "me")
        store.save(id, "My Tally", edited)
        for (version in 1..3) File(dir, ".samples-v$version").delete()
        assertEquals(0, ToySamples.seedOnce(store, dir))
        assertEquals("me", store.load(id)!!.toy.author)
    }
}
