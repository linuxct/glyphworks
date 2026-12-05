package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

/** Milestone 2.5, suite 1: collision and clipping stress, driven both directly and through code. */
class TortureCollisionTest {
    private fun lit(s: ToyScene) = s.render().withIndex().filter { it.value > 0 }.map { it.index }

    @Test fun offscreenInEveryDirectionLightsOnlyWhatIsInside() {
        val s = ToyScene()
        s.poly(Pt(-50, 6), Pt(-1, 6))         // wholly left
        s.poly(Pt(13, 6), Pt(60, 6))          // wholly right
        s.poly(Pt(6, -40), Pt(6, -1))         // wholly above
        s.poly(Pt(6, 13), Pt(6, 40))          // wholly below
        s.poly(Pt(-9, -9), Pt(-1, -1))        // diagonal, never enters
        s.poly(Pt(-1, -1), Pt(0, 0))          // enters by exactly the corner cell
        assertEquals(listOf(0), lit(s))
        s.poly(Pt(-20, 6), Pt(20, 6))         // crosses the whole row
        assertEquals(13, lit(s).count { cellY(it) == 6 })
    }

    @Test fun edgesAreInclusiveAndOnePastIsNot() {
        val s = ToyScene()
        s.poly(Pt(12, 12)); s.poly(Pt(13, 12)); s.poly(Pt(12, 13)); s.poly(Pt(-1, 0)); s.poly(Pt(0, -1))
        assertEquals(listOf(168), lit(s))
    }

    @Test fun cornerCellsCollideInternallyButNeverShowOnTheMask() {
        val s = ToyScene()
        val corners = listOf(Pt(0, 0), Pt(12, 0), Pt(0, 12), Pt(12, 12))
        val a = corners.map { s.poly(it) }
        val b = corners.map { s.poly(it) }
        assertTrue((a + b).all { it.collided })
        assertTrue(a.zip(b).all { (x, y) -> x.collidedWith(y) })
        assertFalse(a[0].collidedWith(a[1]))
        val masked = ToyScene.maskForDisplay(s.render())
        assertTrue(corners.all { masked[cellId(it.x, it.y)] == 0 })
        assertTrue(corners.all { s.render()[cellId(it.x, it.y)] > 0 })
    }

    @Test fun entryFromOffscreenCollidesOnlyOnceInside() {
        val s = ToyScene()
        s.setBase(ToyFrame(listOf(cellId(0, 5))))
        val p = s.poly(Pt(-4, 5), Pt(-1, 5))
        val seen = ArrayList<Boolean>()
        repeat(6) { seen.add(p.collided); p.move(1, 0) }
        // spans: -4..-1, -3..0, -2..1, -1..2, 0..3, 1..4 -> it touches (0,5) for exactly four steps
        assertEquals(listOf(false, true, true, true, true, false), seen)
    }

    @Test fun collidedAndCollidedWithDisagreeWhenTheOverlapIsTheBaseFrame() {
        val s = ToyScene()
        s.setBase(ToyFrame(listOf(cellId(4, 4))))
        val a = s.poly(Pt(4, 4)); val b = s.poly(Pt(9, 9))
        assertTrue(a.collided)
        assertFalse(a.collidedWith(b)); assertFalse(b.collided)
    }

    @Test fun manyPolysOnOneCellAllCollideAndReleaseTogether() {
        val s = ToyScene()
        val ps = List(30) { s.poly(Pt(6, 6)) }
        assertTrue(ps.all { it.collided })
        ps.drop(1).forEach { it.destroy() }
        assertFalse(ps[0].collided)
        assertEquals(1, s.polys().size)
    }

    @Test fun destroyingDuringIterationIsSafeAndImmediate() {
        val h = Harness(
            "def on_start():\n for i in polys():\n  pass\n poly((5,5),tag=\"a\")\n poly((5,5),tag=\"a\")\n poly((5,5),tag=\"a\")\n poly((9,9),tag=\"z\")\n" +
                "def on_tick():\n n=0\n for o in polys(\"a\"):\n  if o.collided:\n   o.destroy()\n   n=n+1",
        ).start()
        h.run(100)
        // three stacked: destroying #1 leaves #2 and #3 still touching, so #2 goes too; #3 is alone and survives
        assertEquals(listOf<Any?>(2L, 1), listOf(h.v("n"), h.rt.scene.polys("a").size))
        assertFalse(h.rt.scene.polys("a")[0].collided)
        assertEquals(1, h.rt.scene.polys("z").size)
    }

    @Test fun destroyedPolyKeptInAVariableIsInert() {
        val h = Harness("def on_start():\n a=poly((1,1))\n b=poly((1,1))\n a.destroy()\n c=a.collided\n d=b.collided\n a.move(5,5)\n a.x=7\n e=a.collided_with(b)").start()
        assertEquals(false, h.v("c")); assertEquals(false, h.v("d")); assertEquals(false, h.v("e"))
        assertEquals(1, h.rt.scene.polys().size)
        assertTrue(h.rt.errors.isEmpty())
    }

    @Test fun scrollingObstacleHitsTheRunnerExactlyOnce() {
        val h = Harness(
            "def on_start():\n hits=0\n hot=False\n dino=poly((2,10),(2,12))\n poly((14,10),(14,12),tag=\"cactus\")\n" +
                "def on_tick():\n for c in polys(\"cactus\"):\n  c.move(-1,0)\n  if c.collided_with(dino):\n   if not hot:\n    hits=hits+1\n   hot=True\n  else:\n   hot=False\n  if c.x<-3:\n   c.destroy()",
        ).start()
        h.run(3000)
        assertEquals(1L, h.v("hits"))
        assertTrue(h.rt.scene.polys("cactus").isEmpty())
    }

    @Test fun hugeAndNegativeValuesThroughCodeNeverCrashTheRuntime() {
        val h = Harness(
            "def on_start():\n a=poly((-99999999999,5),(99999999999,5))\n b=poly((0,0),(random(-5000,5000),random(-5000,5000)))\n a.move(-99999999999,0)\n a.x=1000000000000\n n=a.x\n c=a.collided",
        ).start().run(500)
        assertEquals(1024L, h.v("n"))
        assertTrue(h.rt.errors.isEmpty())
        h.rt.render()
    }

    @Test fun brightnessLayersAndZeroBrightnessGhosts() {
        val s = ToyScene()
        s.setBase(ToyFrame(listOf(cellId(1, 1), cellId(2, 2)), 80, mapOf(cellId(2, 2) to 10)))
        val ghost = s.poly(Pt(1, 1), brightness = 0)
        assertFalse(ghost.collided)
        assertEquals(80, s.render()[cellId(1, 1)])
        assertEquals(10, s.render()[cellId(2, 2)])
        val top = s.poly(Pt(2, 2), brightness = 55)
        assertTrue(top.collided); assertEquals(55, s.render()[cellId(2, 2)])
    }
}
