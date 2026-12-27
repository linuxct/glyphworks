package space.linuxct.glyphworks.ui

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.automation.ToyCommandReceiver
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.util.AndroidPrefs
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutomationSettingsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun `using commands does not skip setup unless the user explicitly chooses an external mapper`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        try {
            val context = activity.get()
            context.setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            activity.setup()
            val prefs = AndroidPrefs(context)
            val component = ComponentName(context, ToyCommandReceiver::class.java)
            fun componentState() = context.packageManager.getComponentEnabledSetting(component)
            context.setContent { MaterialTheme { Column { AutomationSettings(prefs) } } }
            assertTrue(PrefKeys.wantsAccessibility(prefs))
            val toggle = compose.onNode(isToggleable())
            toggle.performClick()
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, componentState())
            assertTrue(PrefKeys.capturesEssentialKey(prefs))
            prefs.putBoolean(PrefKeys.EXTERNAL_KEY_OWNERSHIP, true)
            assertFalse(PrefKeys.capturesEssentialKey(prefs))
            toggle.performClick()
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, componentState())
            assertTrue(PrefKeys.capturesEssentialKey(prefs))

            val tasker = compose.onNodeWithText("Use Tasker instead")
            tasker.performClick()
            compose.onNodeWithText("Cancel").performClick()
            assertTrue(PrefKeys.wantsAccessibility(prefs))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, componentState())
            tasker.performClick()
            compose.onNodeWithText("Use external controls").performClick()
            compose.onNodeWithText("You chose not to use", substring = true).assertIsDisplayed()
            assertFalse(PrefKeys.wantsAccessibility(prefs))
            assertFalse(PrefKeys.capturesEssentialKey(prefs))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, componentState())
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            val output = File("build/reports/selector/automation-settings.png")
            output.parentFile.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            toggle.performClick()
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, componentState())
            assertFalse(PrefKeys.wantsAccessibility(prefs))
            compose.onNodeWithText("Use the GlyphWorks accessibility service").performClick()
            assertTrue(PrefKeys.wantsAccessibility(prefs))
            assertEquals(DisclosureActivity::class.java.name, shadowOf(context).nextStartedActivity.component?.className)
        } finally {
            activity.close()
        }
    }
}
