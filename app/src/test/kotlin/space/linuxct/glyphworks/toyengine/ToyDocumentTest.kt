package space.linuxct.glyphworks.toyengine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ToyDocumentTest {
    @Test fun `an exported builder file exposes the title and a playable native payload`() {
        val toy = Toy(
            author = "Mélodie", modified = 1793717220,
            framedata = mapOf("dot" to ToyFrame(listOf(42, 84), 75, mapOf(84 to 15)), "off" to ToyFrame()),
            animation = mapOf("blink" to ToyAnimation(listOf("dot", "off", "dot"), 0.125, false)),
            code = "def on_press():\n play_anim(\"blink\")\ndef on_tick():\n x=tilt_x()",
        )
        val entry = ToyStore.Entry("12345678123456781234567812345678", "Lune / \"🌙\"", toy)
        val root = Json.parseToJsonElement(ToyDocument.encode(entry)).jsonObject

        assertEquals(JsonPrimitive("glyph.toy"), root["format"])
        assertEquals(JsonPrimitive(1), root["formatVersion"])
        assertEquals(JsonPrimitive(entry.id), root["id"])
        assertEquals(JsonPrimitive(entry.name), root["name"])
        assertEquals(ToyJson.Result.Ok(toy), ToyJson.decode(root.getValue("toy").toString()))
    }
}
