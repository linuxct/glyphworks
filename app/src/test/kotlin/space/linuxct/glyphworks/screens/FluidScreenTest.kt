package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.GoldenAscii
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.matrix.PanelMask
import java.io.File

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
                // Review the actual roll, then pitch sequence without a device or graphics stack.
                val dir = File("build/reports/fluid-toy").apply { mkdirs() }
                File(dir, "${material.name.lowercase()}-$size.txt").bufferedWriter().use { out ->
                    h.frames.forEachIndexed { index, frame ->
                        out.appendLine("Frame $index")
                        out.write(GoldenAscii.render(frame, size))
                    }
                }
            }
        }
    }

    @Test
    fun `water and goo cross the panel and reverse as a single gapless pool`() {
        for (size in listOf(13, 25)) for (material in listOf(FluidMaterial.WATER, FluidMaterial.GOO)) {
            val h = TestHarness(size)
            h.prefs.putInt(PrefKeys.FLUID_MATERIAL, material.ordinal)
            FluidScreen().onActivate(h.context)
            val volume = h.lastFrame().count { it > 0 }
            for ((dx, dy) in listOf(1 to 0, -1 to 0, 1 to 1, -1 to -1, 0 to 1, 0 to -1)) {
                val start = h.frames.lastIndex
                h.incline.roll = 30f * dx
                h.incline.pitch = -30f * dy
                h.scheduler.tick(6 * size)
                val context = "$material at ${size}x$size under gravity ($dx, $dy)"
                val settled = h.lastFrame()
                if (dx != 0) assertTrue(context, dx * (centroid(settled, size, true) - size / 2) > 1)
                if (dy != 0) assertTrue(context, dy * (centroid(settled, size, false) - size / 2) > 1)
                assertTrue("$context should travel through intermediate positions", h.frames.lastIndex > start + 1)
                for (i in start + 1..h.frames.lastIndex) {
                    val frame = h.frames[i]
                    assertEquals(context, volume, frame.count { it > 0 })
                    assertTrue(context, frame.indices.all { frame[it] == 0 || PanelMask.contains(it % size, it / size, size) })
                    assertTrue("$context teleported on frame $i", frame.indices.any { frame[it] > 0 && h.frames[i - 1][it] > 0 })
                    assertPool(frame, size, "$context, moving frame $i")
                }
            }
        }
    }

    @Test
    fun `only loose sand can open gaps and changing it to liquid gathers the same grains`() {
        for (size in listOf(13, 25)) for (material in listOf(FluidMaterial.WATER, FluidMaterial.GOO)) {
            val h = TestHarness(size)
            FluidScreen().onActivate(h.context)
            val initialVolume = h.lastFrame().count { it > 0 }
            h.incline.roll = 30f
            assertTrue("Sand should open gaps in transit on ${size}x$size", (1..size).any {
                h.scheduler.tick()
                hasGap(h.lastFrame(), size)
            })
            h.incline.roll = 0f
            h.prefs.putInt(PrefKeys.FLUID_MATERIAL, material.ordinal)
            h.scheduler.tick()
            val pool = h.lastFrame()
            assertEquals(initialVolume, pool.count { it > 0 })
            assertPool(pool, size, "Settled sand switched to $material")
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
    fun `a material change updates the frame and goo moves slower than sand and water`() {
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
        assertTrue(gooTilted < landAfterSixTicks(FluidMaterial.WATER))
    }

    private fun landAfterSixTicks(material: FluidMaterial): Float {
        val h = TestHarness()
        h.prefs.putInt(PrefKeys.FLUID_MATERIAL, material.ordinal)
        FluidScreen().onActivate(h.context)
        h.incline.roll = 30f
        h.scheduler.tick(6)
        return centroid(h.lastFrame(), h.size, horizontal = true)
    }

    // Solid rows/columns catch holes and fissures. Edge connectivity additionally rules
    // out two separate puddles or a string of pixels joined only at their corners.
    private fun assertPool(frame: IntArray, size: Int, message: String) {
        assertTrue("$message has a gap", !hasGap(frame, size))
        val seen = mutableSetOf<Int>()
        val queue = ArrayDeque<Int>()
        fun visit(x: Int, y: Int) {
            if (x !in 0 until size || y !in 0 until size) return
            val cell = y * size + x
            if (frame[cell] > 0 && seen.add(cell)) queue.addLast(cell)
        }
        val first = frame.indexOfFirst { it > 0 }
        assertTrue("$message is empty", first >= 0)
        visit(first % size, first / size)
        while (queue.isNotEmpty()) {
            val cell = queue.removeFirst()
            val x = cell % size
            val y = cell / size
            visit(x - 1, y)
            visit(x + 1, y)
            visit(x, y - 1)
            visit(x, y + 1)
        }
        assertEquals("$message separated", frame.count { it > 0 }, seen.size)
    }

    private fun hasGap(frame: IntArray, size: Int): Boolean {
        fun brokenSpan(start: Int, stride: Int): Boolean {
            var lastLit = -1
            for (i in 0 until size) if (frame[start + i * stride] > 0) {
                if (lastLit >= 0 && i > lastLit + 1) return true
                lastLit = i
            }
            return false
        }
        return (0 until size).any { brokenSpan(it * size, 1) || brokenSpan(it, size) }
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
