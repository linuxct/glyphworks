package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as Pixel
import android.view.WindowManager.LayoutParams
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog
import space.linuxct.glyphworks.ui.theme.GlyphDropdownMenu
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MixedOverlayBackdropTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun withPage(content: @Composable () -> Unit, check: () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent {
                MaterialTheme(colorScheme = lightColorScheme(surfaceContainerHigh = Color.White)) {
                    PageBackdrop(Modifier.fillMaxSize()) {
                        Stripes("page")
                        content()
                    }
                }
            }
            check()
        } finally {
            activity.close()
        }
    }

    // Different hues in the two halves let us identify exactly which window and which anchor
    // a menu sampled. A flat translucent tint or an opaque fallback cannot supply either hue.
    @Composable private fun Stripes(tag: String, colored: Boolean = false) {
        Canvas(Modifier.fillMaxSize().testTag(tag)) {
            drawRect(Color.Black)
            for (x in 0 until size.width.toInt() step 16) {
                drawRect(if (colored) Color.Red else Color.White, Offset(x.toFloat(), 0f), Size(8f, size.height / 2))
                drawRect(if (colored) Color.Blue else Color.White, Offset(x.toFloat(), size.height / 2), Size(8f, size.height / 2))
            }
        }
    }

    private fun assertStripes(tag: String, blurred: Boolean) {
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        for (y in intArrayOf(image.height / 4, image.height * 3 / 4)) {
            val values = (image.width / 2 until image.width / 2 + 16).map { x ->
                val pixel = image.getPixel(x, y)
                maxOf(Pixel.red(pixel), Pixel.blue(pixel))
            }
            val contrast = values.max() - values.min()
            assertTrue("$tag at y=$y: contrast=$contrast, blurred=$blurred",
                if (blurred) contrast < 30 && values.average() in 70.0..185.0 else contrast > 160)
        }
    }

    private fun assertSharpTitle(title: String) {
        val image = compose.onNodeWithText(title).captureToImage().asAndroidBitmap()
        var edge = 0
        for (y in image.height / 5 until image.height * 4 / 5) {
            for (x in 1 until image.width) {
                edge = maxOf(edge, abs(Pixel.red(image.getPixel(x, y)) - Pixel.red(image.getPixel(x - 1, y))))
            }
        }
        assertTrue("Modal foreground '$title' lost its glyph edges: $edge", edge > 70)
    }

    private fun nextFrame() {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun settle() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test fun animationRenameWhileOverflowIsExiting() = checkLibraryRename(
        LibraryItem.Animation(Design(id = "a", name = "Pulse", modifiedAt = "2026-07-30T12:00:00Z")),
    )

    @Test fun interactiveRenameWhileOverflowIsExiting() = checkLibraryRename(
        LibraryItem.Interactive(ToyStore.Entry("a", "Lamp", Toy())),
    )

    @Suppress("DEPRECATION")
    private fun backFromTopDialog() {
        compose.runOnIdle { requireNotNull(ShadowDialog.getLatestDialog()).onBackPressed() }
    }

    private fun checkLibraryRename(item: LibraryItem) {
        val title = "Rename ${item.name}"
        var rename by mutableStateOf(false)
        withPage({
            var confirm by remember { mutableStateOf(false) }
            Box(Modifier.width(136.dp)) {
                LibraryCard(item, item.name, remember { PreviewClock() }, null, false,
                    onFeed = { _, _ -> }, onOpen = {}, onShow = {},
                    onRename = { rename = true }, onDuplicate = null, onDelete = {}, onExport = {},
                    onShare = {}, onUpload = null, placement = Modifier, discSideInset = 12.dp)
            }
            if (rename) GlyphAlertDialog(onDismissRequest = { rename = false }, title = { Text(title) },
                confirmButton = { TextButton(onClick = { confirm = true }) { Text("Review") } },
                dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel") } })
            // Deliberately a sibling, not a child of the first dialog: two modals own the page.
            if (confirm) GlyphAlertDialog(onDismissRequest = { confirm = false }, title = { Text("Review name") },
                confirmButton = { TextButton(onClick = { confirm = false }) { Text("Done") } })
        }) {
            compose.onNodeWithContentDescription("More options for ${item.name}").performClick()
            compose.waitForIdle()
            assertStripes("page", blurred = false)
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Rename").performClick()
            movingMenuFrame(::nextFrame) // The old window is still painting; do not settle the clock yet.
            assertSharpTitle(title)
            assertStripes("page", blurred = true)
            settle()
            compose.onNodeWithText("Review").performClick()
            assertSharpTitle("Review name")
            // External state can also remove the older dialog while the newer one owns back.
            if (item is LibraryItem.Interactive) {
                compose.runOnIdle { rename = false }
                compose.onNodeWithText(title).assertDoesNotExist()
                assertSharpTitle("Review name")
                assertStripes("page", blurred = true)
            }
            backFromTopDialog()
            compose.onNodeWithText("Review name").assertDoesNotExist()
            if (item is LibraryItem.Animation) {
                assertSharpTitle(title)
                assertStripes("page", blurred = true)
                compose.onNodeWithText("Cancel").performClick()
            }
            assertStripes("page", blurred = false)
        }
    }

    @Test fun nestedModalKeepsBothAnchoredMenusLocalAndRestoresEachParent() {
        withPage({
            var outer by remember { mutableStateOf(true) }
            if (outer) MotionDialog(onDismiss = { outer = false }, edgeToEdge = true) { close ->
                var inner by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize()) {
                    Stripes("outer")
                    TextButton(onClick = { inner = true }) { Text("Options") }
                    TextButton(onClick = close, modifier = Modifier.align(Alignment.BottomStart)) { Text("Close") }
                    if (inner) MotionDialog(onDismiss = { inner = false }, edgeToEdge = true) {
                        var menu by remember { mutableStateOf(0) }
                        Box(Modifier.fillMaxSize()) {
                            Stripes("inner", colored = true)
                            Box(Modifier.align(Alignment.TopStart)) {
                                TextButton(onClick = { menu = 1 }) { Text("First menu") }
                                GlyphDropdownMenu(expanded = menu == 1, onDismissRequest = { menu = 0 }) {
                                    DropdownMenuItem(text = { Text("Next") }, onClick = { menu = 2 })
                                }
                            }
                            Box(Modifier.align(Alignment.BottomEnd)) {
                                TextButton(onClick = { menu = 2 }) { Text("Second menu") }
                                GlyphDropdownMenu(expanded = menu == 2, onDismissRequest = { menu = 0 }) {
                                    DropdownMenuItem(text = { Text("Finish") }, onClick = { menu = 0 })
                                }
                            }
                        }
                    }
                }
            }
        }) {
            assertStripes("page", blurred = true)
            assertStripes("outer", blurred = false)
            compose.onNodeWithText("Options").performClick()
            assertStripes("outer", blurred = true)
            assertStripes("inner", blurred = false)
            compose.onNodeWithText("First menu").performClick()
            compose.waitForIdle()
            assertFrost(menuWindows().single().captureMenuPixels(), top = true)
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Next").performClick()
            // Exit and enter both have intermediate *painted* frames, not merely two composed readers.
            var overlapped = false
            for (i in 0 until 24) {
                nextFrame()
                val windows = menuWindows()
                if (windows.size != 2) continue
                val images = windows.map { it.captureMenuPixels() }
                if (images.any { Pixel.alpha(sample(it)) !in 40..245 }) continue
                assertFrost(images.first(), top = true)
                assertFrost(images.last(), top = false)
                overlapped = true
                break
            }
            assertTrue("Two visible frosted menu windows never overlapped", overlapped)
            assertStripes("inner", blurred = false)
            settle()
            assertFrost(menuWindows().single().captureMenuPixels(), top = false)
            compose.onNodeWithText("Finish").performClick()
            compose.waitForIdle()
            backFromTopDialog()
            compose.onNodeWithTag("inner").assertDoesNotExist()
            assertStripes("outer", blurred = false)
            assertStripes("page", blurred = true)
            compose.onNodeWithText("Close").performClick()
            assertStripes("page", blurred = false)
        }
    }

    private fun menuWindows() = WindowInspector.getGlobalWindowViews().filter {
        (it.layoutParams as? LayoutParams)?.type == LayoutParams.TYPE_APPLICATION_SUB_PANEL &&
            it.isShown && it.width > 0 && it.height > 0
    }.sortedBy { IntArray(2).also(it::getLocationOnScreen)[1] }

    private fun sample(image: Bitmap) = image.getPixel(image.width * 4 / 5, image.height / 2)

    private fun assertFrost(image: Bitmap, top: Boolean) {
        val y = image.height / 2
        // Right of the short row label, away from rounded edges and the scale animation's margin.
        for (x in image.width * 7 / 10 until image.width * 4 / 5) {
            val p = image.getPixel(x, y)
            val hue = if (top) Pixel.red(p) - Pixel.blue(p) else Pixel.blue(p) - Pixel.red(p)
            // White 86% over alternating black/red or black/blue gives ~18, not 0/36 stripes.
            assertTrue("Missing local blurred ${if (top) "red" else "blue"} backdrop at $x: $hue", hue in 7..29)
        }
    }
}
