package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class ToyRuntimeTest {
    @Test fun arithmeticAndScope() {
        val h = Harness("def on_start():\n a=7//2\n b=7%3\n c=-7//2\n d=7/2\n e=1+2*3\n f=\"x\"+\"y\"\n g=1<2 and 2<3\n h=not 0\n i=2.5+1\n j=-7%3").start()
        assertEquals(listOf<Any?>(3L, 1L, -4L, 3.5, 7L, "xy", true, true, 3.5, 2L), "abcdefghij".map { h.v(it.toString()) })
        assertTrue(h.rt.errors.isEmpty())
    }

    @Test fun ifElifElse() {
        val code = "def on_start():\n n=5\n if n<3:\n  r=1\n elif n<10:\n  r=2\n else:\n  r=3"
        assertEquals(2L, Harness(code).start().v("r"))
    }

    @Test fun sharedScopeAcrossHooks() {
        val h = Harness("def on_start():\n n=0\ndef on_press():\n n=n+1\ndef on_tick():\n t=n").start()
        h.press().press().run(100)
        assertEquals(2L, h.v("n")); assertEquals(2L, h.v("t"))
    }

    @Test fun onTickRunsAtItsRate() {
        val h = Harness("def on_start():\n n=0\ndef on_tick():\n n=n+1", tickMs = 100).start()
        h.run(1000)
        assertEquals(10L, h.v("n"))
    }

    @Test fun randomIsInclusiveAndSeeded() {
        val seen = HashSet<Long>()
        val h = Harness("def on_start():\n for o in polys():\n  pass\ndef on_tick():\n r=random(1,3)").start()
        repeat(60) { h.run(100); seen.add(h.v("r") as Long) }
        assertEquals(setOf(1L, 2L, 3L), seen)
        assertEquals(Harness("def on_start():\n r=random(0,1000)", seed = 5).start().v("r"), Harness("def on_start():\n r=random(0,1000)", seed = 5).start().v("r"))
    }

    @Test fun polyLifecycleFromCode() {
        val h = Harness(
            "def on_start():\n a=poly((0,0),(3,0),tag=\"c\")\n b=poly((12,5),tag=\"c\")\n a.x=2\n a.move(1,2)\n n=a.x+a.y\n b.destroy()",
        ).start()
        assertEquals(5L, h.v("n"))
        assertEquals(1, h.rt.scene.polys("c").size)
    }

    @Test fun forEachPolyMovesAndDestroys() {
        val h = Harness(
            "def on_start():\n poly((12,3),tag=\"c\")\n poly((6,4),tag=\"c\")\n poly((2,2),tag=\"k\")\ndef on_tick():\n for o in polys(\"c\"):\n  o.move(-1,0)\n  if o.x<0:\n   o.destroy()",
        ).start()
        h.run(700)
        assertEquals(1, h.rt.scene.polys("c").size); assertEquals(1, h.rt.scene.polys("k").size)
        h.run(1000)
        assertTrue(h.rt.scene.polys("c").isEmpty()); assertEquals(2L, h.rt.scene.polys("k")[0].x.toLong())
    }

    @Test fun collisionVisibleToCode() {
        val h = Harness(
            "def on_start():\n d=poly((1,6),(1,8))\n c=poly((10,6),(10,8),tag=\"c\")\ndef on_tick():\n for o in polys(\"c\"):\n  o.move(-1,0)\n  if o.collided_with(d) and not hit:\n   hit=True\n   stop()",
        )
        h.rt.vars["hit"] = false
        h.start().run(2000)
        assertTrue(h.rt.stopped)
        assertEquals(true, h.v("hit"))
    }

    @Test fun framesAndAnimations() {
        val toy = Toy(
            framedata = mapOf("a" to frameOf(0), "b" to frameOf(1), "c" to frameOf(2)),
            animation = mapOf("run" to ToyAnimation(listOf("a", "b", "c"), 0.1, loop = false), "spin" to ToyAnimation(listOf("a", "b"), 0.1)),
        )
        val h = Harness("def on_start():\n show_frame(\"c\")\ndef on_press():\n play_anim(\"run\")\ndef on_tick():\n d=anim_done()", toy).start()
        assertEquals(100, h.rt.render()[2])
        h.press()
        assertEquals(100, h.rt.render()[0]); assertFalse(h.rt.vars["d"] == true)
        h.run(100); assertEquals(100, h.rt.render()[1])
        h.run(100); assertEquals(100, h.rt.render()[2])
        h.run(300); assertEquals(100, h.rt.render()[2]); assertEquals(true, h.v("d"))
    }

    @Test fun loopingAnimationNeverDoneAndShowFrameCancelsIt() {
        val toy = Toy(framedata = mapOf("a" to frameOf(0), "b" to frameOf(1)), animation = mapOf("s" to ToyAnimation(listOf("a", "b"), 0.1)))
        val h = Harness("def on_start():\n play_anim(\"s\")\ndef on_press():\n show_frame(\"b\")\ndef on_tick():\n d=anim_done()", toy).start()
        h.run(1000); assertEquals(false, h.v("d"))
        h.press().run(500)
        assertEquals(100, h.rt.render()[1]); assertEquals(0, h.rt.render()[0]); assertEquals(true, h.v("d"))
    }

    @Test fun playAnimOverridesDifAndLoop() {
        val toy = Toy(framedata = mapOf("a" to frameOf(0), "b" to frameOf(1)), animation = mapOf("s" to ToyAnimation(listOf("a", "b"), 5.0)))
        val h = Harness("def on_start():\n play_anim(\"s\",0.2,False)", toy).start()
        h.run(200); assertEquals(100, h.rt.render()[1])
        h.run(200); assertEquals(100, h.rt.render()[1]); assertEquals(1, h.rt.render().count { it > 0 })
    }

    @Test fun holdBlocksUntilConditionFalseThenContinues() {
        val h = Harness("def on_start():\n n=0\n log=0\n while every(0.5,n<3):\n  n=n+1\n log=n*10").start()
        assertEquals(1L, h.v("n")); assertEquals(0L, h.v("log"))
        h.run(499); assertEquals(1L, h.v("n"))
        h.run(1); assertEquals(2L, h.v("n"))
        h.run(500); assertEquals(3L, h.v("n")); assertEquals(0L, h.v("log"))
        h.run(500); assertEquals(30L, h.v("log"))
    }

    @Test fun asyncLoopDoesNotBlockSiblings() {
        val h = Harness("def on_start():\n n=0\n after=1\n while every_bg(0.5,n<3):\n  n=n+1\n after=2").start()
        assertEquals(2L, h.v("after"))
        h.run(0); assertEquals(1L, h.v("n"))
        h.run(1000); assertEquals(3L, h.v("n"))
    }

    @Test fun minimumIntervalIsEnforced() {
        val h = Harness("def on_start():\n n=0\n while every_bg(0.001,True):\n  n=n+1").start()
        h.run(1000)
        assertEquals(21L, h.v("n"))
    }

    @Test fun stopKillsAsyncLoopsAndAnimations() {
        val toy = Toy(framedata = mapOf("a" to frameOf(0), "b" to frameOf(1)), animation = mapOf("s" to ToyAnimation(listOf("a", "b"), 0.1)))
        val h = Harness("def on_start():\n n=0\n play_anim(\"s\")\n while every_bg(0.1,True):\n  n=n+1\ndef on_press():\n stop()\ndef on_tick():\n t=1", toy).start()
        h.run(1000)
        val n = h.v("n"); val snap = h.rt.render().toList()
        h.press(); h.run(5000)
        assertTrue(h.rt.stopped); assertEquals(n, h.v("n")); assertEquals(snap, h.rt.render().toList())
        h.press(); assertNull(h.rt.nextEventTime)
    }

    @Test fun stopInsideHoldEndsTheBranch() {
        val h = Harness("def on_start():\n n=0\n while every(0.1,True):\n  n=n+1\n  if n==3:\n   stop()\n n=99").start().run(2000)
        assertEquals(3L, h.v("n")); assertTrue(h.rt.stopped)
    }

    @Test fun runtimeErrorsAreRecordedNotThrown() {
        val h = Harness("def on_start():\n a=1/0\ndef on_press():\n b=nope\ndef on_tick():\n show_frame(\"missing\")").start()
        h.press().run(100)
        assertEquals(3, h.rt.errors.size)
        assertFalse(h.rt.stopped)
    }

    @Test fun typeErrorsAreContained() {
        val h = Harness("def on_start():\n x=\"a\"-1\n y=poly((0,0))\n y.nothing()\n z=1\n z.move(1,1)\n k=poly(1,2)").start()
        assertTrue(h.rt.errors.isNotEmpty()); assertFalse(h.rt.stopped)
    }

    @Test fun polyCapStopsRunawaySpawners() {
        val h = Harness("def on_start():\n while every_bg(0.05,True):\n  poly((1,1))").start()
        h.run(20_000)
        assertEquals(ToyRuntime.MAX_POLYS, h.rt.scene.polys().size)
        assertTrue(h.rt.errors.isNotEmpty())
    }
}

class ToyGameLoopTest {
    @Test fun runsOnOneThreadAndPressesNeverRace() {
        val threads = java.util.Collections.synchronizedSet(HashSet<String>())
        val clock = ToyClock { System.nanoTime() / 1_000_000 }
        val rt = ToyRuntime(Toy(code = "def on_start():\n n=0\ndef on_press():\n n=n+1\ndef on_tick():\n t=n"), clock, tickMs = 10)
        val loop = ToyGameLoop(rt, clock)
        loop.start()
        val workers = List(8) { Thread { repeat(250) { loop.press(); loop.post { threads.add(Thread.currentThread().name) } } }.apply { start() } }
        workers.forEach { it.join() }
        val done = java.util.concurrent.CountDownLatch(1)
        loop.post { done.countDown() }
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
        loop.close()
        assertEquals(setOf("toy-game-loop"), threads.toSet())
        assertEquals(2000L, rt.vars["n"])
    }
}
