package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ToyStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun store() = ToyStore(File(tmp.root, "toys"))
    private val toy = Toy(author = "me", modified = 100, framedata = mapOf("a" to ToyFrame(listOf(1, 2), 40)), code = "def on_start():\n show_frame(\"a\")")

    @Test fun saveLoadListDelete() {
        val s = store()
        val id = ToyStore.newId()
        assertTrue(s.save(id, "  Hello  ", toy))
        val e = s.load(id)!!
        assertEquals(toy, e.toy); assertEquals("Hello", e.name)
        assertEquals(listOf(id), s.list().map { it.id })
        assertTrue(s.delete(id)); assertNull(s.load(id)); assertTrue(s.list().isEmpty())
    }

    @Test fun listIsNewestFirstAndSurvivesJunk() {
        val s = store()
        val a = ToyStore.newId(); val b = ToyStore.newId(); val c = ToyStore.newId()
        s.save(a, "old", toy.copy(modified = 1)); s.save(b, "new", toy.copy(modified = 9)); s.save(c, "mid", toy.copy(modified = 5))
        File(tmp.root, "toys/${ToyStore.newId()}.json").writeText("not json")
        File(tmp.root, "toys/notes.json").writeText("{}")
        File(tmp.root, "toys/${ToyStore.newId()}.json.tmp").writeText("half")
        assertEquals(listOf("new", "mid", "old"), s.list().map { it.name })
    }

    @Test fun refusesUnsafeIdsAndOversizedToys() {
        val s = store()
        for (bad in listOf("", "../evil", "a/b", "A".repeat(32), "0".repeat(31), "0".repeat(33), "..")) {
            assertFalse(bad, s.save(bad, "x", toy)); assertNull(s.load(bad)); assertFalse(s.delete(bad))
        }
        assertFalse(s.save(ToyStore.newId(), "big", toy.copy(author = "a".repeat(64), code = "def on_start():\n s=\"" + "x".repeat(6000) + "\"")))
        assertFalse(File(tmp.root, "evil").exists())
    }

    @Test fun overwriteReplacesAndMissingNameIsBlank() {
        val s = store(); val id = ToyStore.newId()
        s.save(id, "one", toy); s.save(id, "two", toy.copy(author = "you"))
        assertEquals("two", s.load(id)!!.name); assertEquals("you", s.load(id)!!.toy.author)
        File(tmp.root, "toys/$id.name").delete()
        assertEquals("", s.load(id)!!.name)
        assertEquals(1, File(tmp.root, "toys").listFiles()!!.count { it.name.endsWith(".json") })
        assertTrue(File(tmp.root, "toys").listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun longNamesAreTrimmedToTheLimit() {
        val s = store(); val id = ToyStore.newId()
        s.save(id, "n".repeat(500), toy)
        assertEquals(ToyStore.MAX_NAME, s.load(id)!!.name.length)
    }
}
