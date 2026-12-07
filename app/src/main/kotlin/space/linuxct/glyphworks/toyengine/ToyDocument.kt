package space.linuxct.glyphworks.toyengine

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import space.linuxct.glyphworks.core.design.DesignCodec

/** Portable counterpart of glyph.design. The toy payload is the native program, not a rendering. */
internal object ToyDocument {
    const val FORMAT = "glyph.toy"
    private const val VERSION = 1

    fun encode(entry: ToyStore.Entry): String = buildJsonObject {
        put("format", FORMAT)
        put("formatVersion", VERSION)
        put("id", entry.id)
        put("name", entry.name)
        put("toy", ToyJson.canonical(entry.toy))
    }.toString()

    sealed interface Result {
        data class Ok(val name: String, val toy: Toy) : Result
        data class Invalid(val reason: String) : Result
    }

    fun decode(root: JsonObject): Result {
        if (root["format"] != JsonPrimitive(FORMAT)) return Result.Invalid("This is not a Glyph toy file.")
        val version = (root["formatVersion"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        if (version != VERSION) return Result.Invalid("This toy declares a format version this app cannot read.")
        if (!DesignCodec.isSafeId(root.text("id").orEmpty())) return Result.Invalid("This toy has an unusable id.")
        val name = root.text("name") ?: return Result.Invalid("The toy name must be text.")
        if (name.length > ToyStore.MAX_NAME || name != name.trim()) return Result.Invalid("This toy's name is not valid.")
        val payload = root["toy"] as? JsonObject ?: return Result.Invalid("This file has no toy payload.")
        return decodePayload(name, payload)
    }

    // Raw gallery/storage files predate the envelope. They have no title. Only claim this exact
    // shape: a damaged design must not become an empty toy just because it contains a v field.
    private val rawFields = setOf("v", "author", "modified", "framedata", "animation", "code")
    fun isRawPayload(root: JsonObject) = "v" in root && root.keys.all { it in rawFields }

    fun decodeRaw(root: JsonObject): Result = decodePayload("", root)

    private fun decodePayload(name: String, payload: JsonObject): Result = when (val r = ToyJson.decodePayload(payload)) {
        is ToyJson.Result.Ok -> Result.Ok(name, r.toy)
        is ToyJson.Result.Invalid -> Result.Invalid(r.reason)
    }

    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
}
