package space.linuxct.glyphworks.ui.design

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.core.design.*

/** The brush brightness works like a colour in a paint program: pick a shade, paint, add shades. */
class EditorPaletteTest {
    private val home = PokemonCodename.BELLSPROUT
    private fun state() = EditorState(
        Design(
            id = "0123456789abcdef0123456789abcdef", name = "T", kind = DesignKind.DYNAMIC, levels = DEFAULT_LEVELS,
            variants = mapOf(home.codename to DesignVariant(listOf(DesignFrame(100, DesignFrames.blank(home))))),
        ),
        home,
    )

    private fun EditorState.dab(x: Int, y: Int) { beginStroke(); paint(x, y); endStroke() }

    @Test fun aNewShadeBecomesTheBrushAndPaintsAtExactlyThatBrightness() {
        val s = state()
        assertTrue(s.canAddShade)
        assertTrue(s.addBrushLevel(1000))
        assertEquals(1000, s.brushValue()); assertEquals(DEFAULT_LEVELS + 1000, s.design.levels)
        s.dab(6, 6)
        assertEquals(1000, s.frames[0].frame.copyOfCells()[6 * 13 + 6])
        s.brushIndex = 2; s.dab(5, 6)                                   // the old shades still work
        assertEquals(4095, s.frames[0].frame.copyOfCells()[6 * 13 + 5])
        assertEquals("the first dab is unchanged", 1000, s.frames[0].frame.copyOfCells()[6 * 13 + 6])
    }

    @Test fun everyShadeIsAvailableAsASwatchUpToTheLimit() {
        val s = state()
        for (level in listOf(500, 900, 1300, 1700, 2500)) assertTrue(s.addBrushLevel(level))
        assertEquals(8, s.brushIndices.size); assertFalse(s.canAddShade)
        assertFalse("no room for a ninth", s.addBrushLevel(3000))
        assertEquals(8, s.design.levels.size)
    }

    @Test fun aShadeThatAlreadyExistsIsSelectedNotDuplicated() {
        val s = state()
        s.addBrushLevel(700)
        s.brushIndex = 0
        assertFalse(s.addBrushLevel(700))
        assertEquals(3, s.brushIndex); assertEquals(4, s.design.levels.size)
    }

    @Test fun addingAShadeLeavesExistingPixelsAlone() {
        val s = state()
        s.brushIndex = 1; s.dab(3, 3)
        val before = s.frames[0].frame.copyOfCells().toList()
        s.addBrushLevel(321)
        assertEquals(before, s.frames[0].frame.copyOfCells().toList())
        assertEquals(DEFAULT_LEVELS + 321, s.design.levels)
    }

    @Test fun reshadingChangesTheBrushNotWhatIsAlreadyPainted() {
        val s = state(); s.addBrushLevel(1000); s.dab(2, 2)
        assertTrue(s.setBrushLevel(3, 1500))
        assertEquals("pixels keep the brightness they were painted with", 1000, s.frames[0].frame.copyOfCells()[2 * 13 + 2])
        s.dab(3, 2)
        assertEquals(1500, s.frames[0].frame.copyOfCells()[2 * 13 + 3])
    }
}
