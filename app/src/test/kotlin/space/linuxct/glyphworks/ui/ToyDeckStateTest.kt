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

    @Test fun `fresh disable keeps its card across recreation but not a fresh launch`() {
        val original = ToyDeckState(toys, "weather", setOf("clock"))
        original.setEnabled("weather", false)
        val sessionCards = listOf("dino", "weather", "battery", ToyRequest.ID, DisabledToys.ID)
        assertEquals(sessionCards, original.cards)
        assertEquals(listOf("clock", "weather"), original.disabledOrder)
        val recreated = ToyDeckState(toys, original.selectedId, original.disabledOrder.toSet(), original.retainedIds)
        assertEquals(sessionCards, recreated.cards)
        assertEquals("weather", recreated.selectedId)
        assertEquals(1f, recreated.position, 0f)

        val relaunched = ToyDeckState(toys, "weather", original.disabledOrder.toSet())
        assertEquals(listOf("dino", "battery", ToyRequest.ID, DisabledToys.ID), relaunched.cards)
        assertEquals("dino", relaunched.selectedId)
        assertEquals(0f, relaunched.position, 0f)
    }

    @Test fun `reorder preserves hidden slots and restoration never selects management actions as toys`() {
        val deck = ToyDeckState(toys, DisabledToys.ID, setOf("clock", "weather"))
        assertTrue(deck.applyOrder(listOf("battery", "dino")))
        val saved = listOf("clock", "battery", "weather", "dino")
        assertEquals(saved, deck.order)
        assertEquals(DisabledToys.ID, deck.selectedId)
        assertEquals(3f, deck.position, 0f)
        deck.setEnabled("weather", true)
        assertEquals(listOf("battery", "weather", "dino", ToyRequest.ID, DisabledToys.ID), deck.cards)
        assertEquals(4f, deck.position, 0f)
        deck.setEnabled("clock", true)
        assertEquals(saved + ToyRequest.ID, deck.cards)
        assertEquals("clock", deck.selectedId)
        assertEquals(0f, deck.position, 0f)
        assertEquals(saved, deck.order)
    }

    @Test fun `an entirely disabled rotation can be recovered without synthetic or obsolete IDs`() {
        val deck = ToyDeckState(toys + DisabledToys.ID + ToyRequest.ID, "battery", (toys + "removed").toSet())
        assertEquals(listOf(ToyRequest.ID, DisabledToys.ID), deck.cards)
        assertEquals(ToyRequest.ID, deck.selectedId)
        deck.swipe(1f)
        assertEquals(DisabledToys.ID, deck.selectedId)
        assertEquals(toys, deck.disabledOrder)
        deck.setEnabled("dino", true)
        assertEquals(listOf("dino", ToyRequest.ID, DisabledToys.ID), deck.cards)
        assertEquals(DisabledToys.ID, deck.selectedId)
        deck.setEnabled("dino", false)
        assertEquals(listOf("dino", ToyRequest.ID, DisabledToys.ID), deck.cards)
        assertEquals(toys, deck.disabledOrder)
    }
}
