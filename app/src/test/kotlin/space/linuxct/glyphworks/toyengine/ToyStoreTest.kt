package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ToyStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun store() = ToyStore(File(tmp.root, "toys"))
    private val toy = Toy(author = "me", modified = 100, framedata = mapOf("a" to ToyFrame(listOf(1, 2), 40)), code = "def on_start():\n show_frame(\"a\")")

    @Test fun libraryObserversSeeOnlyCommittedChangesAndCanUnsubscribe() {
        val store = store()
        val id = ToyStore.newId()
        val observed = mutableListOf<String?>()
        val listener: () -> Unit = { observed += store.load(id)?.name }
        store.addChangeListener(listener)
        assertTrue(store.save(id, "Lamp", toy))
        assertFalse(store.save(id, "Too big", toy.copy(author = "x".repeat(ToyBudget.MAX_BYTES + 1))))
        assertTrue(store.save(id, "Renamed", toy))
        assertTrue(store.delete(id))
        assertFalse(store.delete(id))
        store.removeChangeListener(listener)
        assertTrue(store.save(id, "Later", toy))
        assertEquals(listOf("Lamp", "Renamed", null), observed)
    }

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

    @Test fun failedPayloadReplacementKeepsThePreviousToyAndTitle() {
        val store = store()
        val id = ToyStore.newId()
        assertTrue(store.save(id, "Original", toy))
        val failing = ToyStore(store.directory) { from, to -> to.name != "$id.json" && from.renameTo(to) }
        assertFalse(failing.save(id, "Renamed", toy.copy(author = "new")))
        assertEquals(ToyStore.Entry(id, "Original", toy), store.load(id))
    }

    @Test fun failedDeletionLeavesTheTitleAlone() {
        val store = store()
        val id = ToyStore.newId()
        assertTrue(store.save(id, "Original", toy))
        val payload = File(store.directory, "$id.json")
        val moved = File(store.directory, "moved")
        assertTrue(payload.renameTo(moved))
        assertFalse(store.delete(id))
        assertTrue(moved.renameTo(payload))
        assertEquals(ToyStore.Entry(id, "Original", toy), store.load(id))
    }

    @Test fun titleFailureDoesNotPublishANewPayload() {
        val store = store()
        val id = ToyStore.newId()
        val failing = ToyStore(store.directory) { from, to ->
            !(from.name.endsWith(".tmp") && to.name.endsWith(".name")) && from.renameTo(to)
        }
        assertFalse(failing.save(id, "New", toy))
        assertNull(store.load(id))
        assertTrue(store.save(id, "Original", toy))
        assertFalse(failing.save(id, "Renamed", toy.copy(author = "new")))
        assertEquals(ToyStore.Entry(id, "Original", toy), store.load(id))
    }

    @Test fun restartedStoreKeepsTheTitleOnTheCommittedSideOfTheRename() {
        val store = store()
        val id = ToyStore.newId()
        assertTrue(store.save(id, "Old", toy))
        val dir = store.directory
        val title = File(dir, "$id.name")
        val backup = File(dir, "$id.name.bak")
        val staged = File(dir, "$id.json.tmp")
        val edited = toy.copy(author = "new")
        fun stageEdit() {
            staged.writeText(ToyJson.encode(edited))
            assertTrue(title.renameTo(backup))
            title.writeText("New")
        }
        stageEdit()
        assertEquals(ToyStore.Entry(id, "Old", toy), ToyStore(dir).load(id))
        stageEdit()
        assertTrue(staged.renameTo(File(dir, "$id.json")))
        assertEquals(ToyStore.Entry(id, "New", edited), ToyStore(dir).load(id))
    }

    @Test fun independentStoresSerializeAnOverlappingReadAndSave() {
        val store = store()
        val id = ToyStore.newId()
        assertTrue(store.save(id, "Original", toy))
        val replacing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = ToyStore(store.directory) { from, to ->
            if (to.name == "$id.json") {
                replacing.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
            }
            from.renameTo(to)
        }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val firstEdit = toy.copy(author = "first")
            val secondEdit = toy.copy(author = "second")
            val firstWrite = pool.submit<Boolean> { first.save(id, "First", firstEdit) }
            assertTrue(replacing.await(5, TimeUnit.SECONDS))
            val reading = CountDownLatch(1)
            val secondWrite = pool.submit<Boolean> {
                reading.countDown()
                assertEquals(ToyStore.Entry(id, "First", firstEdit), store.load(id))
                store.save(id, "Second", secondEdit)
            }
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            release.countDown()
            assertTrue(firstWrite.get(5, TimeUnit.SECONDS))
            assertTrue(secondWrite.get(5, TimeUnit.SECONDS))
            assertEquals(ToyStore.Entry(id, "Second", secondEdit), store.load(id))
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun closeFlushesTheLatestEditEvenWhenAutosaveWasAlreadyWriting() {
        val store = store()
        val id = ToyStore.newId()
        val old = ToyStore.Entry(id, "Before", toy)
        val latest = old.copy(name = "After", toy = toy.copy(author = "new"))
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val saves = PendingToySave { entry ->
            if (entry == old) {
                writing.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
            }
            store.save(entry.id, entry.name, entry.toy)
        }
        val pool = Executors.newSingleThreadExecutor()
        try {
            saves.update(old)
            val autosave = pool.submit<Boolean> { saves.flush() }
            assertTrue(writing.await(5, TimeUnit.SECONDS))
            saves.update(latest)
            release.countDown()
            assertTrue(saves.flush())
            assertTrue(autosave.get(5, TimeUnit.SECONDS))
            assertEquals(latest, store.load(id))
            assertTrue(store.delete(id))
            assertTrue(saves.flush()) // a delayed callback from the closed editor cannot resurrect it
            assertNull(store.load(id))
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun failedCloseCanRetryTheUnsavedEdit() {
        val store = store()
        val id = ToyStore.newId()
        val edit = ToyStore.Entry(id, "Latest", toy)
        var canSave = false
        val saves = PendingToySave { canSave && store.save(it.id, it.name, it.toy) }
        saves.update(edit)
        assertFalse(saves.flush())
        canSave = true
        assertTrue(saves.flush())
        assertEquals(edit, store.load(id))
    }
}
