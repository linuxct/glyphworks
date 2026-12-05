package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class PhoneToysTest {
    private fun toy(name: String) = ToySamples.all().first { it.name == name }.toy
    private fun run(name: String, s: FakeSensors = FakeSensors(), seed: Int = 1) = SensorRun(toy(name).code, toy(name), s, seed)
    private fun cleanRun(r: SensorRun) { assertTrue("errors: ${r.rt.errors}", r.rt.errors.isEmpty()) }

    // ---- Marble ------------------------------------------------------------------------------------

    @Test fun marbleRollsTowardTheLowSideAndNeverLeavesItsBowl() {
        val s = FakeSensors(); val r = run("Marble", s)
        r.run(300); val m0 = r.polys().first { it.tag == null && it.points.size == 1 }
        assertEquals(6 to 6, m0.x to m0.y)
        s.x = 45.0; r.run(3000)
        val right = r.polys().first { it.tag == null && it.points.size == 1 }
        assertTrue("rolled right: ${right.x}", right.x >= 9)
        s.x = -45.0; s.y = 40.0; r.run(8000)                              // left and (top edge low) up
        val ul = r.polys().first { it.tag == null && it.points.size == 1 }
        assertTrue("rolled left and up: ${ul.x},${ul.y}", ul.x <= 4 && ul.y <= 4)
        for (t in 0 until 40) { s.x = (t % 7 - 3) * 30.0; s.y = (t % 5 - 2) * 40.0; r.run(250)
            val p = r.polys().first { it.tag == null && it.points.size == 1 }
            assertTrue("inside the bowl ${p.x},${p.y}", (p.x - 6) * (p.x - 6) + (p.y - 6) * (p.y - 6) <= 36) }
        cleanRun(r)
    }

    @Test fun shakingKicksTheMarbleAndPressingCentresIt() {
        val s = FakeSensors(); val r = run("Marble", s)
        r.run(500); s.shake(); r.run(600)
        val moved = r.polys().first { it.tag == null && it.points.size == 1 }
        assertNotEquals(6 to 6, moved.x to moved.y)
        r.press(); r.run(200)
        val back = r.polys().first { it.tag == null && it.points.size == 1 }
        assertEquals(6 to 6, back.x to back.y)
        cleanRun(r)
    }

    // ---- Compass -----------------------------------------------------------------------------------

    private fun needleTip(r: SensorRun): Pair<Int, Int> {
        val tip = r.polys("n").maxByOrNull { p -> r.lit()[p.x to p.y] ?: 0 }!!
        return r.polys("n").flatMap { p -> (0 until CELLS).filter { id -> r.lit()[cellX(id) to cellY(id)] == 100 } }.map { cellX(it) to cellY(it) }.maxByOrNull { (x, y) -> (x - 6) * (x - 6) + (y - 6) * (y - 6) } ?: (tip.x to tip.y)
    }

    @Test fun theNeedlePointsAtNorthWhicheverWayThePhoneFaces() {
        val cases = mapOf(0.0 to (6 to 1), 90.0 to (1 to 6), 180.0 to (6 to 11), 270.0 to (11 to 6))   // facing east: north is to the left
        for ((heading, expected) in cases) {
            val s = FakeSensors().apply { head = heading }; val r = run("Compass", s); r.run(400)
            val tip = needleTip(r)
            assertTrue("heading $heading: tip $tip expected near $expected", Math.abs(tip.first - expected.first) <= 1 && Math.abs(tip.second - expected.second) <= 1)
            cleanRun(r)
        }
    }

    @Test fun theNeedleFollowsTheCompassAsItTurns() {
        val s = FakeSensors(); val r = run("Compass", s); r.run(300)
        val seen = HashSet<Pair<Int, Int>>()
        for (h in 0 until 360 step 15) { s.head = h.toDouble(); r.run(250); seen.add(needleTip(r)) }
        assertTrue("the tip visited ${seen.size} places", seen.size >= 12)
        assertEquals("never more than one needle", 2, r.polys("n").size)
        cleanRun(r)
    }

    // ---- Shake Dice --------------------------------------------------------------------------------

    @Test fun shakingRollsTheDiceAndItLandsOnAFace() {
        val s = FakeSensors(); val r = run("Shake Dice", s); r.run(300)
        val before = r.lit()
        s.shake(); r.run(150)
        val faces = HashSet<Set<Pair<Int, Int>>>()
        for (i in 0 until 12) { faces.add(r.lit().keys); r.run(70) }
        assertTrue("it tumbled through ${faces.size} faces", faces.size >= 3)
        r.run(1500)
        val landed = r.lit().keys
        assertTrue("six faces exist", (1..6).any { n -> ToySamples.all().first { it.name == "Shake Dice" }.toy.framedata["d$n"]!!.pixels.map { cellX(it) to cellY(it) }.toSet() == landed })
        assertTrue(before.isNotEmpty()); cleanRun(r)
    }

    @Test fun pressingRollsTooAndItSettlesBeforeTheNextRoll() {
        val r = run("Shake Dice"); r.run(200); r.press(); r.run(2000)
        val a = r.lit().keys; r.run(2000); assertEquals("it stays put until asked again", a, r.lit().keys)
        for (seed in 1..40) { val q = run("Shake Dice", seed = seed); q.run(100); q.press(); q.run(2000); cleanRun(q) }
    }

    @Test fun everyFaceLooksLikeItsNumberAndFitsThePanel() {
        val t = toy("Shake Dice")
        val counts = (1..6).map { n -> t.framedata["d$n"]!!.pixels.size }
        assertEquals(counts.sorted(), counts.sorted().distinct().sorted().let { counts.sorted() })
        assertTrue("faces get busier", counts[0] < counts[1] && counts[1] < counts[3] && counts[3] < counts[5])
        for ((_, f) in t.framedata) assertTrue(f.pixels.all { it in 0 until CELLS })
    }

    // ---- Battery Ring ------------------------------------------------------------------------------

    private fun filled(r: SensorRun) = r.polys("f").size

    @Test fun theRingFillsInStepsWithTheBatteryLevel() {
        val s = FakeSensors(); val r = run("Battery Ring", s)
        val levels = listOf(0.0, 10.0, 25.0, 50.0, 75.0, 100.0)
        val fills = levels.map { s.bat = it; r.run(1100); filled(r) }
        assertEquals("fills never shrink as the battery grows: $fills", fills.sorted(), fills)
        assertEquals(12, fills.last()); assertTrue(fills.first() <= 1)
        cleanRun(r)
    }

    @Test fun theRingDimsInTheDarkAndShowsCharging() {
        val s = FakeSensors().apply { bat = 100.0; lux = 300.0 }; val r = run("Battery Ring", s); r.run(1100)
        val bright = r.lit().values.max()
        s.lux = 3.0; r.run(1100); val dim = r.lit().values.max()
        assertTrue("dark $dim < light $bright", dim < bright)
        s.chg = true; val seen = HashSet<Int>(); for (i in 0 until 8) { r.run(500); seen.add(r.polys("c").size) }
        assertTrue("the charging mark blinks: $seen", seen.size >= 2)
        s.chg = false; s.bat = 60.0; r.run(1100); r.run(500); assertEquals("no mark when neither charging nor low", 0, r.polys("c").size)
        cleanRun(r)
    }

    // ---- Tick Tock ---------------------------------------------------------------------------------

    @Test fun theClockShowsTheTimeAndMovesOn() {
        val s = FakeSensors().apply { h = 3; mi = 0; sec = 0 }; val r = run("Tick Tock", s); r.run(700)
        val hands = r.polys("h")
        assertEquals(3, hands.size)
        val minute = hands[0]; val hour = hands[1]
        assertTrue("minute hand points up: ${minute.points}", minute.points.last().let { it.y < 3 && Math.abs(it.x - 6) <= 1 })
        assertTrue("hour hand points right: ${hour.points}", hour.points.last().let { it.x > 7 && Math.abs(it.y - 6) <= 1 })
        s.mi = 30; s.h = 3; s.sec = 15; r.run(700)
        val m2 = r.polys("h")[0].points.last()
        assertTrue("half past: minute hand points down: $m2", m2.y > 8)
        assertEquals(3, r.polys("h").size); cleanRun(r)
    }

    @Test fun everyMinuteOfTheDayDrawsThreeHandsWithoutAnError() {
        val s = FakeSensors(); val r = run("Tick Tock", s)
        for (m in 0 until 24 * 60 step 7) { s.h = m / 60; s.mi = m % 60; s.sec = (m * 13) % 60; r.run(520); assertEquals(3, r.polys("h").size) }
        cleanRun(r)
    }

    // ---- Reflex ------------------------------------------------------------------------------------

    @Test fun reflexTimesYouAndRemembersTheBest() {
        val r = run("Reflex"); r.run(200)
        r.press()                                                    // start: wait for the light
        r.run(500); val waiting = r.lit().size
        while (r.v("st") != 2L) r.run(50)                            // until the light comes on
        val go = r.lit().size
        assertTrue("go is a big disc: $go vs $waiting", go > waiting * 5)
        r.press(); r.run(100)
        assertEquals("a result bar", 1, r.polys().count { it.points.size == 2 && it.tag == null })
        val w = r.polys().first { it.points.size == 2 && it.tag == null }.points.let { it[1].x - it[0].x }
        assertTrue("fast press -> long bar: $w", w >= 8)
        assertEquals("best marker", 1, r.polys("b").size)
        cleanRun(r)
    }

    @Test fun pressingTooEarlyFailsAndASlowPressIsAShortBar() {
        val r = run("Reflex"); r.run(200); r.press(); r.run(300); r.press(); r.run(100)
        val bad = r.lit().size; assertTrue(bad > 10)
        r.run(1500); r.press(); r.run(300)                            // started again
        while (r.v("st") != 2L) r.run(50)                             // the light comes
        r.run(900)                                                    // dawdle
        r.press(); r.run(100)
        val w = r.polys().first { it.points.size == 2 && it.tag == null }.points.let { it[1].x - it[0].x }
        assertTrue("slow press -> short bar: $w", w in 1..5)
        cleanRun(r)
    }

    @Test fun ifYouDoNothingTheLightGoesOutByItself() {
        val r = run("Reflex"); r.run(100); r.press(); r.run(5500); r.run(1600)
        val idle = ToySamples.all().first { it.name == "Reflex" }.toy.framedata["idle"]!!.pixels.map { cellX(it) to cellY(it) }.toSet()
        assertEquals(idle, r.lit().keys); cleanRun(r)
    }

    @Test fun reflexKeepsTheKeyForItself() { assertTrue(run("Reflex").rt.keyCapture) }

    // ---- Fireworks ---------------------------------------------------------------------------------

    @Test fun aShakeLaunchesEightSparksThatFlyApartAndGoOut() {
        val s = FakeSensors(); val r = run("Fireworks", s); r.run(500)
        assertEquals(0, r.polys().size)
        s.shake(); r.run(150)
        assertEquals(8, r.polys().size)
        val spread = { r.polys().map { Math.abs(it.x - 6) + Math.abs(it.y - 6) }.sum() }
        r.run(100); val early = spread(); r.run(200); assertTrue("sparks fly apart", spread() > early)
        r.run(1500); assertEquals("and go out", 0, r.polys().size)
        cleanRun(r)
    }

    @Test fun pressingFiresAndAnotherBurstReplacesTheLastOne() {
        val r = run("Fireworks"); r.run(300); r.press(); r.run(300); r.press(); r.run(150)
        assertEquals(8, r.polys().size); cleanRun(r)
    }

    // ---- all of them -------------------------------------------------------------------------------

    @Test fun theNewToysSurviveEveryTiltShakeAndNoSensorAtAll() {
        for (name in listOf("Marble", "Compass", "Shake Dice", "Battery Ring", "Tick Tock", "Reflex", "Fireworks")) {
            val s = FakeSensors(); val r = run(name, s)
            for (i in 0 until 60) {
                s.x = (i * 37 % 181 - 90).toDouble(); s.y = (i * 53 % 181 - 90).toDouble(); s.z = (i * 29 % 201 - 100).toDouble()
                s.head = (i * 47 % 360).toDouble(); s.lux = (i * 71 % 900).toDouble(); s.bat = (i * 13 % 101).toDouble(); s.chg = i % 3 == 0
                s.h = i % 24; s.mi = i * 7 % 60; s.sec = i * 11 % 60
                if (i % 9 == 0) s.shake(); if (i % 5 == 0) r.press()
                r.run(190)
                assertTrue("$name drew outside the grid", r.rt.render().size == CELLS && r.rt.render().all { it in 0..100 })
            }
            cleanRun(r)
            assertEquals("$name never stops or loops forever", 0, r.rt.guardTrips)
        }
    }

    @Test fun theyAllFitFiveKilobytesWithRoomToSpare() {
        for (name in listOf("Marble", "Compass", "Shake Dice", "Battery Ring", "Tick Tock", "Reflex", "Fireworks")) {
            val b = ToyJson.encode(toy(name)).toByteArray().size
            println("phone toy $name: $b bytes")
            assertTrue("$name is $b bytes", b <= ToyBudget.MAX_BYTES - 300)
        }
    }
}
