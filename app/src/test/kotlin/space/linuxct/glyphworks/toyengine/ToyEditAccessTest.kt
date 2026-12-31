package space.linuxct.glyphworks.toyengine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.toyengine.editor.EditResult
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.toyengine.ui.EditorHolder

@OptIn(ExperimentalCoroutinesApi::class)
class ToyEditAccessTest {
    private val prefs = FakePrefs()
    private val imported = "android.os.PowerManager.isPowerSaveMode"
    private val volume = "android.media.AudioManager.getStreamVolume(3)"
    private val remote = "https://example.org/stocks"
    private val original = Toy(code = "def on_tick():\n saver=system_read(\"$imported\",False)")
    private val mixed = original.copy(code = original.code + "\n level=system_read(\"$volume\",-1)\n price=web_json(\"$remote\",\"stock.last\",-1)")
    private fun editor(start: Toy) = EditorHolder(ToyEditorState(start)).apply {
        onUserEdit = { before, after -> ToyAccess.recordEdit(prefs, "mine", before, after) }
    }

    @Test fun `downloaded queries are not trusted by edits to art, names, fallback or history`() {
        val editor = editor(original)
        val sources = ToyRequests.from(original)
        assertFalse(ToyAccess.allowed(prefs, "mine", sources))
        editor.run { editor.state.setAuthor("Mira") }
        editor.run { editor.state.setFrame("dot", ToyFrame(listOf(cellId(6, 6)))) }
        editor.runQuiet(userEdit = true) { editor.state.setCode(original.code.replace("False", "True")) }
        editor.runQuiet(userEdit = true) { editor.state.setCode("def on_tick():\n saver=0") }
        editor.undo()
        assertFalse(ToyAccess.allowed(prefs, "mine", sources))
        editor.redo()
        editor.runQuiet(userEdit = false) { editor.state.setCode(mixed.code) }
        assertNull(ToyAccess.permitted(prefs, "mine", ToyRequests.from(mixed)))
        assertTrue(editor.runQuiet(userEdit = true) { editor.state.setCode("broken(") } is EditResult.Rejected)
        assertNull(ToyAccess.permitted(prefs, "mine", ToyRequests.from(mixed)))
    }

    @Test fun `only the new getter runs in a mixed toy in preview and on the matrix`() = runTest {
        val editor = editor(original)
        editor.runQuiet(userEdit = true) { editor.state.setCode(mixed.code) }
        val sources = ToyRequests.from(mixed)
        assertFalse(ToyAccess.allowed(prefs, "mine", sources))
        assertNull(ToyAccess.permitted(prefs, "copy", sources))
        val resolved = mutableListOf<String>()
        var web = 0
        val provider = LiveToyData(prefs, { key ->
            resolved.add(key)
            return@LiveToyData { 9L }
        }, { _, _ -> web++; mapOf("stock.last" to 13L) }, { testScheduler.currentTime }, StandardTestDispatcher(testScheduler))
        provider.open("mine", sources).use { matrix ->
            requireNotNull(provider.openPreview("mine", sources)).use { preview ->
                runCurrent()
                for (data in listOf(preview, matrix)) {
                    assertEquals(9L, data.read(volume))
                    assertNull(data.read(imported))
                    assertNull(data.json(remote, "stock.last"))
                }
                assertEquals(listOf(volume, volume), resolved)
                assertEquals(0, web)
                ToyAccess.revoke(prefs, "mine")
                assertNull(preview.read(volume))
                assertNull(matrix.read(volume))
            }
        }
        editor.runQuiet(userEdit = true) { editor.state.setCode(mixed.code.replace("-1", "0")) }
        assertNull(provider.openPreview("mine", sources))
    }

    @Test fun `user changes can keep an approved site but cannot approve a different site or field`() {
        val editor = editor(original)
        val sources = ToyRequests.from(mixed)
        editor.runQuiet(userEdit = true) { editor.state.setCode(mixed.code) }
        ToyAccess.allow(prefs, "mine", sources)
        val alarm = mixed.code.replace("Volume(3)", "Volume(4)")
        editor.runQuiet(userEdit = true) { editor.state.setCode(alarm) }
        assertTrue(ToyAccess.allowed(prefs, "mine", ToyRequests.from(editor.state.toy)))
        for (next in listOf(alarm.replace("stock.last", "stock.open"), alarm.replace("stocks", "other"))) {
            editor.runQuiet(userEdit = true) { editor.state.setCode(next) }
            val updated = ToyRequests.from(editor.state.toy)
            assertFalse(ToyAccess.allowed(prefs, "mine", updated))
            assertTrue(ToyAccess.permitted(prefs, "mine", updated)!!.feeds.isEmpty())
        }
        assertTrue(prefs.map.values.none { remote in it.toString() || "android." in it.toString() })
    }

    @Test fun `enabling a downloaded block cannot grant its existing queries even with other sources approved`() {
        val toy = original.copy(code = original.code + "\n #if True:\n  #v=system_read(\"$volume\",0)")
        val editor = editor(toy)
        ToyAccess.allow(prefs, "mine", ToyRequests.from(toy))
        editor.run { editor.state.setDisabled(2, false) }
        val both = ToyRequests.from(editor.state.toy)
        assertEquals(setOf(imported, volume), both.keys)
        assertFalse(ToyAccess.allowed(prefs, "mine", both))
        editor.run { editor.state.setDisabled(2, true) }
        assertTrue(ToyAccess.allowed(prefs, "mine", ToyRequests.from(editor.state.toy)))
        editor.run { editor.state.setDisabled(2, false) }
        assertFalse(ToyAccess.allowed(prefs, "mine", both))
    }

    @Test fun `disabling and enabling never promotes unapproved reads or forgets a local edit`() {
        val editor = editor(original)
        editor.run { editor.state.setDisabled(1, true) }
        editor.run { editor.state.setDisabled(1, false) }
        assertFalse(ToyAccess.allowed(prefs, "mine", ToyRequests.from(original)))
        editor.run { editor.state.setCode(original.code + "\n #v=system_read(\"$volume\",0)") }
        editor.run { editor.state.setDisabled(2, false) }
        val both = ToyRequests.from(editor.state.toy)
        assertEquals(setOf(volume), ToyAccess.permitted(prefs, "mine", both)?.keys)
    }

    @Test fun `undo and redo of a direct reading preserve it until explicit revocation`() {
        val editor = editor(Toy())
        val sources = ToyRequests.from(original)
        editor.run { editor.state.setCode(original.code) }
        assertTrue(ToyAccess.allowed(prefs, "mine", sources))
        editor.undo()
        editor.redo()
        assertTrue(ToyAccess.allowed(prefs, "mine", sources))
        ToyAccess.revoke(prefs, "mine")
        editor.undo()
        editor.redo()
        assertFalse(ToyAccess.allowed(prefs, "mine", sources))
    }
}
