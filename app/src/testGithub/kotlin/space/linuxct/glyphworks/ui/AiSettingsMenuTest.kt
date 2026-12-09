package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.ui.theme.LocalLucent
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import space.linuxct.glyphworks.ui.theme.lucentColorScheme
import space.linuxct.glyphworks.util.AndroidPrefs
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h820dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiSettingsMenuTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun effortMenuLeavesSurroundingSettingsSharp() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val field = Core::class.java.getDeclaredField("prefs").apply { isAccessible = true }
        val previous = field.get(null)
        try {
            field.set(null, AndroidPrefs(activity.get()))
            activity.get().setContent {
                CompositionLocalProvider(LocalLucent provides true) {
                    MaterialTheme(colorScheme = lucentColorScheme(false)) {
                        PageBackdrop(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                                .verticalScroll(rememberScrollState())) { AiSettingsSectionImpl() }
                        }
                    }
                }
            }
            // Measure actual underlying text, not the foreground dropdown labels or its tint.
            fun headingEdge(): Int {
                val bitmap = compose.onNodeWithText("AI settings").captureToImage().asAndroidBitmap()
                var edge = 0
                for (y in 0 until bitmap.height) for (x in 1 until bitmap.width) {
                    val left = Color.red(bitmap.getPixel(x - 1, y))
                    edge = maxOf(edge, abs(Color.red(bitmap.getPixel(x, y)) - left))
                }
                return edge
            }
            val anchor = compose.onNodeWithText("Medium (default)")
            anchor.performScrollTo()
            val sharp = headingEdge()
            assertTrue("Settings text should be legible before opening the menu", sharp > 50)
            fun duringTransition() = movingMenuFrame {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
            compose.mainClock.autoAdvance = false
            anchor.performClick()
            duringTransition()
            assertTrue("Entering menu blurred the surrounding page", headingEdge() > sharp * 0.9f)
            compose.mainClock.autoAdvance = true
            val high = compose.onNodeWithText("High")
            high.assertIsDisplayed()
            assertTrue("Opening a compact menu blurred the whole settings page", headingEdge() > sharp * 0.9f)
            val popup = WindowInspector.getGlobalWindowViews().last { it.isShown && it !== activity.get().window.decorView }
            val menu = popup.captureMenuPixels()
            assertEquals("Underlying settings can bleed through the menu", 255,
                Color.alpha(menu.getPixel(menu.width / 2, menu.height / 2)))
            assertTrue("Exposed menu has rectangular corners", Color.alpha(menu.getPixel(0, 0)) < 20)
            File("build/reports/menus/effort.png").let { file ->
                file.parentFile!!.mkdirs()
                file.outputStream().use { menu.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            compose.mainClock.autoAdvance = false
            high.performClick()
            duringTransition()
            assertTrue("Exiting menu blurred the surrounding page", headingEdge() > sharp * 0.9f)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithText("Sends effort “high”").assertIsDisplayed()
            assertTrue("Dismissing the menu must restore legibility", headingEdge() > sharp * 0.9f)
        } finally {
            activity.close()
            field.set(null, previous)
        }
    }
}
