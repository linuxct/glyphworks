package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.ui.design.GlyphAiChatSheet
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.toyengine.ui.EditorHolder
import space.linuxct.glyphworks.toyengine.ui.ToyEditorScreen
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyAssistantUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun sparklesOpensTheDisclosureBeforeConnecting() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val id = ToyStore.newId()
        val holder = EditorHolder(ToyEditorState(Toy(code = "def on_start():\n p=poly((6,3),(3,8),(9,8),(6,3))")))
        try {
            activity.get().setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    ToyEditorScreen(holder, "Triangle", onClose = {}, toyId = id, onShow = {})
                }
            }
            compose.onNodeWithTag("assistant-action").assertIsDisplayed()
            val play = compose.onNodeWithTag("show-on-matrix").getUnclippedBoundsInRoot()
            val sparkles = compose.onNodeWithTag("assistant-action").getUnclippedBoundsInRoot()
            val eye = compose.onNodeWithContentDescription(app.getString(R.string.editor_preview_hide))
                .getUnclippedBoundsInRoot()
            assertEquals(play.top, sparkles.top)
            assertEquals(eye.top, sparkles.top)
            assertTrue(play.right <= eye.left && eye.right <= sparkles.left)
            capture("builder", compose.onRoot())
            compose.onNodeWithTag("assistant-action").performClick()
            compose.onNodeWithText(app.getString(R.string.ai_consent_title)).assertIsDisplayed()
            compose.onNodeWithText(app.getString(R.string.ai_consent_decline)).performClick()
            compose.onNodeWithTag("assistant-action").assertIsDisplayed()
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test fun suggestionsAreEditableAndTheToyCanBeTriedInsideChat() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val id = FeedIds.toy(ToyStore.newId())
        val toy = Toy(code = "def on_start():\n p=poly((6,3),(3,8),(9,8),(6,3))")
        try {
            activity.get().setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    GlyphAiChatSheet(id, toy, onDismiss = {})
                }
            }
            val title = app.getString(R.string.ai_toy_empty_title)
            // Transcript restoration switches from IO back to the main looper.
            compose.waitUntil(5000) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS)
                compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithTag("toy-corner-preview").assertIsDisplayed()
            compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_send)).assertIsNotEnabled()
            capture("chat", compose.onNode(isDialog()))
            val suggestion = app.getString(R.string.ai_toy_example_moon)
            compose.onNodeWithText(suggestion).performClick()
            compose.onNode(hasSetTextAction()).assertTextContains(suggestion)
            compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_send)).assertIsEnabled()
            compose.onNodeWithTag("toy-corner-preview").performClick()
            compose.onNodeWithTag("toy-preview-dialog").assertIsDisplayed()
        } finally {
            activity.pause().stop().destroy()
        }
    }

    private fun capture(name: String, node: SemanticsNodeInteraction) {
        val dir = System.getenv("TOY_ASSISTANT_REVIEW")?.let(::File) ?: return
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use {
            node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
