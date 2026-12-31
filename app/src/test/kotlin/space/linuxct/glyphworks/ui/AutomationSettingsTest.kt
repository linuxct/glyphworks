package space.linuxct.glyphworks.ui

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.automation.ToyCommandReceiver
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutomationSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun `one choice changes command access and key ownership together`() = checkModes("light")

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-night-xxhdpi", fontScale = 1.6f)
    fun `all modes are reachable with large text`() = checkModes("dark-large")

    private fun checkModes(name: String) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        try {
            val context = activity.get()
            context.setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            activity.setup()
            Core.init(context)
            val prefs = Core.prefs
            prefs.putBoolean(PrefKeys.LUCENT_ENABLED, true)
            val component = ComponentName(context, ToyCommandReceiver::class.java)
            fun componentState() = context.packageManager.getComponentEnabledSetting(component)
            context.setContent { GlyphWorksTheme { SectionCard { item { AutomationSettings() } } } }
            fun open() = compose.onNodeWithText("Toy controls").performClick()
            fun select(label: String) = compose.onNodeWithText(label)
                .performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            fun accept() = compose.onNodeWithText("Apply").performClick()
            fun capture(dialog: Boolean) {
                compose.mainClock.advanceTimeBy(400)
                val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
                val image = node.captureToImage().asAndroidBitmap()
                val type = if (dialog) "picker" else "row"
                val output = File("build/reports/selector/automation-$name-$type.png")
                output.parentFile.mkdirs()
                output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            capture(dialog = false)
            open()
            compose.onNodeWithText("Apply").assertIsNotEnabled()
            capture(dialog = true)
            select("Tasker only")
            compose.onNodeWithText("Cancel").performClick()
            assertTrue(PrefKeys.wantsAccessibility(prefs))
            assertFalse(prefs.getBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, false))

            open()
            select("GlyphWorks and Tasker")
            accept()
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, componentState())
            assertTrue(PrefKeys.capturesEssentialKey(prefs))
            prefs.putBoolean(PrefKeys.EXTERNAL_KEY_OWNERSHIP, true)
            assertFalse(PrefKeys.capturesEssentialKey(prefs))
            open()
            select("GlyphWorks only")
            accept()
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, componentState())
            assertTrue(PrefKeys.capturesEssentialKey(prefs))

            open()
            select("Tasker only")
            accept()
            compose.onNodeWithText("Tasker only").assertIsDisplayed()
            assertFalse(PrefKeys.wantsAccessibility(prefs))
            assertFalse(PrefKeys.capturesEssentialKey(prefs))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, componentState())
            open()
            select("Neither")
            accept()
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, componentState())
            assertFalse(PrefKeys.wantsAccessibility(prefs))
            open()
            select("GlyphWorks only")
            accept()
            assertTrue(PrefKeys.wantsAccessibility(prefs))
            assertEquals(DisclosureActivity::class.java.name, shadowOf(context).nextStartedActivity.component?.className)
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }
}
