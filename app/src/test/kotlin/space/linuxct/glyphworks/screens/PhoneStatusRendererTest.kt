package space.linuxct.glyphworks.screens

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.core.CellularStatus
import space.linuxct.glyphworks.core.PHONE_STATUS_TRANSITION_MS
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.PhoneStatusTransition
import space.linuxct.glyphworks.core.RingerStatus
import space.linuxct.glyphworks.core.WifiStatus
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask

class PhoneStatusRendererTest {
    private val sizes = listOf(13, 25)

    @Test fun `cellular labels slide left into five increasingly tall bars and loop`() {
        for (size in sizes) {
            val status = CellularStatus(true, "5G", 3)
            fun frame(at: Long, state: CellularStatus = status) = PhoneStatusRenderer.renderCellular(size, state, at)
            val text = frame(0)
            assertFalse(text.contentEquals(frame(0, status.copy(network = "4G"))))
            val off = status.copy(dataEnabled = false)
            assertFalse(text.contentEquals(frame(0, off)))
            assertArrayEquals(frame(0, off), frame(0, off.copy(network = "4G")))

            val hold = WeatherRenderer.HOLD_MS
            val slide = WeatherRenderer.SLIDE_MS
            assertArrayEquals(text, frame(hold))
            val moving = frame(hold + slide / 4)
            val shift = size / 4
            assertTrue(text.indices.any { text[it] != 0 && it % size in shift until size / 2 })
            for (i in text.indices) if (text[i] != 0 && i % size in shift until size / 2) {
                val translated = i - shift
                if (PanelMask.contains(translated % size, translated / size, size)) {
                    assertEquals(MAX_BRIGHTNESS, moving[translated])
                }
            }
            val bars = frame(hold + slide)
            val runs = (0 until size).map { x -> (0 until size).count { y -> bars[y * size + x] != 0 } }
            val heights = runs.filterIndexed { x, height -> height > 0 && (x == 0 || runs[x - 1] == 0) }
            assertEquals(5, heights.size)
            assertTrue(heights.zipWithNext().all { (left, right) -> left < right })
            val lit = pixels(bars) { it == MAX_BRIGHTNESS }
            val pale = pixels(bars) { it in 1 until MAX_BRIGHTNESS }
            assertTrue(lit.isNotEmpty() && pale.isNotEmpty())
            assertTrue(lit.maxOf { it % size } < pale.minOf { it % size })
            assertArrayEquals(text, frame(WeatherRenderer.LOOP_MS))
        }
    }

    @Test fun `wifi has two wide waves above a dot and brightens outward with signal strength`() {
        for (size in sizes) {
            fun frame(connected: Boolean, bars: Int?) = PhoneStatusRenderer.render(
                size, PhoneStatusKind.WIFI, PhoneStatusSnapshot(wifi = WifiStatus(connected, bars)), 0,
            )
            var previous = frame(true, 0)
            for (bars in 1..5) {
                val stronger = frame(true, bars)
                assertTrue(stronger.indices.all { stronger[it] >= previous[it] })
                assertTrue(stronger.indices.any { stronger[it] > previous[it] })
                previous = stronger
            }
            assertFalse(frame(true, 0).contentEquals(frame(true, null)))
            val disconnected = frame(false, null)
            val mid = size / 2
            val full = frame(true, 5)
            val centerColumn = full.indices.filter { it % size == mid }.map { full[it] > 0 }
            val bands = centerColumn.indices.filter { y ->
                centerColumn[y] && (y == 0 || !centerColumn[y - 1])
            }.map { y -> centerColumn.drop(y).takeWhile { it }.size }
            assertEquals("two 2px waves plus the larger dot on ${size}×${size}", listOf(2, 2, if (size == 13) 3 else 5), bands)
            val columns = full.indices.filter { full[it] != 0 }.map { it % size }
            assertTrue("wide fan on ${size}×${size}", columns.max() - columns.min() >= size - 4)
            val bottom = centerColumn.indexOfLast { it }
            assertTrue(full.indices.none { it / size > bottom && full[it] != 0 })
            for (d in -4..4) assertEquals(MAX_BRIGHTNESS, disconnected[(mid + d) * size + mid + d])
            assertFalse(frame(true, 5).contentEquals(disconnected))
        }
    }

    @Test fun `airplane arrives from south and leaves to the north`() {
        for (size in sizes) {
            val start = 1_000L
            val duration = PHONE_STATUS_TRANSITION_MS
            fun frame(on: Boolean, age: Long, previous: Boolean? = null) = PhoneStatusRenderer.render(
                size, PhoneStatusKind.AIRPLANE, PhoneStatusSnapshot(airplane = on), start + age,
                previous?.let { PhoneStatusTransition(it, start) },
            )
            val steady = frame(true, 0)
            val off = frame(false, 0)
            assertTrue(off.all { it == 0 })
            assertArrayEquals(off, frame(true, 0, false))
            val entry = frame(true, duration * 3 / 4, false)
            val exit = frame(false, duration / 4, true)
            fun meanRow(frame: IntArray) = pixels(frame).map { it / size }.average()
            assertTrue(meanRow(entry) > meanRow(steady))
            assertTrue(meanRow(exit) < meanRow(steady))
            assertArrayEquals(steady, frame(true, duration, false))
            assertArrayEquals(steady, frame(false, 0, true))
            assertArrayEquals(off, frame(false, duration, true))
        }
    }

    @Test fun `hotspot adds and removes arcs in radial order with a permanent center dot`() {
        for (size in sizes) {
            val duration = PHONE_STATUS_TRANSITION_MS
            fun frame(on: Boolean, age: Long, previous: Boolean? = null) = PhoneStatusRenderer.render(
                size, PhoneStatusKind.HOTSPOT, PhoneStatusSnapshot(hotspot = on), age,
                previous?.let { PhoneStatusTransition(it, 0) },
            )
            val dot = pixels(frame(false, 0))
            val inner = pixels(frame(true, duration / 2, false))
            val full = pixels(frame(true, duration))
            assertTrue(size / 2 * size + size / 2 in dot)
            assertTrue(dot.size < inner.size && inner.size < full.size)
            assertTrue(inner.containsAll(dot) && full.containsAll(inner))
            val mid = size / 2
            assertTrue((full - inner).any { it % size == mid && it / size < mid })
            assertFalse((full - dot).any { it % size == mid && it / size > mid })
            fun distanceSquared(i: Int): Int {
                val dx = i % size - mid
                val dy = i / size - mid
                return dx * dx + dy * dy
            }
            assertTrue(inner.maxOf(::distanceSquared) < (full - inner).minOf(::distanceSquared))
            assertEquals(dot, pixels(frame(true, 0, false)))
            assertEquals(full, pixels(frame(false, 0, true)))
            assertEquals(inner, pixels(frame(false, duration / 2, true)))
            assertEquals(dot, pixels(frame(false, duration, true)))
            assertTrue(frame(true, duration).all { it == 0 || it == MAX_BRIGHTNESS })
        }
    }

    @Test fun `ringer and torch show distinct artwork and frames respect the panel mask`() {
        for (size in sizes) {
            val cases = buildList {
                for (ringer in RingerStatus.entries) {
                    add(PhoneStatusRenderer.render(size, PhoneStatusKind.RINGER, PhoneStatusSnapshot(ringer = ringer), 0))
                }
                val off = PhoneStatusRenderer.render(size, PhoneStatusKind.FLASHLIGHT, PhoneStatusSnapshot(flashlight = false), 0)
                val on = PhoneStatusRenderer.render(size, PhoneStatusKind.FLASHLIGHT, PhoneStatusSnapshot(flashlight = true), 0)
                assertTrue(pixels(on).containsAll(pixels(off)))
                assertTrue(pixels(on).size > pixels(off).size)
                assertTrue((pixels(on) - pixels(off)).all { it / size < size / 2 })
                add(off)
                add(on)
                add(PhoneStatusRenderer.render(size, PhoneStatusKind.FLASHLIGHT, PhoneStatusSnapshot(), 0))
            }
            assertEquals(cases.size, cases.map { pixels(it) }.toSet().size)
            for (frame in cases) assertTrue(pixels(frame).all { PanelMask.contains(it % size, it / size, size) })
        }
    }

    private fun pixels(frame: IntArray, predicate: (Int) -> Boolean = { it != 0 }): Set<Int> =
        frame.indices.filterTo(mutableSetOf()) { predicate(frame[it]) }
}
