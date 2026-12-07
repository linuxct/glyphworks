package space.linuxct.glyphworks.community

import android.app.Application
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.descendants
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import space.linuxct.glyphworks.ui.TurnstileDialog
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import androidx.compose.ui.Modifier

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TurnstileDialogTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun currentBridge(): TurnstileBridge {
        val root = ShadowDialog.getLatestDialog().window!!.decorView as ViewGroup
        val webView = root.descendants.filterIsInstance<WebView>().single()
        return shadowOf(webView).getJavascriptInterface("Android") as TurnstileBridge
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp-notnight-xhdpi")
    fun narrowDialogFitsCompactWidget() = assertWidgetFits(150, 140)

    @Test
    fun phoneDialogFitsNormalWidget() = assertWidgetFits(300, 65)

    private fun assertWidgetFits(width: Int, height: Int) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        activity.setup()
        try {
            activity.get().setContent {
                PageBackdrop(Modifier) { MaterialTheme { TurnstileDialog(SITE_KEY, "https://gallery.example/") {} } }
            }
            compose.onNodeWithTag("turnstile").assertWidthIsAtLeast(width.dp).assertHeightIsAtLeast(height.dp)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test fun failedChallengeCanBeRetriedWithoutCompletingThePendingWrite() {
        val results = mutableListOf<String?>()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        activity.setup()
        try {
            activity.get().setContent {
                MaterialTheme { TurnstileDialog(SITE_KEY, "https://gallery.example/") { results.add(it) } }
            }
            val failedAttempt = compose.runOnIdle { currentBridge() }
            failedAttempt.onError("110200")
            compose.onNodeWithText("110200", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Try again").performClick()
            val retry = compose.runOnIdle { currentBridge() }
            failedAttempt.onToken("stale")
            retry.onToken("new+opaque/token=")
            compose.runOnIdle { assertEquals(listOf("new+opaque/token="), results) }
        } finally {
            activity.pause().stop().destroy()
        }
    }
}
