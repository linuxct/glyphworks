package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class ToyJsonTest {
    private val dino = ToyFrame(listOf(43, 44), 50, mapOf(43 to 30))
    private val spec = Toy(
        author = "imspec1al", modified = 1793717220,
        framedata = mapOf("dino" to dino, "dino2" to ToyFrame(listOf(1))),
        animation = mapOf("run" to ToyAnimation(listOf("dino", "dino2"), 0.3, true)),
        code = "def on_start():\n play_anim(\"run\")",
    )

    @Test fun encodesTheSpecSchemaExactly() {
        assertEquals(
            "{\"v\":1,\"author\":\"imspec1al\",\"modified\":1793717220,\"framedata\":{\"dino\":{\"pixels\":[43,44],\"brightness\":{\"default\":50,\"30\":[43]}}," +
                "\"dino2\":{\"pixels\":[1]}},\"animation\":{\"run\":{\"frames\":[\"dino\",\"dino2\"],\"dif\":0.3}},\"code\":\"def on_start():\\n play_anim(\\\"run\\\")\"}",
            ToyJson.encode(spec),
        )
    }

    @Test fun roundTripsAndIsCanonical() {
        val text = ToyJson.encode(spec)
        val back = (ToyJson.decode(text) as ToyJson.Result.Ok).toy
        assertEquals(spec, back)
        assertEquals(text, ToyJson.encode(back))
    }

    @Test fun equalToysAlwaysGiveEqualBytes() {
        val a = ToyFrame(listOf(5, 3, 9), 70, mapOf(9 to 20, 3 to 20, 5 to 90))
        val b = ToyFrame(listOf(9, 3, 5), 70, mapOf(5 to 90, 3 to 20, 9 to 20, 100 to 11, 3 to 20))
        assertEquals(ToyJson.encode(Toy(framedata = mapOf("x" to a))), ToyJson.encode(Toy(framedata = mapOf("x" to b))))
    }

    @Test fun defaultsAreOmittedAndComeBack() {
        val t = Toy(author = "a", framedata = mapOf("f" to ToyFrame(listOf(0, 1), 100, mapOf(1 to 100))), animation = mapOf("l" to ToyAnimation(listOf("f"), 1.0)))
        val s = ToyJson.encode(t)
        assertFalse(s.contains("brightness")); assertFalse(s.contains("loop")); assertFalse(s.contains("code"))
        val back = (ToyJson.decode(s) as ToyJson.Result.Ok).toy
        assertTrue(back.animation["l"]!!.loop)
        assertEquals(100, back.framedata["f"]!!.defaultBrightness)
        assertEquals("""{"v":1,"author":"","modified":0}""", ToyJson.encode(Toy()))
        assertTrue(ToyJson.encode(Toy(animation = mapOf("o" to ToyAnimation(emptyList(), 0.5, false)))).contains("\"loop\":false"))
    }

    @Test fun decodesHandWrittenJsonWithDefaultsAndAnyKeyOrder() {
        val r = ToyJson.decode(" { \"code\" : \"\", \"framedata\":{\"a\":{\"brightness\":{\"7\":[1],\"default\":10},\"pixels\":[2,1]}}, \"v\":1 } ")
        val t = (r as ToyJson.Result.Ok).toy
        assertEquals(listOf(1, 2), t.framedata["a"]!!.pixels)
        assertEquals(10, t.framedata["a"]!!.defaultBrightness); assertEquals(mapOf(1 to 7), t.framedata["a"]!!.overrides)
        assertEquals("", t.author); assertEquals(0L, t.modified)
    }

    private fun bad(text: String) = assertTrue("accepted: $text", ToyJson.decode(text) is ToyJson.Result.Invalid)

    @Test fun rejectsEverythingMalformed() {
        val ok = "\"v\":1"
        bad(""); bad("[]"); bad("null"); bad("{"); bad("{}"); bad("{\"v\":2}"); bad("{\"v\":0}"); bad("{\"v\":\"1\"}"); bad("{\"v\":1.5}")
        bad("{$ok,\"author\":5}"); bad("{$ok,\"author\":\"${"a".repeat(65)}\"}"); bad("{$ok,\"modified\":-1}"); bad("{$ok,\"modified\":\"x\"}")
        bad("{$ok,\"framedata\":[]}"); bad("{$ok,\"framedata\":{\"a b\":{\"pixels\":[]}}}"); bad("{$ok,\"framedata\":{\"../x\":{\"pixels\":[]}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[169]}}}"); bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[-1]}}}"); bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1,1]}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1.5]}}}"); bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[\"1\"]}}}"); bad("{$ok,\"framedata\":{\"a\":{}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"default\":101}}}}"); bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"default\":-1}}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"101\":[1]}}}}"); bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"x\":[1]}}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"05\":[1]}}}}"); bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"5\":[200]}}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[1],\"brightness\":{\"5\":[1],\"6\":[1]}}}}")
        bad("{$ok,\"animation\":{\"r\":{\"frames\":[\"nope\"],\"dif\":0.1}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[]}},\"animation\":{\"r\":{\"frames\":[\"a\"]}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[]}},\"animation\":{\"r\":{\"frames\":[\"a\"],\"dif\":0}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[]}},\"animation\":{\"r\":{\"frames\":[\"a\"],\"dif\":-1}}}")
        bad("{$ok,\"framedata\":{\"a\":{\"pixels\":[]}},\"animation\":{\"r\":{\"frames\":[\"a\"],\"dif\":0.1,\"loop\":\"yes\"}}}")
        bad("{$ok,\"code\":5}"); bad("{$ok,\"code\":\"def foo(): pass\"}"); bad("{$ok,\"code\":\"x=\"}")
    }

    @Test fun refusesOversizedInputBeforeParsing() {
        val huge = "{\"v\":1,\"author\":\"" + "a".repeat(6000) + "\"}"
        assertTrue(ToyJson.decode(huge) is ToyJson.Result.Invalid)
        assertTrue(ToyJson.decode("[".repeat(100_000)) is ToyJson.Result.Invalid)
    }

    @Test fun tooManyFramesAndNamesAreBounded() {
        val frames = (0..64).joinToString(",") { "\"f$it\":{\"pixels\":[]}" }
        bad("{\"v\":1,\"framedata\":{$frames}}")
        bad("{\"v\":1,\"framedata\":{\"${"n".repeat(33)}\":{\"pixels\":[]}}}")
    }

    @Test fun decodedCodeIsKeptVerbatimAndRuns() {
        val toy = Toy(
            framedata = mapOf("a" to ToyFrame(listOf(0))),
            code = "def on_start():\n show_frame(\"a\")",
        )
        val back = (ToyJson.decode(ToyJson.encode(toy)) as ToyJson.Result.Ok).toy
        val rt = ToyRuntime(back, ToyClock { 0 }); rt.start()
        assertEquals(100, rt.render()[0])
    }

    @Test fun fuzzedDecodeNeverThrows() {
        val r = kotlin.random.Random(5)
        val base = ToyJson.encode(spec)
        repeat(4000) {
            val i = r.nextInt(base.length)
            val m = base.substring(0, i) + "{}[]\":,0x-.e9 tn\\"[r.nextInt(17)] + base.substring(i + 1)
            ToyJson.decode(m)
        }
    }

    @Test fun nonAsciiIsKeptAndCountedInBytes() {
        val base = ToyJson.utf8Size(Toy(author = ""))
        assertEquals(base + 4, ToyJson.utf8Size(Toy(author = "aaaa")))
        assertEquals(base + 8, ToyJson.utf8Size(Toy(author = "éééé")))      // 2 bytes each
        assertEquals(base + 12, ToyJson.utf8Size(Toy(author = "😀😀😀")))   // 4 bytes each, 2 chars each
        val t = Toy(author = "Zoë😀")
        assertEquals(t, (ToyJson.decode(ToyJson.encode(t)) as ToyJson.Result.Ok).toy)
    }
}
