package space.linuxct.glyphworks.toyengine.ui

import android.app.Application
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.toyengine.LiveToyData
import space.linuxct.glyphworks.toyengine.ToyAccess
import space.linuxct.glyphworks.toyengine.ToyRequests
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyFrame
import space.linuxct.glyphworks.toyengine.cellId
import space.linuxct.glyphworks.ui.theme.PageBackdrop

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyCornerPreviewTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var activity: ActivityController<ComponentActivity>? = null

    @After fun tearDown() { activity?.pause()?.stop()?.destroy() }

    @Test fun cornerAndDialogFollowApprovalAndOnlyUseTheReviewedSources() {
        val toy = Toy(code = """
            def on_start():
             saver=system_read("android.os.PowerManager.isPowerSaveMode",False)
             rate=web_json("https://example.org/rates","value",-1)
             if saver and rate==42:
              dot=poly((6,6))
        """.trimIndent())
        val prefs = FakePrefs()
        val holder = EditorHolder(ToyEditorState(toy))
        val fetched = java.util.concurrent.atomic.AtomicInteger()
        val resolved = java.util.concurrent.atomic.AtomicInteger()
        val reply = kotlinx.coroutines.CompletableDeferred<Map<String, Any>>()
        val provider = LiveToyData(prefs, {
            resolved.incrementAndGet()
            return@LiveToyData { true }
        }, { _, _ ->
            fetched.incrementAndGet()
            reply.await()
        })
        host {
            ToyPreviewSources("mine", holder, provider) {
                @Suppress("UNUSED_VARIABLE") val revision = holder.rev
                ToyCornerPreview(holder.state.toy)
            }
        }
        val mini = compose.onNodeWithTag("toy-corner-preview")
        fun lit(): Boolean {
            val image = mini.captureToImage().asAndroidBitmap()
            return Color.red(image.getPixel(image.width / 2, image.height / 2)) > 200
        }
        assertTrue(!lit() && resolved.get() == 0 && fetched.get() == 0)
        compose.runOnIdle { ToyAccess.allow(prefs, "mine", ToyRequests.from(toy)) }
        compose.waitForIdle()
        compose.waitUntil(3000) { fetched.get() > 0 && resolved.get() > 0 }
        assertTrue("Unexpected subscriptions: $fetched HTTP, $resolved Android", fetched.get() == 1 && resolved.get() == 1)
        assertTrue(!lit())
        reply.complete(mapOf("value" to 42L))
        compose.waitUntil(3000) { lit() }
        mini.performClick()
        compose.onNodeWithText("Using approved data sources").assertIsDisplayed()
        compose.onNodeWithTag("preview-phone-values").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close preview").performClick()
        assertTrue(lit())
        compose.runOnIdle { holder.run { holder.state.setCode(toy.code.replace("value", "different")) } }
        compose.waitUntil(3000) { !lit() }
        compose.runOnIdle { holder.undo() }
        compose.waitUntil(3000) { lit() }
        assertTrue(fetched.get() == 1)
        compose.runOnIdle { ToyAccess.revoke(prefs, "mine") }
        compose.waitUntil(3000) { !lit() }
        mini.performClick()
        compose.onNodeWithTag("preview-phone-values").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close preview").performClick()
        assertTrue(fetched.get() == 1 && resolved.get() == 2)
    }

    @Test fun liveCornerAndDialogShareRuntimeUntilRestart() {
        val toy = Toy(
            framedata = mapOf("center" to ToyFrame(listOf(cellId(6, 6)))),
            code = """
                def on_start():
                 presses = 0
                 show_frame("center")
                def on_press():
                 presses = presses + 1
                 if presses == 1:
                  x = 1/0
                 else:
                  stop()
            """.trimIndent(),
        )
        host { ToyCornerPreview(toy) }
        val mini = compose.onNodeWithTag("toy-corner-preview")
        compose.waitUntil(3_000) {
            val artwork = mini.captureToImage().asAndroidBitmap()
            Color.red(artwork.getPixel(artwork.width / 2, artwork.height / 2)) > 200
        }
        mini.performTouchInput { click() }
        val surface = compose.onNodeWithTag("toy-preview-dialog").assertIsDisplayed().getUnclippedBoundsInRoot()
        val title = compose.onNodeWithText("Toy preview").getUnclippedBoundsInRoot()
        assertTrue(title.left - surface.left >= 24.dp)
        assertTrue(title.top - surface.top >= 24.dp)
        val close = compose.onNodeWithContentDescription("Close preview").getUnclippedBoundsInRoot()
        assertTrue(surface.right - close.right >= 24.dp)
        assertTrue(close.top - surface.top >= 16.dp)
        compose.onNodeWithText("Press").performClick()
        awaitText("Problems: division by zero")

        compose.onNodeWithContentDescription("Close preview").performClick()
        compose.onNodeWithTag("toy-preview-dialog").assertDoesNotExist()
        mini.performClick()
        compose.onNodeWithText("Press").performClick()
        awaitText("Stopped")
        compose.onNodeWithText("Press").assertIsNotEnabled()

        compose.onNodeWithText("Restart").performClick()
        compose.onNodeWithText("Press").assertIsEnabled().performClick()
        awaitText("Problems: division by zero")
        compose.onNodeWithText("Stopped").assertDoesNotExist()
    }

    @Test fun hidingAnOpenPreviewDiscardsTheRunAndTheDialog() {
        val visible = mutableStateOf(true)
        val toy = Toy(code = "def on_press():\n stop()")
        host { if (visible.value) ToyCornerPreview(toy) }
        val mini = compose.onNodeWithTag("toy-corner-preview")
        val dialog = compose.onNodeWithTag("toy-preview-dialog")
        mini.performClick()
        compose.onNodeWithText("Press").performClick()
        awaitText("Stopped")

        compose.runOnIdle { visible.value = false }
        mini.assertDoesNotExist()
        dialog.assertDoesNotExist()
        compose.runOnIdle { visible.value = true }
        mini.assertIsDisplayed()
        dialog.assertDoesNotExist()
        mini.performClick()
        compose.onNodeWithText("Press").assertIsEnabled()
        compose.onNodeWithText("Stopped").assertDoesNotExist()
    }

    private fun host(content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        controller.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        controller.setup()
        controller.get().setContent {
            MaterialTheme { PageBackdrop(Modifier.fillMaxSize()) { content() } }
        }
        activity = controller
    }

    private fun awaitText(text: String) {
        compose.waitUntil(3_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
