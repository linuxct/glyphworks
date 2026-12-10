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
