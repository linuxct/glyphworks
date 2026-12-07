package space.linuxct.glyphworks.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.matrix.PanelMask
import space.linuxct.glyphworks.toyengine.*
import java.io.InputStream

class LibraryImportTest {
    @get:Rule val folder = TemporaryFolder()
    private val toys by lazy { ToyStore(folder.newFolder("toys")) }
    private val designs by lazy { DesignStore(folder.newFolder("designs")) }
    private val sourceId = "a".repeat(32)
    private val source = ToyStore.Entry(sourceId, "Étoile \"★\"", Toy(
        author = "Origin", modified = 1729292929,
        framedata = mapOf("a" to ToyFrame(listOf(1, 2), 80, mapOf(2 to 25)), "b" to ToyFrame()),
        animation = mapOf("flicker" to ToyAnimation(listOf("a", "b", "a"), 0.375, false)),
        code = "def on_press():\n play_anim(\"flicker\")",
    ))

    private fun load(input: InputStream) = importLibraryDocument(input, 13, designs, toys, "Disk write failed")
    private fun load(text: String): ImportOutcome = text.byteInputStream().use { load(it) }

    @Test fun `repeated imports make independent copies without replacing the same-id original`() {
        val original = source.copy(name = "Keep me", toy = Toy(author = "Local"))
        assertTrue(toys.save(original.id, original.name, original.toy))
        val document = ToyDocument.encode(source)
        repeat(2) { assertEquals(ImportOutcome.Ok(source.name), load(document)) }
        assertEquals(original, toys.load(sourceId))
        val imported = toys.list().filterNot { it.id == sourceId }
        assertEquals(2, imported.size)
        assertNotEquals(imported[0].id, imported[1].id)
        imported.forEach { assertEquals(source.copy(id = it.id), it) }
        assertTrue(designs.list().isEmpty())
    }

    @Test fun `an envelope fits a full 5 KB payload without charging the title against the budget`() {
        val base = source.toy
        val full = base.copy(code = base.code + " ".repeat(ToyBudget.MAX_BYTES - ToyJson.utf8Size(base)))
        val file = ToyDocument.encode(source.copy(toy = full))
        assertEquals(ImportOutcome.Ok(source.name), load(file))
        assertEquals(full, toys.list().single().toy)
    }

    @Test fun `old unwrapped files keep the program and are not given a made-up title`() {
        assertEquals(ImportOutcome.Ok(""), load(ToyJson.encode(source.toy)))
        val imported = toys.list().single()
        assertEquals(source.toy, imported.toy)
        assertEquals("", imported.name)
    }

    @Test fun `native and third party animations are still installed as designs`() {
        val panel = PokemonCodename.BELLSPROUT
        val native = Design(
            id = sourceId, name = "Animation", author = "Artist", createdAt = "2026-01-01T00:00:00Z",
            modifiedAt = "2026-02-01T00:00:00Z", variants = mapOf(panel.codename to DesignVariant(
                listOf(DesignFrame(cells = DesignFrames.blank(panel)))
            )),
        )
        assertEquals(ImportOutcome.Ok(native.name), load(DesignCodec.encode(native)))
        val stored = designs.list().single()
        assertNotEquals(native.id, stored.id)
        assertEquals(native.copy(id = stored.id, modifiedAt = stored.modifiedAt), stored)

        val leds = List(PanelMask.count(13)) { "127" }.joinToString(",")
        assertEquals(ImportOutcome.Ok(""), load("""{"meta":{"author":"Third party"},"frames":[{"p":[$leds],"d":150}]}"""))
        assertEquals(setOf("Artist", "Third party"), designs.list().map { it.author }.toSet())
        assertTrue(toys.list().isEmpty())
    }

    @Test fun `malformed envelopes programs and ambiguous documents write nothing`() {
        fun envelope(payload: String, version: String = "1", id: String = "safe", name: String = "T") =
            """{"format":"glyph.toy","formatVersion":$version,"id":"$id","name":"$name","toy":$payload}"""
        val empty = """{"v":1}"""
        listOf(
            envelope(empty, version = "2"), envelope(empty, version = "\"1\""),
            envelope(empty, id = "../escape"), envelope(empty, name = "x".repeat(49)),
            envelope("[]"), envelope("""{"v":2}"""), envelope("""{"v":1,"code":"bad ("}"""),
            envelope("""{"v":1,"animation":{"a":{"frames":["missing"],"dif":0.1}}}"""),
            envelope("""{"v":1,"extra":"${"é".repeat(3000)}"}"""),
            """{"format":"glyph.design","v":1,"code":"","toy":$empty}""",
            """{"v":1,"frames":[]}""", """{"v":1,"variants":{}}""", "{}", "not json",
            """{"format":"glyph.toy","extra":${"[".repeat(2000)}0${"]".repeat(2000)}}""",
        ).forEach { assertTrue(it.take(80), load(it) is ImportOutcome.Failed) }
        // Invalid UTF-8 must not silently change a name into a replacement character.
        val broken = envelope(empty, name = "Q").toByteArray()
        broken[broken.indexOf('Q'.code.toByte())] = 0xff.toByte()
        assertTrue(load(broken.inputStream()) is ImportOutcome.Failed)
        assertTrue(toys.list().isEmpty())
        assertTrue(designs.list().isEmpty())
    }

    @Test fun `an unlimited provider stream stops at the common file cap`() {
        val input = object : InputStream() {
            var consumed = 0
            override fun read(): Int = error("Expected a bulk read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                consumed += len
                check(consumed <= DesignCodec.MAX_BYTES + 1)
                b.fill(32, off, off + len)
                return len
            }
        }
        assertEquals(ImportOutcome.Failed(DesignCodec.REASON_TOO_LARGE), load(input))
        assertTrue(toys.list().isEmpty())
        assertTrue(designs.list().isEmpty())
    }
}
