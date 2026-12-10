package space.linuxct.glyphworks.toyengine.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyInlineCodeTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun swipingFocusedCodeMakesLaterTextReachableWithoutLosingFocus() {
        val code = buildString {
            append("def on_start():")
            repeat(100) { append("\n ").append(if (it % 2 == 0) "x" else "different_length").append("=").append(it) }
        }
        val holder = EditorHolder(ToyEditorState(Toy(code = code)))
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        activity.setup()
        try {
            activity.get().setContent {
                MaterialTheme { ToyEditorScreen(holder, "Test toy", onClose = {}) }
            }
            compose.onNodeWithTag("view-code").performClick()
            val field = compose.onNodeWithTag("code-field")
            fun pixels(): IntArray {
                val image = field.captureToImage().asAndroidBitmap()
                // Look well inside the editor, away from border and touch feedback.
                val x = image.width / 16
                val y = image.height / 8
                val width = image.width / 2
                val height = image.height * 3 / 4
                return IntArray(width * height).also { image.getPixels(it, 0, width, x, y, width, height) }
            }

            field.performTouchInput { click(center) }
            field.assertIsFocused()
            val before = pixels()

            field.performTouchInput { swipeUp(durationMillis = 600L) }
            field.assertIsFocused()
            val after = pixels()
            val changed = before.indices.count { android.graphics.Color.red(before[it]) != android.graphics.Color.red(after[it]) }
            assertTrue("The focused code field did not visibly scroll ($changed changed pixels)", changed > 1000)

            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            val output = File("build/reports/toy-editor/focused-code.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            activity.pause().stop().destroy()
        }
    }
}
