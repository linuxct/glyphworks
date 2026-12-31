package space.linuxct.glyphworks.core.ai

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.*

class ToyAiToolsTest {
    private val toy = Toy(author = "Owner")
    private val context = GlyphToolContext(design = TestDesigns.bellsproutOnly(), toy = toy)
    private val tools = ToyAiTools(toy, search = { error("Unexpected search: $it") }) { error("Unexpected API lookup: $it") }.build()
    private fun call(name: String, args: String, ctx: GlyphToolContext = context): GlyphToolResult =
        tools.single { it.name == name }.run(args, ctx)

    private fun code(source: String) = buildJsonObject { put("code", source) }.toString()
    private val keep = """{"code":null}"""
    private val frames = buildJsonObject {
        put("name", "spark")
        put("kind", "animation")
        put("loop", false)
        putJsonArray("frames") {
            for (value in "+#") add(buildJsonObject {
                put("durationMs", 200)
                putJsonArray("rows") {
                    repeat(13) { y -> add(if (y == 6) "......$value......" else ".............") }
                }
            })
        }
    }.toString()

    @Test fun `the model can draw then program and test a button action before one commit`() {
        val script = listOf(
            ToyAiTools.READ to "{}",
            GlyphAiTools.SET_FRAMES to frames,
            ToyAiTools.CHECK to code("""
                def on_start():
                    p = poly((4,4),(8,4))
                def on_press():
                    p.move(0,1)
                    play_anim("spark")
            """.trimIndent()),
            ToyAiTools.APPLY to keep,
            ToyAiTools.APPLY to keep,
        )
        val client = object : GlyphChatClient {
            val requests = mutableListOf<ChatRequest>()
            override suspend fun respond(request: ChatRequest, onTextDelta: ((String) -> Unit)?): ChatStreamResult {
                val index = requests.size
                requests += request
                val next = script.getOrNull(index)
                return ChatStreamResult.Ok(ChatResponse("r", if (next == null) "Try it" else null,
                    if (next == null) emptyList() else listOf(ChatFunctionCall("c$index", next.first, next.second))))
            }
        }
        val committed = mutableListOf<Toy>()
        val result = runBlocking {
            GlyphAiOrchestrator(client, tools = tools, applyToy = { committed.add(it); null },
                applyDesign = { fail("Leaked a scratch design"); null }).runTurn(
                ToyAiPrompt.instructions, emptyList(), ChatMessageItem.user("Add a spark"), context,
            )
        } as GlyphAiOrchestrator.TurnResult.Success
        val advertised = client.requests.first().tools.map { it.jsonObject.getValue("name").jsonPrimitive.content }
        assertEquals(tools.map { it.name }, advertised)
        assertFalse(GlyphAiTools.APPLY_DESIGN in advertised)
        val outputs = client.requests.last().input.filterIsInstance<ChatFunctionCallOutputItem>().map { it.output }
        assertFalse(outputs[0].contains(toy.author))
        result.toolNotes.take(4).forEachIndexed { index, note -> assertTrue(outputs[index], note.ok) }
        assertFalse(result.toolNotes.last().ok)
        assertEquals(1, result.toolNotes.count { it.changedDesign })
        assertTrue(outputs[2], "after_press" in outputs[2] && "......+......" in outputs[2])
        assertEquals(listOf(50, 100), committed.single().framedata.values.map { it.toBuffer()[84] })
        val anim = committed.single().animation.getValue("spark")
        assertFalse(anim.loop)
        assertEquals(0.2, anim.dif, 0.0001)
        assertEquals(toy.author, committed.single().author)
    }

    @Test fun `prompt example and shipped samples pass the real checks`() {
        val checks = ToyAiChecks { error("Unexpected API lookup: $it") }
        val example = checks.check(toy.copy(code = ToyAiPrompt.example))
        assertNotEquals(example.preview["0ms"], example.preview["300ms"])
        for (sample in ToySamples.all()) checks.check(sample.toy)
        ToyCode.BUILTINS.forEach { assertTrue(it, it in ToyAiPrompt.instructions) }
    }

    @Test fun `disabled calls stay in assistant drafts but are not looked up or run`() {
        val checks = ToyAiChecks { error("Disabled read reached discovery: $it") }
        val checked = checks.check(toy.copy(code = """
            def on_start():
             #if system_read("android.os.PowerManager.isPowerSaveMode",False):
              #play_anim("missing")
             show_text("active")
        """.trimIndent()))
        assertTrue(checked.customKeys.isEmpty())
        assertTrue(checked.toy.code.contains("#play_anim(\"missing\")"))
        assertNotEquals(checked.preview["0ms"], checked.preview["300ms"])
    }

    @Test fun `bad calls missing dormant references runtime errors and oversized payloads never apply`() {
        for (src in listOf(
            "def on_start():\n  import math",
            "def on_tick():\n if elapsed()>90:\n  play_anim(\"missing\")",
            "def on_press():\n show_frame(\"missing\")",
            "def on_start():\n poly(1,2)",
            "def on_press():\n x=1/0",
            "def on_start():\n x=\"" + "x".repeat(5100) + "\"",
        )) {
            val result = call(ToyAiTools.APPLY, code(src))
            assertTrue(result.json, result.isError)
            assertNull(result.toy)
        }
        val badRows = call(GlyphAiTools.SET_FRAMES, frames.replace("......+......", "..+"))
        assertTrue(badRows.json, badRows.isError)
        assertTrue(call(ToyAiTools.APPLY, keep).isError)
        assertNull(call(ToyAiTools.APPLY, code("")).toy)
    }

    @Test fun `image converter produces a named toy frame with no design side effect`() {
        val source = SourceImage(13, 13, IntArray(169) { if (it % 13 == 6) 255 else 0 })
        val result = call(GlyphAiTools.IMAGE_TO_GRID, """{"name":"line","image_index":0}""",
            context.copy(images = listOf(source)))
        assertFalse(result.json, result.isError)
        assertNull(result.design)
        assertNull(result.toy)
        val applied = call(ToyAiTools.APPLY, code("def on_start():\n show_frame(\"line\")"))
        assertFalse(applied.json, applied.isError)
        assertTrue(applied.toy!!.framedata.getValue("line").pixels.contains(84))
    }

    @Test fun `a bad program cannot leave partially applied artwork and the model can fix it`() {
        val drawn = call(GlyphAiTools.SCROLL_FRAMES, """{"name":"wave","source_rows":["202","020"]}""")
        assertFalse(drawn.json, drawn.isError)
        val invalid = call(ToyAiTools.CHECK, code("def on_start():\n play_anim(\"wrong\")"))
        assertTrue(invalid.isError)
        val rejected = call(ToyAiTools.APPLY, keep)
        assertTrue(rejected.isError)
        assertNull(rejected.toy)
        val fixed = call(ToyAiTools.APPLY, code("def on_start():\n play_anim(\"wave\")"))
        assertFalse(fixed.json, fixed.isError)
        assertTrue(fixed.toy!!.animation.getValue("wave").frames.size > 1)
    }

    @Test fun `marquee is staged and can be sequenced with existing artwork`() {
        val result = call(GlyphAiTools.MARQUEE_TEXT, """{"name":"wave","text":"Hi"}""")
        assertFalse(result.json, result.isError)
        val first = Json.parseToJsonElement(result.json).jsonObject.getValue("steps").jsonArray.first()
        val sequence = call(ToyAiTools.ANIMATE,
            """{"name":"pause","frames":[$first,$first],"dif":0.5,"loop":false}""")
        assertFalse(sequence.json, sequence.isError)
        val removed = call(ToyAiTools.REMOVE, """{"kind":"frame","name":$first}""")
        assertTrue(removed.json, removed.isError)
        val applied = call(ToyAiTools.APPLY, code("def on_start():\n play_anim(\"wave\")"))
        assertFalse(applied.json, applied.isError)
        assertEquals(2, applied.toy!!.animation.size)
    }
}
