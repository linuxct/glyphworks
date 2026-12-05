package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class ToyProbeTest {
    @Test fun extremeCoordinatesDoNotOverflowOrHang() {
        val s = ToyScene()
        val p = s.poly(Pt(Int.MIN_VALUE, 0), Pt(Int.MAX_VALUE, 12))
        p.setPos(Int.MAX_VALUE, Int.MIN_VALUE)
        p.move(Int.MAX_VALUE, Int.MAX_VALUE)
        val t0 = System.nanoTime()
        s.render()
        assertTrue("render too slow", (System.nanoTime() - t0) < 500_000_000L)
    }

    @Test fun hugeCoordinatesKeepTheirShape() {
        val s = ToyScene()
        val p = s.poly(Pt(0, 6), Pt(Int.MAX_VALUE, 6))
        assertEquals(13, s.render().count { it > 0 })
        p.setPos(Int.MIN_VALUE, 6) // clamped to -1024, so the far end (+1024) lands exactly on x=0
        assertEquals(listOf(cellId(0, 6)), s.render().withIndex().filter { it.value > 0 }.map { it.index })
        p.move(Int.MAX_VALUE, 0); p.move(Int.MAX_VALUE, 0)
        assertEquals(COORD_LIMIT, p.x)
    }

    @Test fun hugeLineStillCrossesTheGrid() {
        val s = ToyScene()
        s.poly(Pt(-1000, 6), Pt(1000, 6))
        assertEquals(13, s.render().count { it > 0 })
    }

    @Test fun diagonalThroughCorners() {
        val s = ToyScene()
        s.poly(Pt(-3, -3), Pt(15, 15))
        assertEquals(13, s.render().count { it > 0 })
    }

    @Test fun collisionIsOrderIndependent() {
        fun run(swap: Boolean): List<Boolean> {
            val s = ToyScene()
            val a = Pt(2, 2) to Pt(6, 2); val b = Pt(4, 0) to Pt(4, 4)
            val (x, y) = if (swap) listOf(b, a).let { it[0] to it[1] } else a to b
            val p = s.poly(x.first, x.second); val q = s.poly(y.first, y.second)
            return listOf(p.collided, q.collided)
        }
        assertEquals(listOf(true, true), run(false)); assertEquals(listOf(true, true), run(true))
    }

    @Test fun movingBackAndForthRecomputes() {
        val s = ToyScene(); val a = s.poly(Pt(0, 0), tag = "a"); val b = s.poly(Pt(5, 5))
        repeat(3) { a.setPos(5, 5); assertTrue(a.collided && b.collided); a.setPos(0, 0); assertFalse(a.collided || b.collided) }
    }

    @Test fun baseClearedReleasesCollision() {
        val s = ToyScene(); s.setBase(ToyFrame(listOf(cellId(1, 1))))
        val p = s.poly(Pt(1, 1)); assertTrue(p.collided)
        s.setBase(null); assertFalse(p.collided)
    }

    @Test fun renderDoesNotLeakInternalBuffer() {
        val s = ToyScene(); s.poly(Pt(1, 1))
        s.render()[cellId(1, 1)] = 0
        assertEquals(100, s.render()[cellId(1, 1)])
    }
}
