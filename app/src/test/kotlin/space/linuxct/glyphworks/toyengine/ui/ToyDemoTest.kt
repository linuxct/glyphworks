package space.linuxct.glyphworks.toyengine.ui

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.ToyClock
import space.linuxct.glyphworks.toyengine.ToyRuntime
import space.linuxct.glyphworks.toyengine.ToyScene

class ToyDemoTest {
    @Test fun drawingMatchesTheRealPreviewAtEachCorner() {
        assertEquals(shipOutline.first(), shipOutline.last())
        for (n in 1..shipOutline.size) {
            val toy = lessonEditor(ToyLesson.DRAW, n).state.toy
            val runtime = ToyRuntime(toy, ToyClock { 0L })
            runtime.start()
            val picture = ToyScene().apply { poly(*shipOutline.take(n).toTypedArray()) }.render()
            assertArrayEquals(picture, runtime.render())
            assertTrue(runtime.errors.isEmpty())
            runtime.close()
        }
    }

    @Test fun pressingMovesTheWholeShipUpAndGoingBackRemovesTheAction() {
        val toy = lessonEditor(ToyLesson.FLY).state.toy
        val runtime = ToyRuntime(toy, ToyClock { 0L })
        runtime.start()
        val before = runtime.render()
        assertTrue(before.count { it > 0 } > 10)
        repeat(3) { n ->
            runtime.press()
            val delta = 13 * (n + 1)
            assertArrayEquals(IntArray(before.size) { before.getOrElse(it + delta) { 0 } }, runtime.render())
        }
        assertTrue(runtime.errors.isEmpty())
        runtime.close()

        val earlier = ToyRuntime(lessonEditor(ToyLesson.BUTTON).state.toy, ToyClock { 0L })
        earlier.start()
        earlier.press()
        assertArrayEquals(before, earlier.render())
        earlier.close()
        assertTrue(lessonEditor(ToyLesson.START).state.toy.code.isBlank())
    }
}
