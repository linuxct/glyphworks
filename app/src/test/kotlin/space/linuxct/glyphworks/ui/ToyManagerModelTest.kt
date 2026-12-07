package space.linuxct.glyphworks.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToyManagerModelTest {
    private val rows = listOf(
        ManagerRow("clock", "Clock", false), ManagerRow("dice", "Dice", false), ManagerRow("ambient", "Ambient", false),
        ManagerRow("toy:a", "Rain", true, ManagerRow.Kind.TOY), ManagerRow("design:b", "Sunrise", true, ManagerRow.Kind.ANIMATION),
    )
    private fun model(on: Set<String>, order: List<String> = listOf("ambient", "clock", "dice", "toy:a", "design:b")) = ToyManagerModel(rows, { it in on }, order)

    @Test fun theRotationComesFirstInPlayingOrderAndTheRestIsSplitIntoYoursAndBuiltIn() {
        val m = model(setOf("dice", "toy:a", "ambient"))
        assertEquals(listOf("ambient", "dice", "toy:a"), m.inRotation().map { it.id })
        assertEquals(listOf("design:b"), m.yours().map { it.id })
        assertEquals(listOf("clock"), m.builtIn().map { it.id })
    }

    @Test fun everyToyIsInExactlyOneSection() {
        for (on in listOf(emptySet(), setOf("clock"), rows.map { it.id }.toSet(), setOf("toy:a", "dice"))) {
            val m = model(on)
            val all = m.inRotation().map { it.id } + m.yours().map { it.id } + m.builtIn().map { it.id }
            assertEquals(rows.map { it.id }.sorted(), all.sorted())
        }
    }

    @Test fun searchNarrowsEverySectionIgnoringCase() {
        val m = model(setOf("clock", "toy:a"))
        assertEquals(listOf("toy:a"), m.inRotation(" RAIN ").map { it.id })
        assertTrue(m.yours("rain").isEmpty()); assertEquals(listOf("design:b"), m.yours("sun").map { it.id })
        assertTrue(m.builtIn("zzz").isEmpty())
    }

    @Test fun aToyMissingFromTheSavedOrderIsStillListedWhenOn() {
        assertEquals(listOf("clock", "toy:a"), model(setOf("toy:a", "clock"), order = listOf("clock")).inRotation().map { it.id })
    }

    @Test fun theLastToyCannotBeTurnedOffButOthersAndOffOnesCan() {
        assertFalse(model(setOf("clock")).canTurnOff("clock"))
        assertTrue(model(setOf("clock", "dice")).canTurnOff("clock"))
        assertTrue(model(setOf("clock")).canTurnOff("dice"))
    }

    @Test fun turningOffTheOneShowingMovesToTheNextPlayingAndWrapsAround() {
        val m = model(setOf("ambient", "clock", "dice"))
        assertEquals("dice", m.successorOf("clock")); assertEquals("ambient", m.successorOf("dice"))
        assertEquals("ambient", m.successorOf("nope"))
    }

    @Test fun reorderingTheOnesThatAreOnLeavesTheOffOnesWhereTheyWere() {
        val full = listOf("a", "off1", "b", "off2", "c")
        assertEquals(listOf("c", "off1", "a", "off2", "b"), mergeOrder(full, listOf("c", "a", "b")))
        assertEquals(full, mergeOrder(full, listOf("a", "b", "c")))
        assertEquals(listOf("off1", "x"), mergeOrder(listOf("off1", "x"), emptyList()))
    }
}
