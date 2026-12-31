package space.linuxct.glyphworks.ui

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.withDisplay
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w320dp-h568dp-notnight-xhdpi", fontScale = 1.6f)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WelcomeRenderTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun label(id: Int) = RuntimeEnvironment.getApplication().getString(id)
    private fun text(id: Int) = compose.onNodeWithText(label(id))
    private fun icon(id: Int) = compose.onNodeWithContentDescription(label(id))

    private fun capture(name: String, dialog: Boolean = false) {
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        val image = node.captureToImage().asAndroidBitmap()
        val output = File("build/reports/welcome/$name.png")
        requireNotNull(output.parentFile).mkdirs()
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun declinedSetupStillShowsBothChoicesAndActualPermissions() {
        val app = shadowOf(RuntimeEnvironment.getApplication())
        app.denyPermissions(Manifest.permission.RECORD_AUDIO)
        app.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val activity = withDisplay { Robolectric.buildActivity(OnboardingActivity::class.java).setup() }
        try {
            fun next() {
                text(R.string.onb_next).assertIsDisplayed().performClick()
                compose.mainClock.advanceTimeBy(900)
            }
            val decline = text(R.string.disclosure_decline)
            val accept = text(R.string.disclosure_accept)
            decline.performScrollTo().assertIsDisplayed().performClick()
            text(R.string.disclosure_declined_note).performScrollTo().assertIsDisplayed()
            accept.performScrollTo().assertIsDisplayed()
            decline.assertIsDisplayed()
            assertTrue(accept.fetchSemanticsNode().boundsInRoot.top >= decline.fetchSemanticsNode().boundsInRoot.bottom)
            capture("disclosure-large")
            next()
            text(R.string.onb_toy_title).assertExists()
            next()
            text(R.string.onb_perm_mic).performScrollTo().assertIsDisplayed()
            capture("permissions-large")
            text(R.string.information_weather_setup_action).performScrollTo().assertIsDisplayed()
            next()
            text(R.string.onb_create_action).performScrollTo().assertIsDisplayed()
            next()
            fun permission(title: Int, status: Int) = compose.onNode(hasText(label(title)) and hasText(label(status)))
            permission(R.string.onb_perm_mic, R.string.onb_recap_off).performScrollTo().assertIsDisplayed()
            permission(R.string.onb_perm_loc, R.string.onb_recap_on).performScrollTo().assertIsDisplayed()
            text(R.string.onb_done).assertIsDisplayed()
            capture("recap-large")
            text(R.string.onb_back).performClick()
            compose.mainClock.advanceTimeBy(900)
            text(R.string.onb_create_title).assertExists()
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-night-xhdpi", fontScale = 1.4f)
    fun keyStepsCanBeBrowsedWithoutSwipingAndResetOnModeChange() = withTutorial(
        content = { KeyTutorialDialog(onDismiss = {}) },
    ) {
        val previous = icon(R.string.tut_previous)
        val next = icon(R.string.tut_next)
        previous.assertIsNotEnabled()
        text(R.string.tut_menu).performClick()
        compose.mainClock.advanceTimeBy(600)
        text(R.string.tut_m1_title).assertExists()
        capture("key-menu-dark", dialog = true)
        repeat(4) {
            next.assertIsDisplayed().performClick()
            compose.mainClock.advanceTimeBy(900)
        }
        next.assertIsNotEnabled()
        text(R.string.tut_m5_title).assertExists()
        previous.performClick()
        compose.mainClock.advanceTimeBy(900)
        text(R.string.tut_m4_title).assertExists()
        text(R.string.tut_regular).performClick()
        compose.mainClock.advanceTimeBy(600)
        previous.assertIsNotEnabled()
        text(R.string.tut_c1_title).assertExists()
    }

    @Test fun ambientActionsStayAvailableWhileReadingWithLargeText() {
        var opened = false
        withTutorial(
            content = { AmbientTutorialDialog(onDismiss = {}, onOpenAmbientSettings = { opened = true }) },
            lucent = false,
        ) {
            text(R.string.tut_ambient_title).assertIsDisplayed()
            val settings = text(R.string.tut_ambient_action)
            settings.assertIsDisplayed()
            capture("ambient-large", dialog = true)
            text(R.string.tut_ambient_note).performScrollTo()
            compose.mainClock.advanceTimeBy(300)
            text(R.string.tut_ambient_note).assertIsDisplayed()
            text(R.string.tut_close).assertIsDisplayed()
            settings.assertIsDisplayed().performClick()
            assertTrue(opened)
        }
    }

    private fun withTutorial(content: @Composable () -> Unit, lucent: Boolean = true, check: () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        try {
            val context = activity.get()
            context.setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            activity.setup()
            Core.init(context)
            Core.prefs.putBoolean(PrefKeys.LUCENT_ENABLED, lucent)
            context.setContent { GlyphWorksTheme { content() } }
            compose.waitForIdle()
            check()
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }
}
