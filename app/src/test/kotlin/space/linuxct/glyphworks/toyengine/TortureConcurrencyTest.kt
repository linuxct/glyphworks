package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

/** Milestone 2.5, suite 2: parallel Async spawners, Hold animation, press interrupts, the loop guard. */
class TortureConcurrencyTest {
    private val toy = Toy(
        framedata = mapOf("a" to frameOf(0), "b" to frameOf(1), "c" to frameOf(2)),
        animation = mapOf("spin" to ToyAnimation(listOf("a", "b", "c"), 0.1)),
    )

    @Test fun parallelAsyncSpawnersAndHoldAnimationAreDeterministic() {
        val code = "def on_start():\n a=0\n b=0\n c=0\n while every_bg(0.1,True):\n  a=a+1\n while every_bg(0.25,True):\n  b=b+1\n while every_bg(0.1,b<8):\n  c=c+1\n" +
            "  poly((12,random(0,12)),tag=\"s\")\n play_anim(\"spin\")\n k=0\n while every(0.2,k<5):\n  k=k+1\n done=1\n" +
            "def on_tick():\n for o in polys(\"s\"):\n  o.move(-1,0)\n  if o.x<0:\n   o.destroy()"
        fun run(): List<Any?> {
            val h = Harness(code, toy, seed = 42).start().run(3000)
            return listOf(h.v("a"), h.v("b"), h.v("c"), h.v("k"), h.v("done"), h.rt.scene.polys().map { it.x to it.y }, h.rt.render().toList(), h.rt.errors)
        }
        val first = run()
        assertEquals(first, run())
        assertEquals(31L, first[0]); assertEquals(5L, first[3]); assertEquals(1L, first[4])
        assertTrue((first[7] as List<*>).isEmpty())
    }

    @Test fun pressInterruptsDoNotCorruptSharedState() {
        val h = Harness(
            "def on_start():\n n=0\n live=0\ndef on_press():\n live=live+1\n while every(0.3,n<10000):\n  n=n+1\n  if n%7==0:\n   stop()\n live=live-1",
        ).start()
        repeat(5) { h.press(); h.run(70) }
        h.run(2000)
        assertTrue(h.rt.stopped)
        assertEquals(0L, (h.v("n") as Long) % 7)
        assertTrue(h.rt.errors.isEmpty())
    }

    @Test fun overlappingPressesRunAsIndependentBranches() {
        val h = Harness("def on_start():\n n=0\ndef on_press():\n while every(0.1,True):\n  n=n+1").start()
        h.press().run(100); val one = h.v("n") as Long
        h.press().run(100)
        // two branches now step in parallel, so growth over the same window is about double
        assertTrue((h.v("n") as Long) - one >= 3)
    }

    @Test fun infiniteHoldHitsTheGuardCleanlyAndExecutionContinues() {
        val h = Harness("def on_start():\n n=0\n while every(0.05,True):\n  n=n+1\n after=1\ndef on_tick():\n t=n").start()
        h.run(10_000 * 50L)
        assertEquals(ToyRuntime.MAX_HOLD_STEPS.toLong(), h.v("n"))
        assertEquals(1, h.rt.guardTrips)
        assertEquals(1L, h.v("after"))
        assertFalse(h.rt.stopped)
        assertEquals(1, h.rt.errors.size)
    }

    @Test fun aBackgroundLoopIsNotCappedSoAlwaysOnToysKeepRunning() {
        val h = Harness("def on_start():\n n=0\n while every_bg(0.05,True):\n  n=n+1").start()
        h.run(10_000 * 50L + 5_000)                       // well past the Hold loop's 10,000-step cap
        assertEquals(0, h.rt.guardTrips); assertTrue(h.rt.errors.isEmpty()); assertFalse(h.rt.stopped)
        assertTrue((h.v("n") as Long) > ToyRuntime.MAX_HOLD_STEPS)
        h.rt.close(); assertNull(h.rt.nextEventTime)
    }

    @Test fun guardedHoldInsideOnPressDoesNotBlockLaterPresses() {
        val h = Harness("def on_start():\n presses=0\ndef on_press():\n presses=presses+1\n while every(0.05,True):\n  pass\n done=presses").start()
        h.press(); h.press().run(10_000 * 50L + 100)
        assertEquals(2, h.rt.guardTrips)
        assertEquals(2L, h.v("done"))
    }

    @Test fun heldOnTickSkipsInsteadOfPilingUp() {
        val h = Harness("def on_start():\n runs=0\ndef on_tick():\n runs=runs+1\n k=0\n while every(1.0,k<2):\n  k=k+1", tickMs = 100).start()
        h.run(2500)
        assertTrue("runs=${h.v("runs")}", (h.v("runs") as Long) <= 2)
        assertTrue(h.rt.scene.polys().isEmpty())
    }

    @Test fun runawayAsyncSpawnIsCapped() {
        val h = Harness("def on_start():\n n=0\n while every(0.05,n<500):\n  n=n+1\n  while every_bg(0.05,True):\n   pass").start()
        h.run(60_000)
        assertTrue(h.rt.errors.any { it.contains("too many background loops") })
        assertFalse(h.rt.stopped)
    }

    @Test fun stopFromInsideOneAsyncLoopKillsTheRest() {
        val h = Harness(
            "def on_start():\n a=0\n b=0\n while every_bg(0.1,True):\n  a=a+1\n  if a==5:\n   stop()\n while every_bg(0.1,True):\n  b=b+1",
        ).start().run(5000)
        assertTrue(h.rt.stopped)
        assertEquals(5L, h.v("a")); assertTrue((h.v("b") as Long) <= 5L)
        assertNull(h.rt.nextEventTime)
    }

    @Test fun closeWhileEverythingIsRunningLeavesNothingBehind() {
        val h = Harness(
            "def on_start():\n play_anim(\"spin\")\n while every_bg(0.05,True):\n  poly((1,1))\n while every(0.05,True):\n  pass", toy,
        ).start().run(500)
        h.rt.close()
        assertNull(h.rt.nextEventTime)
        val snap = h.rt.render().toList()
        h.run(10_000)
        assertEquals(snap, h.rt.render().toList())
        h.rt.close()
    }

    @Test fun realThreadPressStormWhileLoopsRun() {
        val clock = ToyClock { System.nanoTime() / 1_000_000 }
        val rt = ToyRuntime(
            toy.copy(code = "def on_start():\n n=0\n m=0\n play_anim(\"spin\")\n while every_bg(0.05,True):\n  m=m+1\ndef on_press():\n n=n+1\n while every(0.05,n<0):\n  pass\ndef on_tick():\n t=n"),
            clock, tickMs = 10,
        )
        val loop = ToyGameLoop(rt, clock)
        loop.start()
        val ts = List(6) { Thread { repeat(300) { loop.press(); Thread.yield() } }.apply { start() } }
        ts.forEach { it.join() }
        Thread.sleep(150)
        val latch = java.util.concurrent.CountDownLatch(1)
        loop.post { latch.countDown() }
        assertTrue(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
        loop.close()
        assertEquals(1800L, rt.vars["n"])
        assertTrue((rt.vars["m"] as Long) >= 1)
        assertTrue(rt.stopped)
        assertTrue(rt.errors.isEmpty())
    }
}
