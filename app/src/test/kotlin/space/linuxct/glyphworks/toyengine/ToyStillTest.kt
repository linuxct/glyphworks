package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class ToyStillTest {
    private val bomb = "def on_start():\n while every(0.05,True):\n  x=1/0\n"

    @Test fun anAnimationShowsItsFirstFrame() {
        val t = Toy(framedata = mapOf("a" to ToyFrame(listOf(1, 2)), "b" to ToyFrame(listOf(3, 4, 5, 6))), animation = mapOf("go" to ToyAnimation(listOf("a", "b"), 0.2)))
        val c = ToyStill.cells(t)!!
        assertEquals(listOf(1, 2), c.indices.filter { c[it] > 0 })
    }

    @Test fun withoutAnAnimationTheFullestFrameStandsForTheToy() {
        val t = Toy(framedata = mapOf("none" to ToyFrame(), "bolt" to ToyFrame(listOf(10, 11, 12)), "dot" to ToyFrame(listOf(40))))
        val c = ToyStill.cells(t)!!
        assertEquals(listOf(10, 11, 12), c.indices.filter { c[it] > 0 })
    }

    @Test fun aToyDrawnEntirelyByCodeHasNoStillAndIsNeverRun() {
        assertNull(ToyStill.cells(Toy(code = bomb)))
        assertNull(ToyStill.cells(Toy(framedata = mapOf("e" to ToyFrame()), code = bomb)))
    }

    @Test fun theStoredBrightnessIsKept() {
        val c = ToyStill.cells(Toy(framedata = mapOf("a" to ToyFrame(listOf(7, 8), 100, mapOf(8 to 30)))))!!
        assertEquals(100, c[7]); assertEquals(30, c[8])
    }

    @Test fun anAnimationNamingAMissingFrameFallsBackInsteadOfCrashing() {
        val t = Toy(framedata = mapOf("a" to ToyFrame(listOf(2))), animation = mapOf("go" to ToyAnimation(listOf("ghost"), 0.2)))
        assertNotNull(ToyStill.cells(t))
    }

    @Test fun everyStarterToyEitherHasAStillOrCleanlyHasNone() {
        for (s in ToySamples.all()) { val c = ToyStill.cells(s.toy); if (c != null) assertEquals(CELLS, c.size) }
        assertNotNull("Rain's lightning frame", ToyStill.cells(ToySamples.all().first { it.name == "Rain" }.toy))
        assertNull("Marble is all code", ToyStill.cells(ToySamples.all().first { it.name == "Marble" }.toy))
    }
}
