package space.linuxct.glyphworks.ui

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToyDeckStateTest {
    private val toys = listOf("clock", "dino", "weather", "battery")

    @Test fun `request card is reachable but persists no extra toy`() {
        val state = ToyDeckState(toys, "battery")
        state.beginSwipe()
        state.swipe(1f)
        assertEquals(ToyRequest.ID, state.selectedId)
        assertEquals(toys.size, state.selectedIndex)
        assertEquals(toys + ToyRequest.ID, state.cards)
        state.beginSwipe()
        state.swipe(-1f)
        assertEquals("battery", state.selectedId)
        assertEquals(ToyRequest.ID, state.cards.last())
    }

    @Test fun `request focus can be restored without changing the saved order`() {
        val state = ToyDeckState(toys, ToyRequest.ID)
        assertEquals(ToyRequest.ID, state.selectedId)
        state.stop()
        assertEquals(toys.size.toFloat(), state.position, 0f)
        assertEquals(toys, state.order)
    }

    @Test fun `flick uses gesture start and a new touch reanchors to visible position`() = runTest {
        val roster = (0..19).map { "toy$it" }
        for (direction in listOf(-1, 1)) {
            val state = ToyDeckState(roster, "toy10")
            state.beginSwipe()
            state.swipe(1.8f * direction)
            state.finishSwipe(100f * direction, this)
            assertEquals(10 + 2 * direction, state.selectedIndex)
            // Interrupt before settling. The next gesture starts at the current drawing,
            // not the old gesture origin or the pending animation's target card.
            state.beginSwipe()
            assertEquals(10f + 1.8f * direction, state.position, 0.001f)
            state.swipe(1.8f * direction)
            state.finishSwipe(100f * direction, this)
            assertEquals(10 + 4 * direction, state.selectedIndex)
            state.stop()
        }
    }

    @Test fun `saving dialog order keeps the same toy centered`() {
        val state = ToyDeckState(toys, "dino")
        val edited = listOf("weather", "clock", "battery", "dino")
        assertTrue(state.applyOrder(edited))
        assertEquals("dino", state.selectedId)
        assertEquals(3f, state.position, 0f)
        assertEquals(edited + ToyRequest.ID, state.cards)
        assertEquals(edited, state.order)
    }
}
