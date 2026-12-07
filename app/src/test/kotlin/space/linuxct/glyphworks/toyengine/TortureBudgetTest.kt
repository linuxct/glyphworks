package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Milestone 2.5, suite 4: the 5,120-byte boundary, hammered from both sides. */
class TortureBudgetTest {
    private fun bytes(t: Toy) = ToyJson.utf8Size(t)
    private fun allowed(a: Toy, b: Toy) = ToyBudget.judge(a, b) is ToyBudget.Verdict.Allowed

    /** A toy that is exactly [target] bytes: lit pixels for bulk, then a code string to land on the byte. */
    private fun toyOf(target: Int, pixels: Int = 100): Toy {
        fun make(pad: Int) = Toy(
            author = "t", modified = 1793717220,
            framedata = mapOf("f" to ToyFrame((0 until pixels).map { it % CELLS }.distinct())),
            code = "def on_start():\n s=\"" + "x".repeat(pad) + "\"",
        )
        val base = bytes(make(0))
        require(base <= target) { "pixels too big: $base > $target" }
        val t = make(target - base)
        assertEquals(target, bytes(t))
        return t
    }

    private fun withPad(t: Toy, pad: Int) = t.copy(code = "def on_start():\n s=\"" + "x".repeat(pad) + "\"")
    private fun padOf(t: Toy) = t.code.count { it == 'x' }

    @Test fun thresholdsAreExact() {
        assertEquals(ToyBudget.Level.OK, ToyBudget.Reading(4095).level)
        assertEquals(ToyBudget.Level.WARN, ToyBudget.Reading(4096).level)
        assertEquals(ToyBudget.Level.WARN, ToyBudget.Reading(5119).level)
        assertEquals(ToyBudget.Level.FULL, ToyBudget.Reading(5120).level)
        assertEquals("4.0 / 5.0 KB", ToyBudget.Reading(4096).label)
        assertEquals("5.0 / 5.0 KB", ToyBudget.Reading(5120).label)
        assertEquals("0.0 / 5.0 KB", ToyBudget.Reading(0).label)
        assertEquals("3.2 / 5.0 KB", ToyBudget.Reading(3277).label)
    }

    @Test fun exactlyAtTheCapIsAValidToyOneByteMoreIsNot() {
        val at = toyOf(5120)
        assertTrue(ToyJson.decode(ToyJson.encode(at)) is ToyJson.Result.Ok)
        assertEquals(ToyBudget.Level.FULL, ToyBudget.measure(at).level)
        val over = toyOf(5120).let { withPad(it, padOf(it) + 1) }
        assertEquals(5121, bytes(over))
        assertTrue(ToyJson.decode(ToyJson.encode(over)) is ToyJson.Result.Invalid)
    }

    @Test fun atTheCapEveryKindOfAdditionIsBlocked() {
        val at = toyOf(5120)
        val grows = listOf(
            withPad(at, padOf(at) + 1),                                                        // one byte of logic
            at.copy(framedata = at.framedata + ("g" to ToyFrame())),                             // a frame
            at.copy(animation = mapOf("a" to ToyAnimation(listOf("f"), 0.1))),                   // an animation
            at.copy(framedata = mapOf("f" to ToyFrame(at.framedata["f"]!!.pixels + 168))),       // a pixel
            at.copy(code = at.code + "\n x=1"),                                                 // a node
        )
        for (g in grows) {
            assertTrue(bytes(g) > 5120)
            val v = ToyBudget.judge(at, g)
            assertTrue(v is ToyBudget.Verdict.Blocked)
            assertEquals(ToyBudget.BLOCKED_MESSAGE, (v as ToyBudget.Verdict.Blocked).message)
        }
    }

    @Test fun oneByteOfHeadroomAllowsOneByteAndNoMore() {
        val t = toyOf(5119)
        assertTrue(allowed(t, withPad(t, padOf(t) + 1)))
        assertFalse(allowed(t, withPad(t, padOf(t) + 2)))
        assertTrue(allowed(t, withPad(t, padOf(t) - 5)))
    }

    @Test fun deletionUnlocksImmediately() {
        var cur = toyOf(5120)
        val extra = cur.copy(framedata = mapOf("f" to ToyFrame(cur.framedata["f"]!!.pixels + 168)))
        assertFalse(allowed(cur, extra))
        // delete one pixel: always allowed
        val smaller = cur.copy(framedata = mapOf("f" to ToyFrame(cur.framedata["f"]!!.pixels.dropLast(1))))
        assertTrue(allowed(cur, smaller)); cur = smaller
        val room = 5120 - bytes(cur)
        assertTrue(room > 0)
        // the very next addition that fits is allowed straight away, and the one that doesn't is still blocked
        assertTrue(allowed(cur, withPad(cur, padOf(cur) + room)))
        assertFalse(allowed(cur, withPad(cur, padOf(cur) + room + 1)))
    }

    @Test fun editsThatDoNotGrowAreAlwaysAllowedAtTheCap() {
        val at = toyOf(5120)
        val swapped = at.copy(framedata = mapOf("f" to ToyFrame(at.framedata["f"]!!.pixels.dropLast(1) + 12)))
        assertEquals(bytes(swapped) <= 5120, allowed(at, swapped))   // 168 -> 12 changes the digit count, not the cap rule
        val sameSize = withPad(at, padOf(at))
        assertTrue(allowed(at, sameSize))
        val renamedAuthor = at.copy(author = "z")
        assertEquals(5120, bytes(renamedAuthor)); assertTrue(allowed(at, renamedAuthor))
    }

    @Test fun anOverCapToyCanOnlyBeShrunkNeverGrown() {
        val over = toyOf(5120).let { withPad(it, padOf(it) + 900) }
        assertTrue(bytes(over) > 5120)
        val p = padOf(over)
        assertTrue(allowed(over, withPad(over, p - 1)))
        assertTrue(allowed(over, withPad(over, p)))
        assertFalse(allowed(over, withPad(over, p + 1)))
    }

    @Test fun anyEditSequenceNeverEndsOverTheCap() {
        val r = Random(1234)
        var cur = Toy(author = "fuzz", modified = 1, framedata = mapOf("a" to ToyFrame()))
        repeat(6000) {
            val f = cur.framedata["a"]!!
            val proposed = when (r.nextInt(5)) {
                0 -> cur.copy(framedata = mapOf("a" to ToyFrame((f.pixels + r.nextInt(CELLS)).distinct(), f.defaultBrightness, f.overrides)))
                1 -> cur.copy(framedata = mapOf("a" to ToyFrame(f.pixels.drop(1), f.defaultBrightness, f.overrides)))
                2 -> cur.copy(author = "x".repeat(r.nextInt(0, 64)))
                3 -> withPad(cur, (padOf(cur) + r.nextInt(-40, 120)).coerceAtLeast(0))
                else -> cur.copy(framedata = cur.framedata + ("f${r.nextInt(30)}" to ToyFrame(List(r.nextInt(0, 40)) { r.nextInt(CELLS) }.distinct())))
            }
            if (allowed(cur, proposed)) cur = proposed
            assertTrue("size ${bytes(cur)}", bytes(cur) <= 5120)
        }
        assertTrue("fuzz should have reached the cap region", bytes(cur) > 3000)
    }

    @Test fun measuringIsStableAndMatchesWhatDecodeAccepts() {
        val r = Random(9)
        repeat(300) {
            val t = Toy(author = "a".repeat(r.nextInt(0, 60)), framedata = mapOf("f" to ToyFrame(List(r.nextInt(0, 169)) { r.nextInt(CELLS) }.distinct())))
            val n = bytes(t)
            assertEquals(n, bytes(t))
            assertEquals(n <= 5120, ToyJson.decode(ToyJson.encode(t)) is ToyJson.Result.Ok)
        }
    }

    @Test fun debouncedMeterReportsOnlyTheLastEditAfterTheQuietPeriod() {
        class FakeTimer : ToyTimer {
            var now = 0L
            val pending = ArrayList<Triple<Long, Int, () -> Unit>>()
            var id = 0
            override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
                val me = id++; pending.add(Triple(now + delayMs, me, task)); return { pending.removeAll { it.second == me } }
            }
            fun advance(ms: Long) { now += ms; pending.filter { it.first <= now }.sortedBy { it.first }.forEach { pending.remove(it); it.third() } }
        }
        val timer = FakeTimer(); val got = ArrayList<Int>()
        val meter = DebouncedMeter(timer, 300) { got.add(it.bytes) }
        val toys = List(10) { toyOf(1000 + it * 100, 60 + it * 10) }
        toys.forEach { meter.submit(it); timer.advance(100) }
        assertTrue(got.isEmpty())
        // the last edit landed 100 ms ago, so 199 ms more is still inside the quiet period
        timer.advance(199); assertTrue(got.isEmpty())
        timer.advance(1)
        assertEquals(listOf(bytes(toys.last())), got)
        meter.submit(toys[0]); meter.close(); timer.advance(1000)
        assertEquals(1, got.size)
    }

    @Test fun realTimerDebouncesOnABackgroundThread() {
        val exec = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        val timer = ToyTimer { d, task ->
            val f = exec.schedule(task, d, java.util.concurrent.TimeUnit.MILLISECONDS)
            val cancel: () -> Unit = { f.cancel(false) }
            cancel
        }
        val latch = java.util.concurrent.CountDownLatch(1); val got = java.util.Collections.synchronizedList(ArrayList<Int>())
        val meter = DebouncedMeter(timer, 60) { got.add(it.bytes); latch.countDown() }
        repeat(20) { meter.submit(toyOf(500 + it * 10, 30)); Thread.sleep(5) }
        assertTrue(latch.await(2, java.util.concurrent.TimeUnit.SECONDS))
        Thread.sleep(200); exec.shutdownNow()
        assertEquals(1, got.size)
        assertEquals(bytes(toyOf(500 + 19 * 10, 30)), got[0])
    }
}
