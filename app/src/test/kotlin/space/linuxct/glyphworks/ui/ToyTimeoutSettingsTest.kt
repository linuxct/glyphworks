package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.util.AndroidPrefs
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyTimeoutSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun `the timeout menu persists the chosen duration and can be turned off again`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        try {
            activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            activity.setup()
            val prefs = AndroidPrefs(activity.get())
            activity.get().setContent { MaterialTheme { Surface { ToyTimeoutRow(prefs) } } }
            val row = compose.onNodeWithText("Turn off inactive toys")
            row.assertTextContains("Never").assertIsDisplayed()
            row.performClick()
            for (choice in listOf("Never", "10 seconds", "30 seconds", "1 minute", "Off until enabled again")) {
                compose.onNode(hasText(choice) and !hasText("Turn off inactive toys")).assertIsDisplayed()
            }
            compose.onNodeWithText("Off until enabled again").performClick()
            compose.onNodeWithText("Off until enabled again.", substring = true).assertIsDisplayed()
            assertEquals(PrefKeys.TOY_MANUALLY_OFF, AndroidPrefs(activity.get()).getInt(PrefKeys.TOY_TIMEOUT, 0))
            val bitmap = row.captureToImage().asAndroidBitmap()
            val file = File("build/reports/selector/toy-timeout.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            row.performClick()
            compose.onNodeWithText("Never").performClick()
            row.assertTextContains("Never").assertIsDisplayed()
            assertEquals(0, AndroidPrefs(activity.get()).getInt(PrefKeys.TOY_TIMEOUT, -1))
        } finally {
            activity.close()
        }
    }
}
