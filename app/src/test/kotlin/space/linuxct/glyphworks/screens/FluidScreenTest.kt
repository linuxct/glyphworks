package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.matrix.PanelMask

class FluidScreenTest {
    @Test
    fun `particles follow roll and pitch without leaving the panel or disappearing`() {
        for (size in listOf(13, 25)) {
            for (material in FluidMaterial.entries) {
                val h = TestHarness(size)
                h.prefs.putInt(PrefKeys.FLUID_MATERIAL, material.ordinal)
                FluidScreen().onActivate(h.context)
                val count = h.lastFrame().count { it > 0 }
                h.incline.roll = 30f
                h.scheduler.tick(3 * size)
                assertTrue(centroid(h.lastFrame(), size, horizontal = true) > size / 2f + 1)
                h.incline.roll = 0f
                h.incline.pitch = 30f
                h.scheduler.tick(3 * size)
                assertTrue(centroid(h.lastFrame(), size, horizontal = false) < size / 2f - 1)
                for (frame in h.frames) {
                    assertEquals(count, frame.count { it > 0 })
                    assertTrue(frame.indices.all { frame[it] == 0 || PanelMask.contains(it % size, it / size, size) })
                }
            }
        }
    }

    @Test
    fun `small and unavailable readings do not drain the settled material`() {
        val h = TestHarness()
        FluidScreen().onActivate(h.context)
        val flat = h.lastFrame()
        h.incline.roll = 3f
        h.scheduler.tick(10)
        assertArrayEquals(flat, h.lastFrame())
        h.incline.roll = 30f
        h.incline.pitch = null
        h.scheduler.tick(10)
        assertArrayEquals(flat, h.lastFrame())
    }

    @Test
    fun `a material change updates the frame and goo moves slower than sand`() {
        val h = TestHarness()
        FluidScreen().onActivate(h.context)
        val sand = h.lastFrame()
        h.prefs.putInt(PrefKeys.FLUID_MATERIAL, FluidMaterial.WATER.ordinal)
        h.scheduler.tick()
        assertTrue(h.lastFrame().max() > 0 && h.lastFrame().filter { it > 0 }.distinct().size == 1)
        assertTrue(sand.indices.all { (sand[it] > 0) == (h.lastFrame()[it] > 0) })

        val gooTilted = landAfterSixTicks(FluidMaterial.GOO)
        val sandTilted = landAfterSixTicks(FluidMaterial.SAND)
        assertTrue(gooTilted < sandTilted)
    }

    private fun landAfterSixTicks(material: FluidMaterial): Float {
        val h = TestHarness()
        h.prefs.putInt(PrefKeys.FLUID_MATERIAL, material.ordinal)
        FluidScreen().onActivate(h.context)
        h.incline.roll = 30f
        h.scheduler.tick(6)
        return centroid(h.lastFrame(), h.size, horizontal = true)
    }

    private fun centroid(frame: IntArray, size: Int, horizontal: Boolean): Float {
        var sum = 0
        var count = 0
        for (i in frame.indices) {
            if (frame[i] == 0) continue
            sum += if (horizontal) i % size else i / size
            count++
        }
        return sum.toFloat() / count
    }
}
