package space.linuxct.glyphworks.core.ai

import kotlinx.serialization.json.*
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.toyengine.*

/**
 * A private workbench for one turn. Frame tools work on a scratch design, never a library
 * design. Only apply_toy can return an edit to the orchestrator, after checking the whole toy.
 */
internal class ToyAiTools(
    private val original: Toy,
    private val search: (String) -> List<AndroidToyRead.Member>,
    discover: (String) -> List<AndroidToyRead.Member>,
) {
    private val checks = ToyAiChecks(discover)
    private var draft = original
    private val panel = PokemonCodename.BELLSPROUT

    fun build(): List<GlyphTool> = buildList {
        add(tool(READ, "Read the current draft including all code, named frames, animations and remaining bytes.") { _, _ ->
            val payload = ToyJson.canonical(draft)
            success {
                put("code", draft.code)
                put("framedata", payload["framedata"] ?: JsonObject(emptyMap()))
                put("animation", payload["animation"] ?: JsonObject(emptyMap()))
            }
        })
        add(androidReads())
        addEditingTools()
    }

    /** Deliberately excludes all document, rendering and mutation tools. */
    fun pickerTools(onSelected: (String) -> Unit): List<GlyphTool> = listOf(
        androidReads(),
        tool(SELECT, "Choose one complete read for the draft, without applying it.", properties("""
            "key":{"type":"string","description":"Exact system_read key, with any fixed integer in parentheses. No wrapper or fallback."}
        """)) { args, _ ->
            val key = args.getValue("key").jsonPrimitive.content
            require(ToySources.validKey(key)) { "Use a registered reading or a supported Android getter or field." }
            val kind = checks.readKind(key)
            onSelected(key)
            GlyphToolResult(buildJsonObject { put("ok", true); put("type", kind.toString()) }.toString())
        },
    )

    private fun androidReads() =
        tool(ANDROID, "Find supported system_read keys on this Android version. Signatures only, never values.",
            properties("""
                "prefix":{"type":"string","description":"Empty for device-wide search, or a full class or object read path, e.g. android.os.PowerManager."},
                "filter":{"type":"string","description":"Task such as media volume or battery saver. With a prefix, a member name substring. Empty lists available reads."}
            """)) { args, _ ->
            val prefix = args.getValue("prefix").jsonPrimitive.content.trim()
            val filter = args.getValue("filter").jsonPrimitive.content.trim()
            require(prefix.length <= 192 && filter.length <= 192) { "Use a class or getter path and a short name filter." }
            val matches = if (prefix.isEmpty()) search(filter) else checks.members(prefix).asSequence()
                .filter { filter.isEmpty() || it.key.substringAfterLast('.').contains(filter, ignoreCase = true) }
                .take(MAX_MEMBERS + 1).toList()
            require(matches.isNotEmpty()) { "No readable matches. Check the class or getter prefix and try a shorter filter." }
            GlyphToolResult(buildJsonObject {
                put("ok", true)
                put("truncated", matches.size > MAX_MEMBERS)
                putJsonArray("members") {
                    for (i in 0 until minOf(matches.size, MAX_MEMBERS)) {
                        val member = matches[i]
                        add(buildJsonObject {
                            put("key", member.key)
                            put("type", member.type)
                            put("takes_int", member.takesInt)
                            put("continues", member.continues)
                            val description = AndroidReadIndex.describe(member)
                            put("title", description.title)
                            description.hint?.let { put("hint", it) }
                            if (description.arguments.isNotEmpty()) putJsonObject("arguments") {
                                description.arguments.forEach { (value, label) -> put(value.toString(), label) }
                            }
                        })
                    }
                }
            }.toString())
        }

    private fun MutableList<GlyphTool>.addEditingTools() {
        add(tool(GlyphAiTools.SET_FRAMES, "Draw or replace one named frame or a complete named animation. Stages only.",
            targets + properties("""
                "kind":{"type":"string","enum":["frame","animation"]},
                "loop":{"type":["boolean","null"],"description":"For an animation. Null keeps the current value or defaults to true."},
                "frames":{"type":"array","items":{"type":"object","properties":{
                    "rows":{"type":"array","items":{"type":"string"},"description":"13 strings of 13 dots each. Use . off, + half, # full. Include corners."},
                    "durationMs":{"type":["integer","null"],"description":"50 to 60000 ms, null for 120."}
                },"required":["rows","durationMs"],"additionalProperties":false}}
            """)) { args, ctx -> draw(args, ctx) })
        for (source in GlyphAiTools.build()) {
            val description = when (source.name) {
                GlyphAiTools.IMAGE_TO_GRID -> "Convert an attached image into one named frame."
                GlyphAiTools.MARQUEE_TEXT -> "Scroll text in the built-in font as a named animation. Keep it short."
                GlyphAiTools.SCROLL_FRAMES -> "Scroll a wide bitmap as a named animation. Use 0 off, 1 half, 2 full."
                else -> continue
            }
            val props = Json.parseToJsonElement(source.specJson).jsonObject.getValue("parameters")
                .jsonObject.getValue("properties").jsonObject
            add(tool(source.name, "$description Stages only.", targets + (props - "variant")) { args, ctx ->
                val name = args.name()
                val scratch = scratch(ctx, name)
                val generated = source.run(JsonObject(args - "name").toString(), scratch)
                if (generated.isError) return@tool generated
                val document = Json.parseToJsonElement(generated.json).jsonObject.getValue(GlyphAiTools.KEY_APPLY_THIS)
                val apply = buildJsonObject { put(GlyphAiTools.ARG_DESIGN, document) }
                val result = GlyphAiTools.run(GlyphAiTools.APPLY_DESIGN, apply.toString(), scratch)
                stage(name, source.name != GlyphAiTools.IMAGE_TO_GRID, result, null)
            })
        }
        add(tool(ANIMATE, "Sequence existing frames by name. Repeating a name holds it for another step. Stages only.",
            targets + properties("""
                "frames":{"type":"array","items":{"type":"string"}},
                "dif":{"type":"number","description":"Seconds per step, 0.05 to 3600."},
                "loop":{"type":"boolean"}
            """)) { args, _ ->
            val name = args.name()
            val frames = args.getValue("frames").jsonArray.map { it.jsonPrimitive.content }
            val dif = args.getValue("dif").jsonPrimitive.double
            require(frames.size in 1..240 && dif in 0.05..3600.0) { "Use 1..240 steps and 0.05..3600 seconds." }
            for (frame in frames) require(frame in draft.framedata) { "No frame named '$frame'." }
            val sequence = ToyAnimation(frames, dif, args.getValue("loop").jsonPrimitive.boolean)
            stageAnimation(name, draft.framedata, sequence)
        })
        add(tool(REMOVE, "Stage removal of a named frame or animation. Removing an animation keeps its frames.",
            targets + properties(""""kind":{"type":"string","enum":["frame","animation"]}""")) { args, _ ->
            val name = args.name()
            draft = when (args.getValue("kind").jsonPrimitive.content) {
                "frame" -> {
                    require(name in draft.framedata) { "No frame named '$name'." }
                    require(draft.animation.values.none { name in it.frames }) { "An animation still uses '$name'." }
                    draft.copy(framedata = draft.framedata - name)
                }
                "animation" -> {
                    require(name in draft.animation) { "No animation named '$name'." }
                    draft.copy(animation = draft.animation - name)
                }
                else -> error("Expected frame or animation.")
            }
            success { put("removed", name) }
        })
        val code = properties("""
            "code":{"type":["string","null"],"description":"Complete toy source replacing all hooks. Null keeps staged code."}
        """)
        add(tool(CHECK, "Stage source, parse and test the draft locally. Returns masked pictures before and after a simulated press. Does not change the editor.", code) { args, _ ->
            checkDraft(args, apply = false)
        })
        add(tool(APPLY, "Check and commit code and all staged artwork together. Call once after reviewing validate_toy.", code) { args, ctx ->
            require(ctx.toy == original) { "This turn already updated the toy." }
            checkDraft(args, apply = true)
        })
    }

    private fun checkDraft(args: JsonObject, apply: Boolean): GlyphToolResult {
        val source = args["code"]?.takeUnless { it is JsonNull }?.let {
            require(it is JsonPrimitive && it.isString) { "code must be source text or null." }
            it.content
        } ?: draft.code
        // Keep a failed candidate on the workbench. A later apply with null code must
        // recheck those edits rather than silently saving just the art and older logic.
        require(source.length <= 32_768) { "Source too long. The entire compact toy must fit in 5120 bytes." }
        draft = draft.copy(code = source)
        val checked = checks.check(draft)
        draft = checked.toy
        val changed = draft.copy(modified = original.modified) != original
        val commit = apply && changed
        return success {
            put("applied", commit)
            put("changed", changed)
            put("preview", checked.preview)
            if (checked.customKeys.isNotEmpty()) {
                putJsonArray("preview_uses_fallback_for") { checked.customKeys.forEach { add(it) } }
            }
        }.copy(toy = if (commit) draft else null)
    }

    private fun scratch(ctx: GlyphToolContext, name: String): GlyphToolContext {
        val blank = ToyDesignBridge.toDesign(Toy(), name)
        return ctx.copy(design = blank, openVariant = panel, selectedFrameIndex = 0)
    }

    private fun draw(args: JsonObject, ctx: GlyphToolContext): GlyphToolResult {
        val name = args.name()
        val animation = when (args.getValue("kind").jsonPrimitive.content) {
            "frame" -> false
            "animation" -> true
            else -> error("Expected frame or animation.")
        }
        val frames = args.getValue("frames").jsonArray
        require(frames.size in 1..240 && (animation || frames.size == 1)) { "Use one frame or 1..240 animation steps." }
        val request = buildJsonObject {
            put("mode", "insert")
            put("at", 0)
            putJsonArray("frames") {
                frames.forEachIndexed { index, item ->
                    val rows = item.jsonObject.getValue("rows").jsonArray
                    require(rows.size == GRID) { "Frame $index needs 13 rows, got ${rows.size}." }
                    val cells = rows.mapIndexed { y, row ->
                        val text = row.jsonPrimitive.content
                        require(text.length == GRID && text.all { it in ".+#012" }) {
                            "Frame $index row $y needs 13 characters from . + #, got '$text'."
                        }
                        text.replace('.', '0').replace('+', '1').replace('#', '2')
                    }.joinToString("")
                    val ms = item.jsonObject["durationMs"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.int ?: 120
                    require(ms in 50..60_000) { "Duration must be 50..60000 ms." }
                    add(buildJsonObject { put("durationMs", ms); put("cells", cells) })
                }
            }
        }
        val scratch = scratch(ctx, name)
        val empty = scratch.design.copy(variants = mapOf(panel.codename to DesignVariant(emptyList())))
        val result = GlyphAiTools.run(GlyphAiTools.SET_FRAMES, request.toString(), scratch.copy(design = empty))
        return stage(name, animation, result, args["loop"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.boolean)
    }

    private fun stage(name: String, animation: Boolean, result: GlyphToolResult, loop: Boolean?): GlyphToolResult {
        if (result.isError) return result
        val design = requireNotNull(result.design)
        if (!animation) {
            val frame = requireNotNull(ToyDesignBridge.framesFromDesign(draft, name, design)?.get(name))
            require(name in draft.framedata || draft.framedata.size < ToyJson.MAX_FRAMES) { "Too many frames." }
            draft = draft.copy(framedata = draft.framedata + (name to frame))
            return success { put("frame", name); put("picture", checks.picture(frame.toBuffer())) }
        }
        // Keep existing names and timing when possible. An animation edit must never silently
        // change a frame another animation or show_frame still displays.
        val back = ToyDesignBridge.fromDesign(draft, name, design)
        if (back is ToyDesignBridge.Back.Rejected) error(back.reason)
        back as ToyDesignBridge.Back.Ok
        val frames = draft.framedata.toMutableMap()
        val rename = mutableMapOf<String, String>()
        for ((key, frame) in back.frames) {
            val shared = draft.animation.any { (other, seq) -> other != name && key in seq.frames } ||
                "\"$key\"" in draft.code
            var target = key
            if (shared && frames[key] != frame) {
                var i = 1
                do { target = "${name}_${i++}" } while (target in frames || target in back.frames)
                rename[key] = target
            }
            require(ToyJson.isValidName(target)) { "Shorten the animation name to leave space for frame numbers." }
            frames[target] = frame
        }
        val sequence = back.animation.copy(
            frames = back.animation.frames.map { rename[it] ?: it },
            loop = loop ?: draft.animation[name]?.loop ?: design.loop,
        )
        return stageAnimation(name, frames, sequence)
    }

    private fun stageAnimation(name: String, frames: Map<String, ToyFrame>, sequence: ToyAnimation): GlyphToolResult {
        require(frames.size <= ToyJson.MAX_FRAMES) { "Too many frames. Remove unused frames first." }
        val animations = draft.animation + (name to sequence)
        require(animations.size <= ToyJson.MAX_ANIMATIONS) { "Too many animations." }
        draft = draft.copy(framedata = frames, animation = animations)
        return success {
            put("animation", name)
            put("dif", sequence.dif)
            put("loop", sequence.loop)
            putJsonArray("steps") { sequence.frames.forEach { add(it) } }
            putJsonObject("pictures") {
                for (id in sequence.frames.distinct().take(8)) put(id, checks.picture(frames.getValue(id).toBuffer()))
            }
        }
    }

    private fun success(body: JsonObjectBuilder.() -> Unit) = GlyphToolResult(buildJsonObject {
        put("ok", true)
        put("bytes_left", ToyBudget.MAX_BYTES - ToyBudget.measure(draft).bytes)
        body()
    }.toString())

    private fun JsonObject.name(): String = getValue("name").jsonPrimitive.let {
        require(it.isString) { "The name must be text." }
        it.content
    }.also {
        require(ToyJson.isValidName(it)) { "Use 1..32 letters, digits, _ or - for the name." }
    }

    companion object {
        const val READ = "get_current_toy"
        const val ANDROID = "list_android_reads"
        const val SELECT = "select_reading"
        private const val MAX_MEMBERS = 24
        const val CHECK = "validate_toy"
        const val APPLY = "apply_toy"
        const val ANIMATE = "set_toy_animation"
        const val REMOVE = "remove_artwork"

        private fun properties(fields: String) = Json.parseToJsonElement("{$fields}").jsonObject
        private val targets = properties(""""name":{"type":"string","description":"Name in this toy, e.g. blink."}""")

        private fun tool(
            name: String,
            description: String,
            fields: Map<String, JsonElement> = emptyMap(),
            run: (JsonObject, GlyphToolContext) -> GlyphToolResult,
        ): GlyphTool {
            val spec = buildJsonObject {
                put("type", "function")
                put("name", name)
                put("description", description)
                putJsonObject("parameters") {
                    put("type", "object")
                    put("properties", JsonObject(fields))
                    putJsonArray("required") { fields.keys.forEach { add(it) } }
                    put("additionalProperties", false)
                }
                put("strict", true)
            }
            return GlyphTool(name, spec.toString()) { arguments, context ->
                try {
                    run(Json.parseToJsonElement(arguments).jsonObject, context)
                } catch (e: Exception) {
                    GlyphToolResult(buildJsonObject {
                        put("ok", false)
                        put("error", e.message ?: "Check the arguments to $name.")
                    }.toString(), isError = true)
                }
            }
        }
    }
}
