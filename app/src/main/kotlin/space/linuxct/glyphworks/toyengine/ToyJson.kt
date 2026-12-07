package space.linuxct.glyphworks.toyengine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The compact internal toy format (`v: 1`). One canonical spelling per toy: fixed key order,
 * sorted ids, defaults left out. Equal toys always produce equal bytes, so the byte count the
 * 5 KB cap measures is the same number the gallery will see.
 *
 * `{"v":1,"author":"…","modified":1793717220,"framedata":{"dino":{"pixels":[…],
 * "brightness":{"default":50,"30":[43]}}},"animation":{"run":{"frames":["dino","dino2"],
 * "dif":0.3,"loop":false}},"code":"…"}`
 *
 * Left out when equal to the default: `default` at 100, `loop` at true, `brightness` when empty,
 * and empty `framedata`, `animation` and `code`.
 */
object ToyJson {
    const val VERSION = 1
    const val MAX_NAME = 32
    const val MAX_AUTHOR = 64
    const val MAX_FRAMES = 64
    const val MAX_ANIMATIONS = 32
    private val NAME = Regex("[A-Za-z0-9_-]{1,$MAX_NAME}")

    sealed interface Result {
        data class Ok(val toy: Toy) : Result
        data class Invalid(val reason: String) : Result
    }

    fun isValidName(s: String) = NAME.matches(s)

    fun encode(toy: Toy): String = canonical(toy).toString()

    fun utf8Size(toy: Toy): Int = encode(toy).toByteArray(Charsets.UTF_8).size

    internal fun canonical(toy: Toy): JsonObject = buildJsonObject {
        put("v", VERSION)
        put("author", toy.author)
        put("modified", toy.modified)
        if (toy.framedata.isNotEmpty()) put("framedata", buildJsonObject {
            for ((name, f) in toy.framedata) put(name, frame(f))
        })
        if (toy.animation.isNotEmpty()) put("animation", buildJsonObject {
            for ((name, a) in toy.animation) put(name, buildJsonObject {
                put("frames", buildJsonArray { a.frames.forEach { add(JsonPrimitive(it)) } })
                put("dif", a.dif)
                if (!a.loop) put("loop", false)
            })
        })
        if (toy.code.isNotEmpty()) put("code", toy.code)
    }

    private fun frame(f: ToyFrame): JsonObject = buildJsonObject {
        val ids = f.pixels.toSortedSet()
        put("pixels", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
        // an override equal to the default, or on a cell that is not lit, says nothing
        val groups = f.overrides.filter { (id, b) -> id in ids && b != f.defaultBrightness }
            .entries.groupBy({ it.value }, { it.key }).toSortedMap()
        if (f.defaultBrightness != 100 || groups.isNotEmpty()) put("brightness", buildJsonObject {
            if (f.defaultBrightness != 100) put("default", f.defaultBrightness)
            for ((b, list) in groups) put(b.toString(), buildJsonArray { list.sorted().forEach { add(JsonPrimitive(it)) } })
        })
    }

    /** Untrusted input: never throws, and returns a sentence for the first problem found. */
    fun decode(text: String): Result {
        if (text.toByteArray(Charsets.UTF_8).size > ToyBudget.MAX_BYTES) return Result.Invalid("This toy is larger than 5 KB.")
        val root = try { Json.parseToJsonElement(text) } catch (_: Exception) { return Result.Invalid("This is not valid JSON.") }
        if (root !is JsonObject) return Result.Invalid("This is not a toy.")
        return readChecked(root)
    }

    /** A nested payload has no stand-alone input stream; apply the same compact UTF-8 limit. */
    internal fun decodePayload(root: JsonObject): Result {
        if (root.toString().toByteArray(Charsets.UTF_8).size > ToyBudget.MAX_BYTES) {
            return Result.Invalid("This toy is larger than 5 KB.")
        }
        return readChecked(root)
    }

    private fun readChecked(root: JsonObject): Result = try {
        Result.Ok(read(root))
    } catch (e: Bad) {
        Result.Invalid(e.message ?: "This toy is not valid.")
    }

    private class Bad(m: String) : Exception(m)

    private fun obj(e: JsonElement?, what: String): JsonObject = e as? JsonObject ?: throw Bad("$what must be an object.")
    private fun arr(e: JsonElement?, what: String): JsonArray = e as? JsonArray ?: throw Bad("$what must be a list.")
    private fun prim(e: JsonElement?, what: String): JsonPrimitive = (e as? JsonPrimitive)?.takeIf { it !is JsonNull } ?: throw Bad("$what is missing or wrong.")
    private fun int(e: JsonElement?, what: String): Int = prim(e, what).takeIf { !it.isString }?.intOrNull ?: throw Bad("$what must be a whole number.")

    private fun read(o: JsonObject): Toy {
        val v = int(o["v"], "v")
        if (v > VERSION) throw Bad("This toy was made with a newer version of the app.")
        if (v != VERSION) throw Bad("This toy has an unreadable version.")
        val author = o["author"]?.let { prim(it, "author").takeIf { p -> p.isString }?.content ?: throw Bad("author must be text.") } ?: ""
        if (author.length > MAX_AUTHOR) throw Bad("The author name is too long.")
        val modified = o["modified"]?.let { prim(it, "modified").takeIf { p -> !p.isString }?.longOrNull?.takeIf { l -> l >= 0 } ?: throw Bad("modified must be a timestamp.") } ?: 0L

        val frames = LinkedHashMap<String, ToyFrame>()
        o["framedata"]?.let { fd ->
            val m = obj(fd, "framedata")
            if (m.size > MAX_FRAMES) throw Bad("Too many frames.")
            for ((name, f) in m) {
                if (!isValidName(name)) throw Bad("Frame name '$name' is not allowed.")
                frames[name] = readFrame(name, obj(f, "frame '$name'"))
            }
        }
        val anims = LinkedHashMap<String, ToyAnimation>()
        o["animation"]?.let { an ->
            val m = obj(an, "animation")
            if (m.size > MAX_ANIMATIONS) throw Bad("Too many animations.")
            for ((name, a) in m) {
                if (!isValidName(name)) throw Bad("Animation name '$name' is not allowed.")
                val ao = obj(a, "animation '$name'")
                val list = arr(ao["frames"], "animation '$name' frames").map {
                    val p = prim(it, "an animation frame")
                    if (!p.isString) throw Bad("Animation '$name' lists a frame that is not a name.")
                    p.content.also { f -> if (f !in frames) throw Bad("Animation '$name' uses a frame that does not exist.") }
                }
                if (list.size > 240) throw Bad("Animation '$name' has too many steps.")
                val dif = prim(ao["dif"], "animation '$name' dif").takeIf { !it.isString }?.doubleOrNull
                if (dif == null || dif.isNaN() || dif <= 0 || dif > 3600) throw Bad("Animation '$name' has a bad step delay.")
                val loop = ao["loop"]?.let { prim(it, "loop").takeIf { p -> !p.isString }?.booleanOrNull ?: throw Bad("loop must be true or false.") } ?: true
                anims[name] = ToyAnimation(list, dif, loop)
            }
        }
        val code = o["code"]?.let { prim(it, "code").takeIf { p -> p.isString }?.content ?: throw Bad("code must be text.") } ?: ""
        if (code.isNotEmpty()) try { ToyCode.parse(code) } catch (e: ToyParseException) { throw Bad("The code does not parse (${e.message}).") }
        return Toy(VERSION, author, modified, frames, anims, code)
    }

    private fun readFrame(name: String, f: JsonObject): ToyFrame {
        val pixels = arr(f["pixels"], "frame '$name' pixels").map { int(it, "a pixel in '$name'") }
        if (pixels.any { it !in 0 until CELLS }) throw Bad("Frame '$name' has a pixel outside the 13×13 grid.")
        if (pixels.toSet().size != pixels.size) throw Bad("Frame '$name' repeats a pixel.")
        var default = 100
        val overrides = HashMap<Int, Int>()
        f["brightness"]?.let { bo ->
            for ((k, v) in obj(bo, "brightness of '$name'")) {
                if (k == "default") {
                    default = int(v, "default brightness")
                    if (default !in 0..100) throw Bad("Brightness must be 0 to 100.")
                } else {
                    val b = k.toIntOrNull()?.takeIf { it in 0..100 && it.toString() == k } ?: throw Bad("Brightness '$k' in '$name' is not 0 to 100.")
                    for (id in arr(v, "brightness $k of '$name'")) {
                        val i = int(id, "a pixel in '$name'")
                        if (i !in 0 until CELLS) throw Bad("Frame '$name' has a pixel outside the 13×13 grid.")
                        if (i in overrides) throw Bad("Frame '$name' sets a pixel's brightness twice.")
                        overrides[i] = b
                    }
                }
            }
        }
        val lit = pixels.toSet()
        return ToyFrame(pixels.sorted(), default, overrides.filter { (id, b) -> id in lit && b != default })
    }
}
