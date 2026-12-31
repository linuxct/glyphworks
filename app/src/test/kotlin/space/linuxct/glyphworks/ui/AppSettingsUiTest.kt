package space.linuxct.glyphworks.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSettingsUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java)
    private val activity get() = controller.get()

    @After fun close() {
        controller.close()
        resetCoreAfterTest()
    }

    private fun start(lucent: Boolean = true) {
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        controller.setup()
        Core.init(activity)
        Core.prefs.putBoolean(PrefKeys.LUCENT_ENABLED, lucent)
    }

    private fun capture(name: String, dialog: Boolean = false) {
        compose.mainClock.advanceTimeBy(400)
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        val image = node.captureToImage().asAndroidBitmap()
        val file = File("build/reports/settings/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `a tap on row padding toggles once and a change from outside settings is reflected`() =
        checkSettings("light", true)

    @Test @Config(qualifiers = "en-w360dp-h640dp-night-xxhdpi", fontScale = 1.6f)
    fun `large text still allows setting brightness and editing creator credit`() = checkSettings("large", false)

    private fun checkSettings(name: String, lucent: Boolean) {
        start(lucent)
        val prefs = Core.prefs
        prefs.putBoolean(PrefKeys.KEY_ACTION_TOASTS, false)
        prefs.putBoolean(PrefKeys.AUTO_BRIGHTNESS, true)
        activity.setContent {
            GlyphWorksTheme {
                Surface(Modifier.fillMaxSize()) { SettingsTab(PaddingValues(), rememberScrollState(), SetupStatus.COMPLETE, 0) {} }
            }
        }
        capture(name)
        val announcements = compose.onNodeWithText(activity.getString(R.string.pref_key_toasts))
        announcements.performScrollTo().assertIsOff().performTouchInput { click(Offset(8.dp.toPx(), center.y)) }
        announcements.assertIsOn()
        assertTrue(prefs.getBoolean(PrefKeys.KEY_ACTION_TOASTS, false))
        compose.runOnIdle { prefs.putBoolean(PrefKeys.KEY_ACTION_TOASTS, false) }
        announcements.assertIsOff()
        compose.onNodeWithContentDescription(activity.getString(R.string.brightness)).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.55f) }
        assertFalse(prefs.getBoolean(PrefKeys.AUTO_BRIGHTNESS, true))
        assertEquals(0.55f, prefs.getFloat(PrefKeys.BRIGHTNESS, 0f), 0.001f)
        val credit = compose.onNode(hasSetTextAction() and hasText(activity.getString(R.string.pref_creator_name)))
        credit.performScrollTo().performTextReplacement("Jules")
        compose.waitForIdle()
        assertEquals("Jules", prefs.getString(PrefKeys.CREATOR_NAME, ""))
        capture("$name-credit")
        compose.onNodeWithText(activity.getString(R.string.section_initial_setup)).performScrollTo().performClick()
        capture("$name-setup")
        compose.onNodeWithText(activity.getString(R.string.checklist_mic)).performScrollTo().performClick()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(activity.application).nextStartedActivity.action)
    }

    @Test @Config(qualifiers = "en-w360dp-h640dp-night-xxhdpi", fontScale = 1.5f)
    fun `phone access has one request and a route to settings after denial`() {
        start()
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_TELEPHONY, true)
        val app = shadowOf(activity.application)
        app.denyPermissions(Manifest.permission.READ_PHONE_STATE)
        activity.setContent { GlyphWorksTheme { ScreenSettingsDialog("cellular") {} } }
        val phone = compose.onNodeWithText(activity.getString(R.string.phone_status_cellular_permission))
        capture("cellular-off", dialog = true)
        phone.performClick()
        compose.runOnIdle {
            val request = shadowOf(activity).lastRequestedPermission
            assertEquals(listOf(Manifest.permission.READ_PHONE_STATE), request.requestedPermissions.toList())
            activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        }
        compose.onNodeWithText(activity.getString(R.string.information_app_permissions)).assertIsDisplayed().performClick()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app.nextStartedActivity.action)
        controller.pause()
        app.grantPermissions(Manifest.permission.READ_PHONE_STATE)
        controller.resume()
        compose.onNodeWithText(activity.getString(R.string.checklist_granted)).assertIsDisplayed()
        capture("cellular-on", dialog = true)
    }

    @Test fun `fractional breath length selects the existing pace without changing its duration`() {
        start()
        Core.prefs.putString(PrefKeys.BREATHING_PACE, "4")
        activity.setContent { GlyphWorksTheme { ScreenSettingsDialog("breathing") {} } }
        compose.onNodeWithText("14 seconds").assertIsSelected()
        compose.onNodeWithText("10.5 seconds").performClick().assertIsSelected()
        assertEquals("3", Core.prefs.getString(PrefKeys.BREATHING_PACE, ""))
        capture("breathing", dialog = true)
    }

    @Test @Config(qualifiers = "en-w360dp-h640dp-notnight-xxhdpi", fontScale = 1.6f)
    fun `the phone notice dismisses and the last tutorial opens with enlarged text`() {
        start()
        var notice by mutableStateOf(true)
        activity.setContent {
            GlyphWorksTheme {
                Surface(Modifier.fillMaxSize()) { TutorialTab(PaddingValues(), rememberScrollState()) }
                if (notice) UntestedDeviceDialog { notice = false }
            }
        }
        capture("notice", dialog = true)
        compose.onNodeWithText(activity.getString(R.string.untested_dismiss)).assertIsDisplayed().performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        capture("tutorials")
        compose.onNodeWithText(activity.getString(R.string.tut_handover_title)).performScrollTo().assertIsDisplayed().performClick()
        compose.onNode(isDialog()).assertIsDisplayed()
    }
}
