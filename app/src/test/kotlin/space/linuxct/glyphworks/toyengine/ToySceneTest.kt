package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class ToySceneTest {
    private fun frame(vararg ids: Int, b: Int = 100, o: Map<Int, Int> = emptyMap()) =
        ToyFrame(ids.toList(), b, o)

    @Test fun idMath() {
        assertEquals(168, cellId(12, 12))
        assertEquals(13, cellId(0, 1))
        assertEquals(12 to 12, cellX(168) to cellY(168))
    }

    @Test fun frameBrightnessDefaultAndOverride() {
        val buf = frame(1, 43, b = 50, o = mapOf(43 to 30)).toBuffer()
        assertEquals(50, buf[1]); assertEquals(30, buf[43]); assertEquals(0, buf[2])
    }

    @Test fun frameRejectsBadInput() {
        assertThrows(IllegalArgumentException::class.java) { frame(169) }
        assertThrows(IllegalArgumentException::class.java) { frame(1, b = 101) }
    }

    @Test fun bresenhamIncludesEndpointsAndIsConnected() {
        val line = bresenham(Pt(0, 0), Pt(5, 2))
        assertEquals(Pt(0, 0), line.first()); assertEquals(Pt(5, 2), line.last())
        assertEquals(6, line.size)
        line.zipWithNext().forEach { (a, b) ->
            assertTrue(Math.abs(a.x - b.x) <= 1 && Math.abs(a.y - b.y) <= 1)
        }
    }

    @Test fun pointAndLineRender() {
        val s = ToyScene()
        s.poly(Pt(0, 0)); s.poly(Pt(2, 2), Pt(5, 2), brightness = 40)
        val r = s.render()
        assertEquals(100, r[cellId(0, 0)])
        assertEquals(listOf(40, 40, 40, 40), (2..5).map { r[cellId(it, 2)] })
    }

    @Test fun offscreenIsClippedButSlopeIsKept() {
        val s = ToyScene()
        val p = s.poly(Pt(-5, 6), Pt(5, 6))
        val lit = s.render().withIndex().filter { it.value > 0 }.map { it.index }
        assertEquals((0..5).map { cellId(it, 6) }, lit)
        assertFalse(p.collided)
        s.poly(Pt(20, 20), Pt(30, 30)); s.poly(Pt(-3, -3))
        assertEquals(lit, s.render().withIndex().filter { it.value > 0 }.map { it.index })
    }

    @Test fun cornerCellsAreValidInternallyAndMaskedAtOutput() {
        val s = ToyScene()
        val a = s.poly(Pt(0, 0)); val b = s.poly(Pt(0, 0))
        assertTrue(a.collided && b.collided)
        val r = s.render()
        assertEquals(100, r[0])
        assertEquals(0, ToyScene.maskForDisplay(r)[0])
        assertEquals(100, ToyScene.maskForDisplay(IntArray(CELLS) { 100 })[cellId(6, 6)])
        assertEquals(137, ToyScene.maskForDisplay(IntArray(CELLS) { 100 }).count { it > 0 })
    }

    @Test fun collidesWithBaseFrame() {
        val s = ToyScene(); s.setBase(frame(cellId(3, 3)))
        val p = s.poly(Pt(0, 3), Pt(2, 3))
        assertFalse(p.collided)
        p.move(1, 0)
        assertTrue(p.collided)
        p.setPos(8, 8)
        assertFalse(p.collided)
    }

    @Test fun collidedVsCollidedWith() {
        val s = ToyScene()
        val a = s.poly(Pt(0, 5), Pt(4, 5), tag = "a")
        val b = s.poly(Pt(4, 3), Pt(4, 8), tag = "b")
        val c = s.poly(Pt(10, 10), tag = "c")
        assertTrue(a.collided && b.collided && !c.collided)
        assertTrue(a.collidedWith(b) && b.collidedWith(a))
        assertFalse(a.collidedWith(c))
        assertFalse(a.collidedWith(a))
        s.setBase(frame(cellId(10, 10)))
        assertTrue(c.collided)
        assertFalse(a.collidedWith(c))
    }

    @Test fun destroyMidTickClearsCollisionImmediately() {
        val s = ToyScene()
        val a = s.poly(Pt(5, 5)); val b = s.poly(Pt(5, 5))
        assertTrue(a.collided)
        b.destroy()
        assertFalse(a.collided)
        assertTrue(b.destroyed); assertFalse(b.collided)
        assertFalse(a.collidedWith(b))
        assertEquals(0, s.render()[cellId(5, 5)].let { 0 })
        b.setPos(1, 1); b.move(1, 1)
        assertEquals(listOf(a), s.polys())
        b.destroy()
    }

    @Test fun destroyRemovesFromRender() {
        val s = ToyScene(); val a = s.poly(Pt(2, 2)); a.destroy()
        assertTrue(s.render().all { it == 0 })
    }

    @Test fun tagsAndFiltering() {
        val s = ToyScene()
        s.poly(Pt(1, 1), tag = "cactus"); val b = s.poly(Pt(2, 2), tag = "cactus"); s.poly(Pt(3, 3))
        assertEquals(2, s.polys("cactus").size)
        assertEquals(setOf("cactus"), s.tags())
        b.destroy()
        assertEquals(1, s.polys("cactus").size)
    }

    @Test fun zeroBrightnessPolyIsNotLitAndNeverCollides() {
        val s = ToyScene()
        val a = s.poly(Pt(4, 4), brightness = 0); val b = s.poly(Pt(4, 4))
        assertFalse(a.collided); assertFalse(b.collided)
    }

    @Test fun laterPolyDrawsOnTop() {
        val s = ToyScene(); s.setBase(frame(cellId(1, 1), b = 20))
        s.poly(Pt(1, 1), brightness = 60)
        assertEquals(60, s.render()[cellId(1, 1)])
    }

    @Test fun threeWayOverlapMarksAll() {
        val s = ToyScene()
        val ps = List(3) { s.poly(Pt(6, 6)) }
        assertTrue(ps.all { it.collided })
    }
}
