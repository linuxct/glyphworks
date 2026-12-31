package space.linuxct.glyphworks.screens

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.Cancelable
import space.linuxct.glyphworks.core.PlaybackPort
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.core.design.MarqueeFont
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask

class PlaybackScreenTest {
    @Test fun `the entire sample title and artist pass through the center of each panel`() {
        val expected = MarqueeFont.strip("Orbit - Luma")
        for (size in listOf(13, 25)) ToyPreview(size, FakePrefs()).use { preview ->
            val scale = if (size == 13) 1 else 2
            val center = size / 2
            val top = (size - MarqueeFont.HEIGHT * scale) / 2
            val cycle = expected.size + 3
            preview.select("playback")
            val frames = List(cycle) { step ->
                val frame = preview.frame
                val column = (center / scale + step) % cycle
                for (y in 0 until MarqueeFont.HEIGHT) {
                    val bit = expected.getOrElse(column) { 0 } and (1 shl y)
                    assertEquals("$size step $step, row $y", if (bit == 0) 0 else MAX_BRIGHTNESS,
                        frame[(top + y * scale) * size + center])
                }
                for (i in frame.indices) if (!PanelMask.contains(i % size, i / size, size)) assertEquals(0, frame[i])
                preview.advance(PlaybackMarquee.STEP_MS)
                frame
            }
            assertArrayEquals(frames.first(), preview.frame)
            writeAnimation(size, frames)
        }
    }

    @Test fun `preview presses change only the sample track and respect the shared switch`() {
        val prefs = FakePrefs()
        ToyPreview(13, prefs).use { preview ->
            preview.select("playback")
            val playing = preview.frame
            preview.interact()
            assertArrayEquals(playing, preview.frame)
            prefs.putBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true)
            preview.interact()
            preview.advance(PlaybackMarquee.STEP_MS * 4)
            assertArrayEquals(PlaybackMarquee(13, "Paused").frame(PlaybackMarquee.STEP_MS * 4), preview.frame)
            preview.interact()
            assertArrayEquals(playing, preview.frame)
        }
    }

    @Test fun `track changes restart the marquee but repeated callbacks and old observers cannot rewind it`() {
        for (size in listOf(13, 25)) {
            val h = TestHarness(size)
            lateinit var emit: (String) -> Unit
            var cancelled = false
            val port = PlaybackPort { callback ->
                emit = callback
                callback("Unavailable")
                object : Cancelable { override fun cancel() { cancelled = true } }
            }
            val p = h.ports
            val ports = Ports(p.clock, p.random, p.battery, p.speed, p.spectrum, p.azimuth, p.shake,
                p.tilt, p.incline, p.light, p.connectivity, p.location, p.timer, p.design, playback = port)
            val ctx = ScreenContext(size, h.prefs, ports, h.scheduler, h.context::pushFrame)
            val screen = PlaybackScreen()
            screen.onActivate(ctx)
            val unavailable = h.lastFrame()
            emit("First - Singer")
            val first = h.lastFrame()
            h.scheduler.tick(4)
            emit("First - Singer")
            assertArrayEquals(PlaybackMarquee(size, "First - Singer").frame(4 * PlaybackMarquee.STEP_MS), h.lastFrame())
            assertFalse(first.contentEquals(h.lastFrame()))
            emit("Paused")
            assertArrayEquals(PlaybackMarquee(size, "Paused").frame(0), h.lastFrame())
            val old = emit
            screen.onDeactivate()
            assertTrue(cancelled)
            assertNull(h.scheduler.tickerInterval)
            screen.onActivate(ctx)
            old("Obsolete")
            assertArrayEquals(unavailable, h.lastFrame())
            emit("I") // A short title fits: no wrapping copies and no animation ticker.
            assertNull(h.scheduler.tickerInterval)
            val visibleColumns = (0 until size).filter { x -> (0 until size).any { y -> h.lastFrame()[y * size + x] > 0 } }
            val width = MarqueeFont.width('I') * (if (size == 13) 1 else 2)
            val left = (size - width) / 2
            assertEquals((left until left + width).toList(), visibleColumns)
            screen.onDeactivate()
        }
    }

    @Test fun `non Latin titles reach the platform shaper intact at the native panel resolution`() {
        for (size in listOf(13, 25)) {
            val text = "星空 - ليلى"
            val marquee = PlaybackMarquee(size, text) { input, height ->
                assertEquals(text, input)
                assertEquals(if (size == 13) 9 else 18, height)
                intArrayOf(1, 0, 1 shl (height - 1))
            }
            val frame = marquee.frame(0)
            val left = (size - 3) / 2
            val top = if (size == 13) 2 else 3
            assertEquals(MAX_BRIGHTNESS, frame[top * size + left])
            assertEquals(MAX_BRIGHTNESS, frame[(top + (if (size == 13) 8 else 17)) * size + left + 2])
            assertEquals(2, frame.count { it != 0 })
        }
    }

    /** Review the exact frames exercised above, without device access or real track names. */
    private fun writeAnimation(size: Int, frames: List<IntArray>) {
        val dir = File("build/reports/playback-toy").apply { mkdirs() }
        File(dir, "now_playing_$size.svg").bufferedWriter().use { out ->
            out.appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="300" height="300" viewBox="0 0 $size $size"><rect width="100%" height="100%" fill="black"/>""")
            val duration = frames.size * PlaybackMarquee.STEP_MS
            out.appendLine("<style>@keyframes frame{0%{opacity:1} ${100.0 / frames.size}%{opacity:0} " +
                "100%{opacity:0}} path{fill:white;opacity:0;animation:frame ${duration}ms step-end infinite}</style>")
            frames.forEachIndexed { index, frame ->
                val delay = (index - frames.size) * PlaybackMarquee.STEP_MS
                out.append("<path style=\"animation-delay:${delay}ms\" d=\"")
                for (i in frame.indices) if (frame[i] > 0) out.append("M${i % size} ${i / size}h.85v.85h-.85Z")
                out.appendLine("\"/>")
            }
            out.appendLine("</svg>")
        }
    }
}
