package space.linuxct.glyphworks.toyengine.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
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
import space.linuxct.glyphworks.ui.NewDesignDialog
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

    @Test fun classicActionSheetBlursEntirePageAcrossLimitAlert() = checkNestedActionSheet(false)

    @Test fun lucentActionSheetBlursEntirePageAcrossLimitAlert() = checkNestedActionSheet(true)

    @androidx.compose.runtime.Composable
    private fun PageEdge(modifier: Modifier) {
        Canvas(modifier.width(160.dp).fillMaxHeight().testTag("page-edge")) {
            drawRect(Color.Black)
            drawRect(Color.White, topLeft = Offset((size.width.toInt() / 2).toFloat(), 0f))
        }
    }

    private fun assertPageBlurred(blurred: Boolean) {
        // Capture the Activity window alone. A dim-only scrim cannot smooth the black/white edge.
        val bitmap = compose.onNodeWithTag("page-edge").captureToImage().asAndroidBitmap()
        val mid = bitmap.width / 2
        for (y in intArrayOf(bitmap.height / 20, bitmap.height / 2, 19 * bitmap.height / 20)) {
            fun value(x: Int) = android.graphics.Color.red(bitmap.getPixel(x, y))
            val contrast = value(mid + mid / 2) - value(mid - mid / 2)
            assertTrue("The black and white halves must remain distinguishable", contrast > 80)
            assertEquals("Unexpected edge contrast at y=$y", blurred, value(mid + 2) - value(mid - 2) < contrast / 2)
        }
    }

    private fun checkNestedActionSheet(lucent: Boolean) {
        val full = Toy(author = "a".repeat(ToyBudget.MAX_BYTES - ToyJson.utf8Size(Toy())))
        val holder = EditorHolder(ToyEditorState(full))
        host {
            CompositionLocalProvider(LocalLucent provides lucent) {
                MaterialTheme(colorScheme = if (lucent) darkColorScheme() else lightColorScheme()) {
                    PageBackdrop(Modifier.fillMaxSize()) {
                        ToyEditorScreen(holder, "Full toy", onClose = {}, onExport = {})
                        PageEdge(Modifier.align(Alignment.Center))
                    }
                }
            }
        }
        // Measure static text, not the pressed chip's ripple or a scrolling surface.
        fun headingEdge(): Int {
            val image = compose.onNodeWithText("Add an action").captureToImage().asAndroidBitmap()
            val row = IntArray(image.width)
            var maxEdge = 0
            for (y in image.height / 3 until 2 * image.height / 3) {
                image.getPixels(row, 0, row.size, 0, y, row.size, 1)
                for (x in image.width / 5 until 4 * image.width / 5) {
                    maxEdge = maxOf(maxEdge, kotlin.math.abs(android.graphics.Color.red(row[x + 1]) - android.graphics.Color.red(row[x])))
                }
            }
            return maxEdge
        }
        assertPageBlurred(false)
        tap("add-START")
        assertPageBlurred(true)
        val sharp = headingEdge()
        assertTrue("Expected a legible sheet heading: $sharp", sharp > 40)
        compose.onNodeWithTag("chip-WAIT").performClick()
        compose.onNodeWithTag("alert-message").assertIsDisplayed()
        assertPageBlurred(true)
        val frosted = headingEdge()
        assertTrue("The nested alert must blur its sheet: $sharp → $frosted", frosted < sharp / 2)
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithTag("alert-message").assertDoesNotExist()
        assertPageBlurred(true)
        val restored = headingEdge()
        assertTrue("Closing only the alert should restore the sheet: $sharp → $restored", restored > sharp * 0.9f)
        tap("chip-MOVE_POLY")
        compose.onNodeWithText("Create a polygon first.").assertIsDisplayed()
        compose.onNodeWithTag("toy-sheet").performTouchInput { swipeDown(startY = top + 40f, endY = bottom, durationMillis = 250) }
        compose.waitUntil(5000) { holder.selection == Selection.None }
        compose.onNodeWithTag("toy-sheet").assertDoesNotExist()
        assertPageBlurred(false)
        tap("view-code")
        compose.onNodeWithTag("edit-code").assertIsDisplayed()
    }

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

    @Test fun newDesignChooserKeepsDesignTargetsButCreatesToysByName() {
        val toys = mutableListOf<String>()
        val designs = mutableListOf<Pair<space.linuxct.glyphworks.core.design.DesignKind, Set<PokemonCodename>>>()
        host {
            MaterialTheme {
                PageBackdrop(Modifier.fillMaxSize()) {
                    val open = remember { mutableStateOf(false) }
                    PageEdge(Modifier.align(Alignment.Center))
                    androidx.compose.material3.Button(onClick = { open.value = true }) {
                        androidx.compose.material3.Text("New design")
                    }
                    if (open.value) NewDesignDialog("Orbit", PokemonCodename.BELLSPROUT, onDismiss = { open.value = false },
                        onCreateToy = { toys.add(it) }, onCreate = { _, kind, targets -> designs.add(kind to targets) })
                }
            }
        }
        assertPageBlurred(false)
        compose.onNodeWithText("New design").performClick()
        assertPageBlurred(true)
        val create = compose.onNodeWithText("Create")
        fun select(label: String) { compose.onNodeWithText(label).performClick() }
        val field = compose.onNode(hasSetTextAction())
        select("Both sizes")
        create.performClick()
        select("Toy")
        compose.onNodeWithText("Draw for").assertDoesNotExist()
        field.performTextReplacement("x".repeat(ToyStore.MAX_NAME + 1))
        create.assertIsNotEnabled()
        field.performTextReplacement("  Marble  ")
        val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        File("build/reports/library/new-toy.png").let { file ->
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        create.performClick()
        assertEquals(listOf("Marble"), toys)
        select("Dynamic")
        create.performClick()
        assertEquals(listOf(space.linuxct.glyphworks.core.design.DesignKind.STATIC, space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC),
            designs.map { it.first })
        assertTrue(designs.all { it.second == PokemonCodename.entries.toSet() })
        select("Cancel")
        compose.onNode(isDialog()).assertDoesNotExist()
        assertPageBlurred(false)
    }

    @Test fun mixedLibraryCardsRenderAndToggleIndependentGlyphToys() {
        // The raw ids deliberately collide, just as a toy and a design imported from different
        // sources can. Neither the lazy key nor the inclusion control may identify the other one.
        val id = "0123456789abcdef0123456789abcdef"
        val cross = buildString {
            for (y in 0 until GRID) for (x in 0 until GRID) append(if (x == 6 || y == 6) '2' else '0')
        }
        val design = Design(
            id = id, name = "Pulse", author = "Artist", modifiedAt = "2026-07-30T12:00:00Z",
            variants = mapOf("bellsprout" to DesignVariant(listOf(DesignFrame(cells = cross)))),
        )
        val bulb = (0 until CELLS).filter { cell ->
            val x = cell % GRID - 6
            val y = cell / GRID - 5
            x*x + y*y <= 12 || (x in -1..1 && y in 4..5)
        }
        val toy = Toy(author = "Maker", framedata = mapOf("light" to ToyFrame(bulb)),
            code = "def on_start():\n show_frame(\"light\")")
        val entries = libraryItems(listOf(design), listOf(ToyStore.Entry(id, "Lamp", toy)))
        val included = mutableStateListOf<String>()
        val uploadEnabled = mutableStateOf(false)
        val uploads = mutableListOf<Pair<String, Boolean>>()
        val shares = mutableListOf<String>()
        val upload: (String, Boolean) -> Unit = { sourceId, isToy -> uploads.add(sourceId to isToy) }
        host {
            MaterialTheme {
                val clock = remember { PreviewClock() }
                LazyVerticalGrid(columns = GridCells.Fixed(3), contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("library-grid")) {
                    items(entries, key = { it.feedId }) { item ->
                        LibraryCard(
                            item, item.name, clock, PokemonCodename.BELLSPROUT, item.feedId in included,
                            onFeed = { feedId, add -> if (add) included.add(feedId) else included.remove(feedId) },
                            onOpen = {}, onShow = {}, onRename = {}, onDuplicate = null,
                            onDelete = {}, onExport = {}, onShare = { shares.add(item.feedId) },
                            onUpload = upload.takeIf { uploadEnabled.value },
                            placement = Modifier.testTag(item.feedId), discSideInset = 18.dp,
                        )
                    }
                }
            }
        }
        fun options(name: String) = compose.onNodeWithContentDescription("More options for $name").performClick()
        compose.onNodeWithContentDescription("Toy · Lamp", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Animation · Pulse", substring = true).assertIsDisplayed()
        // Both actual renderers should paint lit cells inside their dark discs. The toy's
        // thumbnail comes from the interpreter off the test clock; wait on pixels, not a sleep.
        for (entry in entries) {
            val card = compose.onNodeWithTag(entry.feedId)
            compose.waitUntil(5_000) {
                val image = card.captureToImage().asAndroidBitmap()
                val radius = image.width / 8
                val centerX = image.width / 2
                val centerY = image.width / 2
                var dark = 0
                var bright = 0
                for (y in centerY - radius until centerY + radius step 2)
                    for (x in centerX - radius until centerX + radius step 2) {
                        val red = android.graphics.Color.red(image.getPixel(x, y))
                        if (red < 30) dark++ else if (red > 200) bright++
                    }
                dark > 5 && bright > 5
            }
        }
        val output = File("build/reports/library/mixed-cards.png")
        output.parentFile!!.mkdirs()
        val image = compose.onNodeWithTag("library-grid").captureToImage().asAndroidBitmap()
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

        options("Lamp")
        compose.onNodeWithText("Upload to community").assertDoesNotExist()
        compose.onNodeWithText("Add to Glyph Toys").performClick()
        options("Pulse")
        compose.onNodeWithText("Play now").assertDoesNotExist()
        compose.onNodeWithText("Show on Glyph Matrix").assertIsDisplayed()
        compose.onNodeWithText("Add to Glyph Toys").performClick()
        assertEquals(listOf("toy:$id", "design:$id"), included.toList())
        options("Lamp")
        compose.onNodeWithText("Remove from Glyph Toys").performClick()
        assertEquals(listOf("design:$id"), included.toList())

        for (name in listOf("Lamp", "Pulse")) {
            options(name)
            compose.onNodeWithText("Share").performClick()
        }
        assertEquals(listOf("toy:$id", "design:$id"), shares)

        compose.runOnIdle { uploadEnabled.value = true }
        for (name in listOf("Lamp", "Pulse")) {
            options(name)
            compose.onNodeWithText("Upload to community").performClick()
        }
        assertEquals(listOf(id to true, id to false), uploads)
    }

    @Test fun directEditorAutosavesTheOpenedToy() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "toys-" + System.nanoTime())
        val store = ToyStore(dir)
        val id = ToyStore.newId()
        store.save(id, "My toy", Toy())
        val entry = requireNotNull(store.load(id))
        host { androidx.compose.material3.MaterialTheme { ToyEditorHost(store, entry, onSaved = {}, onClose = {}) } }
        compose.onNodeWithTag("toy-title").assertTextContains("My toy")
        tapAdd("START", "STOP")
        // autosave is debounced by 500 ms
        compose.waitUntil(5000) { store.load(id)?.toy?.code == "def on_start():\n stop()" }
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
}


