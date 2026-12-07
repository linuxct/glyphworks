package space.linuxct.glyphworks.toyengine.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.activity.compose.setContent
import org.junit.After
import org.robolectric.Robolectric
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.*
import space.linuxct.glyphworks.ui.theme.LocalLucent
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.ui.LibraryCard
import space.linuxct.glyphworks.ui.PreviewClock
import space.linuxct.glyphworks.ui.libraryItems
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyEditorUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var activity: org.robolectric.android.controller.ActivityController<ComponentActivity>? = null

    @After fun tearDown() { activity?.pause()?.stop()?.destroy() }

    private fun host(content: @androidx.compose.runtime.Composable () -> Unit) {
        val a = Robolectric.buildActivity(ComponentActivity::class.java)
        a.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        a.setup()
        a.get().setContent(content = content)
        activity = a
    }

    private fun show(toy: Toy = Toy(), onChanged: (Toy) -> Unit = {}): EditorHolder {
        val holder = EditorHolder(ToyEditorState(toy) { 1_700_000_000L }, onChanged)
        host { androidx.compose.material3.MaterialTheme { ToyEditorScreen(holder, "Test toy", onClose = {}, onExport = {}) } }
        return holder
    }

    /** Scrolls the node into view when something scrolls it, then taps. */
    private fun tap(tag: String) {
        val n = compose.onNodeWithTag(tag)
        try { n.performScrollTo() } catch (_: AssertionError) { /* not inside a scroller */ }
        n.performClick()
    }
    private fun tapAdd(hook: String, chip: String) { tap("add-$hook"); tap("chip-$chip") }

    @Test fun showsTheThreeHooksAndAnAddSlotForEach() {
        show()
        for (h in listOf("START", "PRESS", "TICK")) compose.onNodeWithTag("hook-$h").assertIsDisplayed()
        for (h in listOf("START", "PRESS", "TICK")) compose.onNodeWithTag("add-$h").assertIsDisplayed()
        compose.onNodeWithText("On Start").assertIsDisplayed()
        compose.onNodeWithText("On Button Press").assertIsDisplayed()
        compose.onNodeWithText("On Tick").assertIsDisplayed()
    }

    @Test fun addingAStepByTappingWritesCodeAndShowsItsEditor() {
        val h = show()
        tapAdd("START", "SET_VAR")
        assertEquals("def on_start():\n x=0", h.state.code)
        compose.onNodeWithTag("node-1").assertIsDisplayed()
        assertEquals(Selection.Edit(1), h.selection)
        compose.onAllNodesWithText("Set Var").assertCountEquals(2)   // the row in the tree and the drawer's heading
    }

    @Test fun addActionChipsExplainWhyTheyCannotBeUsedYet() {
        show()
        tap("add-START"); tap("chip-MOVE_POLY")
        compose.onNodeWithText("Create a polygon first.").assertIsDisplayed()
        tap("chip-SHOW_FRAME")
        compose.onNodeWithText("Add a frame first.").assertIsDisplayed()
    }

    @Test fun whileLoopAsyncShowsTheAmberWarningAndHoldHidesIt() {
        val h = show()
        tapAdd("TICK", "WHILE")
        compose.onNodeWithTag("async-warning").assertDoesNotExist()
        tap("mode-ASYNC")
        compose.onNodeWithTag("async-warning").assertIsDisplayed()   // visible without scrolling
        assertTrue(h.state.code.contains("every_bg("))
        tap("mode-HOLD")
        compose.onNodeWithTag("async-warning").assertDoesNotExist()
        assertTrue(h.state.code.contains("every("))
    }

    @Test fun polyBuilderAddsPointsAndTheyShowUpInTheTree() {
        val h = show()
        tapAdd("START", "CREATE_POLY")
        tap("add-point")
        val call = ((h.state.tree.start[0] as TSet).value as Call)
        assertEquals(2, call.args.size)
        assertTrue(h.state.code.contains("poly((6,6),(6,6))"))
        compose.onNodeWithText("p · 2 pts", substring = true).assertIsDisplayed()
    }

    @Test fun numbersAreTheOnlyTypedInput() {
        val h = show(Toy(code = "def on_start():\n x=5"))
        tap("node-1")
        compose.onNode(hasText("5")).performTextClearance()
        compose.onNodeWithText("Enter a number").assertIsDisplayed()
        assertTrue("an invalid number is never committed", h.state.code.contains("x=5"))
    }

    @Test fun codeViewShowsTheStoredCode() {
        show(Toy(code = "def on_start():\n x=5"))
        tap("view-code")
        compose.onNodeWithTag("code-text").assertIsDisplayed()
        compose.onNode(hasTestTag("code-text") and hasText("def on_start():\n  x=5")).assertExists()
        tap("view-blocks")
        compose.onNodeWithTag("hook-START").assertIsDisplayed()
    }

    @Test fun budgetBadgeFollowsEdits() {
        val h = show()
        val before = h.state.reading.label
        compose.waitUntil(2000) { compose.onAllNodes(hasText(before)).fetchSemanticsNodes().isNotEmpty() }
        tapAdd("START", "SET_VAR")
        val after = h.state.reading
        assertTrue(after.bytes > 0)
        compose.mainClock.advanceTimeBy(600)
        compose.waitUntil(3000) { compose.onAllNodes(hasText(after.label)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun reachingTheCapShowsTheAlertAndKeepsTheToy() {
        // fill the toy to the brim with the same API the UI uses
        val s = ToyEditorState(Toy())
        var i = 0
        while (s.insert(Slot.Root(Hook.START), TSet(s.newId(), Name("variable_name_${i++}"), Bin("+", IntLit(123456), IntLit(654321)))) == EditResult.Applied) { }
        val full = s.toy
        val h = EditorHolder(s)
        host { androidx.compose.material3.MaterialTheme { ToyEditorScreen(h, "Full", onClose = {}, onExport = {}) } }
        val blocked = h.run { s.insert(Slot.Root(Hook.START), TSet(s.newId(), Name("variable_name_$i"), Bin("+", IntLit(123456), IntLit(654321)))) }
        compose.waitForIdle()
        assertTrue(blocked is EditResult.Blocked)
        compose.onNodeWithText("5.0 KB limit reached").assertIsDisplayed()
        compose.onNodeWithTag("alert-message").assertIsDisplayed()
        assertEquals(full, s.toy)
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("5.0 KB limit reached").assertDoesNotExist()
        // deletion still works from here
        val last = s.tree.start.last()
        compose.runOnIdle { h.delete(last.id) }
        assertTrue(s.reading.bytes < full.let { ToyJson.utf8Size(it) })
    }

    @Test fun deleteAndUndoThroughTheMenu() {
        val h = show(Toy(code = "def on_start():\n x=1\n y=2"))
        tap("menu-1")
        compose.onNodeWithText("Delete").performClick()
        assertEquals("def on_start():\n y=2", h.state.code)
        tap("undo")
        assertEquals("def on_start():\n x=1\n y=2", h.state.code)
    }

    @Test fun reorderFromTheMenu() {
        val h = show(Toy(code = "def on_start():\n x=1\n y=2"))
        tap("menu-1")
        compose.onNodeWithText("Move down").performClick()
        assertEquals("def on_start():\n y=2\n x=1", h.state.code)
    }

    @Test fun editsAreReportedForAutosave() {
        val seen = ArrayList<Toy>()
        show(onChanged = { seen.add(it) })
        tapAdd("PRESS", "STOP")
        assertTrue(seen.isNotEmpty())
        assertEquals("def on_press():\n stop()", seen.last().code)
    }

    @Test fun framesAreEditedInTheRealFrameEditorNotAMiniatureOfIt() {
        val toy = Toy(framedata = mapOf("a" to ToyFrame(listOf(6 * 13 + 6))), animation = mapOf("run" to ToyAnimation(listOf("a", "a"), 0.2)))
        val h = show(toy)
        val opened = ArrayList<String>()
        h.editArtwork = { opened.add(it) }
        tap("frames-toggle")
        compose.onNodeWithText("2 steps \u00b7 0.2 s each").assertIsDisplayed()
        tap("edit-frames")
        assertEquals(listOf("run"), opened)
        tap("new-anim")
        assertEquals(listOf("run", "anim1"), opened)
        compose.onNodeWithTag("frame-grid").assertDoesNotExist()
    }

    @Test fun showFrameBecomesAvailableOnceAnimationsHaveFrames() {
        val toy = Toy(framedata = mapOf("a" to ToyFrame(listOf(1))), animation = mapOf("run" to ToyAnimation(listOf("a"), 0.2)))
        val h = show(toy)
        tapAdd("START", "SHOW_FRAME")
        assertTrue(h.state.code.contains("show_frame(\"a\")"))
    }

    @Test fun deletingAnAnimationFromTheDrawerWorks() {
        val toy = Toy(framedata = mapOf("a" to ToyFrame(listOf(1))), animation = mapOf("run" to ToyAnimation(listOf("a"), 0.2)))
        val h = show(toy)
        tap("frames-toggle"); tap("delete-anim")
        assertTrue(h.state.toy.animation.isEmpty())
    }

    @Test fun previewRunsTheToyAndStopsWhenLeft() {
        val toy = Toy(framedata = mapOf("a" to ToyFrame(listOf(cellId(6, 6)))), code = "def on_start():\n show_frame(\"a\")")
        val session = ToySession(toy)
        val deadline = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < deadline && session.frame.cells[cellId(6, 6)] == 0) Thread.sleep(20)
        assertEquals(100, session.frame.cells[cellId(6, 6)])
        session.close()
        show(toy)
        tap("view-preview")
        compose.onNodeWithText("Press").assertIsDisplayed()
        tap("view-blocks")
    }

    @Test fun previewSurvivesABrokenToy() {
        val s = ToySession(Toy(code = "this is not code"))
        s.press(); s.close()
        val t = ToySession(Toy(code = "def on_start():\n x=1/0"))
        val deadline = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < deadline && t.frame.errors.isEmpty()) Thread.sleep(20)
        assertEquals(listOf("division by zero"), t.frame.errors)
        t.close()
    }

    @Test fun builderListCreatesOpensAndAutosavesAToy() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "toys-" + System.nanoTime())
        val store = ToyStore(dir)
        host { androidx.compose.material3.MaterialTheme { ToyBuilderHost(store, finish = {}) } }
        compose.onNodeWithText("No toys yet. Make one, or install one from the community.").assertIsDisplayed()
        compose.onNodeWithTag("new-toy").performClick()
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("toy-title")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, store.list().size)
        tapAdd("START", "STOP")
        // autosave is debounced by 500 ms
        compose.waitUntil(5000) { store.list().firstOrNull()?.toy?.code == "def on_start():\n stop()" }
        dir.deleteRecursively()
    }

    @Test fun everyToyAndDesignHasItsOwnSwitchForTheFeed() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "toys-feed-" + System.nanoTime())
        val store = ToyStore(dir); val id = ToyStore.newId(); store.save(id, "Mine", Toy(code = "def on_start():\n stop()"))
        val feed = FakeFeed().also { it.designList = listOf(FeedItem("design:abc", "Sunrise")) }
        host { androidx.compose.material3.MaterialTheme { ToyBuilderHost(store, finish = {}, feed = feed) } }
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("toy-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your designs").assertIsDisplayed()
        compose.onNodeWithText("Sunrise").assertIsDisplayed()
        compose.onNodeWithTag("feed-$id").assertTextContains("Add to feed", substring = true)
        compose.onNodeWithTag("feed-$id").performClick()
        assertTrue(feed.isInFeed("toy:$id")); compose.waitForIdle()
        compose.onNodeWithTag("feed-$id").assertTextContains("In feed", substring = true)
        compose.onNodeWithTag("feed-$id").performClick()
        assertFalse(feed.isInFeed("toy:$id"))
        compose.onNodeWithTag("feed-design:abc").performClick(); assertTrue(feed.isInFeed("design:abc"))
        compose.onNodeWithTag("play-design:abc").performClick(); assertEquals(listOf("design:abc"), feed.played)
        compose.onNodeWithTag("play-$id").performClick(); assertEquals(listOf("design:abc", "toy:$id"), feed.played)
        dir.deleteRecursively()
    }

    @Test fun deletingAToyTakesItOutOfTheFeed() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "toys-del-" + System.nanoTime())
        val store = ToyStore(dir); val id = ToyStore.newId(); store.save(id, "Gone", Toy())
        val feed = FakeFeed().also { it.inFeed.add("toy:$id") }
        host { androidx.compose.material3.MaterialTheme { ToyBuilderHost(store, finish = {}, feed = feed) } }
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("toy-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Delete").performClick()
        compose.onAllNodesWithText("Delete").onLast().performClick()
        // Disk deletion finishes before the main thread refreshes the feed and the list.
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("toy-$id")).fetchSemanticsNodes().isEmpty() }
        assertNull(store.load(id))
        assertFalse(feed.isInFeed("toy:$id")); assertTrue(feed.changes > 0)
        dir.deleteRecursively()
    }

    @Test fun theStarterToysAppearOnTheFirstVisitOnly() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "toys-seed-" + System.nanoTime())
        val store = ToyStore(dir)
        host { androidx.compose.material3.MaterialTheme { ToyBuilderHost(store, finish = {}, seedSamples = true) } }
        compose.waitUntil(8000) { compose.onAllNodes(hasText("Hopper")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Hopper").assertExists(); compose.onNodeWithText("Snake").assertExists()
        assertEquals(ToySamples.all().size, store.list().size)
        dir.deleteRecursively()
    }

    // ---- the editing windows ---------------------------------------------------------------------

    @Test fun editingOpensInASheetThatIsAboutEightyPercentOfTheScreen() {
        val h = show()
        tap("add-START")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("toy-sheet")).fetchSemanticsNodes().isNotEmpty() }
        val sheet = compose.onNodeWithTag("toy-sheet").fetchSemanticsNode().boundsInRoot.height
        val screen = compose.onAllNodes(androidx.compose.ui.test.isRoot()).onFirst().fetchSemanticsNode().boundsInRoot.height
        assertTrue("sheet is ${sheet / screen} of the screen", sheet / screen in 0.7f..0.9f)
        tap("chip-STOP")
        assertEquals("def on_start():\n stop()", h.state.code)
        compose.onNodeWithTag("toy-sheet").assertIsDisplayed()          // the same window now shows the step
    }

    @Test fun swipingTheSheetDownClosesIt() {
        val h = show()
        tap("add-START")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("toy-sheet")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("toy-sheet").performTouchInput { swipeDown(startY = top + 40f, endY = bottom, durationMillis = 250) }
        compose.waitUntil(5000) { h.selection == Selection.None }
        compose.waitForIdle()
        compose.onNodeWithTag("toy-sheet").assertDoesNotExist()
    }

    @Test fun tappingAStepOpensItsEditorInTheSheet() {
        val h = show(Toy(code = "def on_start():\n x=5"))
        tap("node-1")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("toy-sheet")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(Selection.Edit(1), h.selection)
    }

    @Test fun polygonsAreCalledPolygonsEverywhere() {
        show()
        tap("add-START")
        compose.waitUntil(3000) { compose.onAllNodes(hasText("Create Polygon")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Create Polygon").assertIsDisplayed(); compose.onNodeWithText("Move Polygon").assertIsDisplayed()
        compose.onNodeWithText("For Each Polygon").assertIsDisplayed()
        val labels = compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { t -> t.text } }
        assertTrue("a label still says Poly: " + labels.filter { Regex("\\bPoly\\b").containsMatchIn(it) }, labels.none { Regex("\\bPoly\\b").containsMatchIn(it) })
    }

    @Test fun waitAndGameModeAreActionsWithTheirOwnEditors() {
        val h = show()
        tapAdd("START", "WAIT")
        assertEquals("def on_start():\n wait(1.0)", h.state.code)
        compose.onNodeWithText("Pauses this branch, then carries on with the steps below. Everything else keeps running.").assertExists()
        h.selection = Selection.None; compose.waitForIdle()
        tapAdd("START", "GAME_MODE")
        assertTrue(h.state.code.endsWith("game_mode(True)"))
        tap("game-false")
        assertTrue(h.state.code.endsWith("game_mode(False)"))
        compose.onNodeWithText("On: every press of the Essential Key goes to this toy, as fast as you can press. To change toy, hold the key twice.").assertExists()
    }

    // ---- editing the code -------------------------------------------------------------------------

    private fun openCodeEditor() {
        tap("view-code"); tap("edit-code")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("code-field")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theCodeCanBeEditedAndAppliedAsOneUndoableChange() {
        val h = show(Toy(code = "def on_start():\n x=5"))
        openCodeEditor()
        compose.onNodeWithTag("code-field").performTextClearance()
        compose.onNodeWithTag("code-field").performTextInput("def on_start():\n  x=7\n  y=x+1\ndef on_press():\n  stop()")
        tap("code-apply")
        compose.waitUntil(3000) { h.state.code.contains("y=x+1") }
        assertEquals("def on_start():\n x=7\n y=x+1\ndef on_press():\n stop()", h.state.code)
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("code-field")).fetchSemanticsNodes().isEmpty() }
        assertEquals(2, h.state.tree.start.size); assertEquals(1, h.state.tree.press.size)
        h.undo(); assertEquals("def on_start():\n x=5", h.state.code)
    }

    @Test fun aMistakeInTheCodeIsShownWithItsLineAndChangesNothing() {
        val h = show(Toy(code = "def on_start():\n x=5"))
        openCodeEditor()
        compose.onNodeWithTag("code-field").performTextClearance()
        compose.onNodeWithTag("code-field").performTextInput("def on_start():\n  x=\n")
        tap("code-apply")
        compose.onNodeWithTag("code-problem").assertIsDisplayed()
        compose.onNodeWithTag("code-field").assertIsDisplayed()          // still open so it can be fixed
        assertEquals("def on_start():\n x=5", h.state.code)
        compose.onNodeWithTag("code-field").performTextClearance()
        compose.onNodeWithTag("code-field").performTextInput("def on_start():\n  x=1")
        compose.onAllNodes(hasTestTag("code-problem")).assertCountEquals(0)   // typing clears the message
    }

    @Test fun cancelLeavesTheCodeAlone() {
        val h = show(Toy(code = "def on_start():\n x=5"))
        openCodeEditor()
        compose.onNodeWithTag("code-field").performTextInput("garbage ")
        tap("code-cancel")
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("code-field")).fetchSemanticsNodes().isEmpty() }
        assertEquals("def on_start():\n x=5", h.state.code)
    }

    @Test fun codeThatWouldBustTheLimitIsRefusedInPlace() {
        val h = show(Toy(code = "def on_start():\n x=5"))
        openCodeEditor()
        compose.onNodeWithTag("code-field").performTextClearance()
        compose.onNodeWithTag("code-field").performTextInput("def on_start():\n  s=\"" + "x".repeat(5300) + "\"")
        tap("code-apply")
        compose.onNodeWithTag("code-problem").assertIsDisplayed()
        assertEquals("def on_start():\n x=5", h.state.code)
    }

    // ---- frames, and what polygon toys have instead ------------------------------------------------------

    @Test fun aPolygonToyExplainsWhyItHasNoFramesAndOffersASnapshot() {
        val toy = ToySamples.all().first { it.name == "Hopper" }.toy
        val h = show(toy)
        tap("frames-toggle")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("frames-note")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("frames-note").assertTextContains("draws with polygons", substring = true)
        compose.onAllNodes(hasTestTag("frame-snapshot1")).assertCountEquals(0)
        tap("snapshot")
        assertEquals(listOf("snapshot1"), h.state.toy.framedata.keys.toList())
        assertTrue("a picture of the toy, not an empty frame", h.state.toy.framedata["snapshot1"]!!.pixels.size >= 8)
        compose.onNodeWithTag("frame-snapshot1").assertIsDisplayed()           // and it now has a thumbnail
        tap("snapshot"); assertEquals(listOf("snapshot1", "snapshot2"), h.state.toy.framedata.keys.toList())
        h.undo(); assertEquals(listOf("snapshot1"), h.state.toy.framedata.keys.toList())
    }

    @Test fun everyFrameHasAThumbnailThatOpensTheFrameEditor() {
        val toy = ToySamples.all().first { it.name == "Rain" }.toy
        val h = show(toy)
        val opened = ArrayList<String>(); h.editFrame = { opened.add(it) }
        tap("frames-toggle")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("frame-bolt")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("frame-none").assertIsDisplayed()
        tap("frame-bolt")
        assertEquals(listOf("bolt"), opened)
        compose.onNodeWithTag("frames-note").assertTextContains("draws polygons on top", substring = true)
    }

    @Test fun aPlainToyWithNoFramesJustExplainsWhatAFrameIs() {
        val h = show(Toy(code = "def on_start():\n x=1"))
        tap("frames-toggle")
        compose.waitUntil(3000) { compose.onAllNodes(hasTestTag("frames-note")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("frames-note").assertTextContains("A frame is a picture", substring = true)
        assertTrue(h.state.toy.framedata.isEmpty())
    }

    @Test fun aNewFrameIsCreatedAndOpenedInTheEditor() {
        val h = show(Toy())
        val opened = ArrayList<String>(); h.editFrame = { opened.add(it) }
        tap("frames-toggle"); tap("new-frame")
        assertEquals(listOf("frame1"), opened); assertTrue(h.state.toy.framedata.containsKey("frame1"))
    }

    // ---- the community is not in here ------------------------------------------------------------------

    @Test fun theBuilderHasNoCommunityOrShareControlsAnyMore() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "toys-nocomm-" + System.nanoTime())
        val store = ToyStore(dir); val id = ToyStore.newId(); store.save(id, "Mine", Toy(code = "def on_start():\n stop()"))
        val feed = FakeFeed().also { it.designList = listOf(FeedItem("design:abc", "Sunrise")) }
        host { androidx.compose.material3.MaterialTheme { ToyBuilderHost(store, finish = {}, feed = feed) } }
        compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("toy-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasTestTag("tab-community")).assertCountEquals(0); compose.onAllNodes(hasTestTag("tab-mine")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("share-$id")).assertCountEquals(0); compose.onAllNodes(hasTestTag("share-design:abc")).assertCountEquals(0)
        compose.onNodeWithTag("play-$id").assertIsDisplayed(); compose.onNodeWithTag("feed-$id").assertIsDisplayed()
        dir.deleteRecursively()
    }
}



