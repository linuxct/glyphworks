package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.core.design.MarqueeFont
import space.linuxct.glyphworks.matrix.Font3x5
import space.linuxct.glyphworks.matrix.MatrixCanvas

class ToyMarqueeTest {
    // Sample one unmasked column as the entire message passes it, including the last digit.
    private fun assertScroll(statement: String, expected: String) {
        val h = Harness("def on_start():\n $statement\n active=not anim_done()\ndef on_tick():\n $statement").start()
        assertEquals(true, h.v("active"))
        val first = h.rt.render()
        val columns = MarqueeFont.strip(expected)
        for (bits in columns) {
            val picture = h.rt.render()
            for (row in 0 until MarqueeFont.HEIGHT) {
                val brightness = if (bits and (1 shl row) != 0) 100 else 0
                assertEquals("$statement at ${h.clock.t}ms, row $row", brightness, picture[cellId(1, row + 2)])
            }
            h.run(100)
        }
        h.run(100) // the last column leaves the left edge
        repeat(5) {
            assertTrue("$statement should clear the panel at ${h.clock.t}ms", h.rt.render().all { it == 0 })
            h.run(100)
        }
        h.run((GRID - 2) * 100L)
        assertArrayEquals("$statement should wrap", first, h.rt.render())
        assertTrue(h.rt.errors.toString(), h.rt.errors.isEmpty())
    }

    @Test fun oversizedNumbersKeepSignPrecisionAndAllIntegerDigits() {
        assertScroll("show_number(12345,0)", "12345")
        assertScroll("show_number(-1000,0)", "-1000")
        assertScroll("show_number(9999.5,0)", "10000")
        assertScroll("show_number(-12345.678,2)", "-12345.68")
        assertScroll("show_number(9223372036854775807,1)", "9223372036854775807.0")
    }

    @Test fun fourCharactersStillSplitAcrossTwoRowsWithoutATimer() {
        for (value in listOf("2026", "-999", "9999")) {
            val canvas = MatrixCanvas(GRID)
            Font3x5.drawStringCentered(canvas, value.take(2), 1, 100)
            Font3x5.drawStringCentered(canvas, value.takeLast(2), 7, 100)
            val h = Harness("def on_start():\n show_number($value,2)").start()
            assertArrayEquals(value, canvas.buf, h.rt.render())
            assertNull(h.rt.nextEventTime)
        }
    }

    @Test fun joinedTextScrollsWithoutRewindingAndMissingGlyphsAreLocal() {
        assertScroll("show_text(\"Café\"+\" 42!\")", "Cafe 42!")
        assertScroll("show_text(\"A\\n猫Z\")", "A ?Z")
    }

    @Test fun shortMessagesMoveImmediatelyOnScheduleAndRemainVisibleInThumbnails() {
        val toy = Toy(code = "def on_start():\n show_text(\"H\")")
        val h = Harness(toy.code).start()
        val initial = h.rt.render()
        assertEquals(100, initial[cellId(4, 2)])
        assertArrayEquals(initial, ToyThumbnail.cells(toy))
        assertArrayEquals(initial, h.run(99).rt.render())
        val next = h.run(1).rt.render()
        assertEquals(0, next[cellId(4, 2)])
        assertEquals(100, next[cellId(3, 2)])
        for (text in listOf("H", "Hi", "Hello")) {
            val card = ToyThumbnail.cells(Toy(code = "def on_tick():\n show_text(\"$text\")"), 700L)
            assertTrue(text, ToyScene.maskForDisplay(card).any { it > 0 })
        }
    }

    @Test fun aChangingPhoneValueReplacesTheMessageAndAnEmptyValueClearsOnlyTheBase() {
        val key = "android.os.Build.MODEL"
        var model: String? = null
        val data = object : ToyData by NoToyData {
            override fun read(key: String) = model
        }
        val toy = Toy(code = """
            def on_start():
             p=poly((4,2),brightness=50)
            def on_tick():
             show_text=system_read("$key","H")
             show_text(show_text)
             done=anim_done()
        """.trimIndent())
        assertEquals(listOf(key), ToyRequests.from(toy).customKeys)
        val clock = ManualClock()
        val rt = ToyRuntime(toy, clock, data = data)
        rt.start()
        fun tick() { clock.t += 100; rt.advance() }
        tick()
        val p = rt.scene.polys().single()
        assertTrue(p.collided)
        assertEquals(false, rt.vars["done"])
        tick()
        assertFalse(p.collided)
        model = "Pixel"
        tick()
        val expected = ToyThumbnail.cells(Toy(code = "def on_start():\n show_text(\"Pixel\")"))
        expected[cellId(4, 2)] = 50
        assertArrayEquals(expected, rt.render())
        model = ""
        tick()
        assertEquals(true, rt.vars["done"])
        assertFalse(p.collided)
        tick()
        assertArrayEquals(IntArray(CELLS).apply { this[cellId(4, 2)] = 50 }, rt.render())
        assertTrue(rt.errors.toString(), rt.errors.isEmpty())
    }

    @Test fun baseActionsReplaceOneAnotherAndStopFreezesTheLastPicture() {
        val toy = Toy(
            framedata = mapOf("a" to frameOf(84), "b" to frameOf(85)),
            animation = mapOf("blink" to ToyAnimation(listOf("a", "b"), 0.1)),
        )
        val h = Harness("""
            def on_start():
             show_text("Hi")
             wait(0.2)
             play_anim("blink")
             wait(0.2)
             show_number(12345,0)
             wait(0.2)
             show_frame("a")
             idle=anim_done()
             wait(0.2)
             show_text("Hi")
            def on_press():
             show_number(5,0)
        """.trimIndent(), toy).start()
        val hi = h.rt.render()
        assertArrayEquals(frameOf(85).toBuffer(), h.run(300).rt.render())
        val scrolling = h.run(100).rt.render()
        assertFalse(scrolling.contentEquals(h.run(100).rt.render()))
        assertArrayEquals(frameOf(84).toBuffer(), h.run(200).rt.render())
        assertEquals(true, h.v("idle"))
        assertArrayEquals(hi, h.run(100).rt.render())
        h.press()
        assertNull(h.rt.nextEventTime)
        assertArrayEquals(ToyThumbnail.cells(Toy(code = "def on_start():\n show_number(5,0)")), h.rt.render())
        val stopped = Harness("def on_start():\n show_text(\"Hi\")\n wait(0.15)\n stop()").start().run(100)
        val last = stopped.rt.render()
        stopped.run(500)
        assertTrue(stopped.rt.stopped)
        assertNull(stopped.rt.nextEventTime)
        assertArrayEquals(last, stopped.rt.render())
    }

    @Test fun invalidArgumentsAreRejectedAndDynamicValuesMustBeText() {
        for (args in listOf("", "1", "True", "\"A\",\"B\"", "\"A\"+1", "system_read(\"cell.bars\",0)")) {
            assertThrows(ToyParseException::class.java) { ToyCode.parse("def on_press():\n show_text($args)") }
        }
        val h = Harness("def on_start():\n s=5\n show_text(s)").start()
        assertEquals(listOf("expected text"), h.rt.errors)
    }
}
