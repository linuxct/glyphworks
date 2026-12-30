package space.linuxct.glyphworks.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.resetCoreAfterTest

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeviceLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    @After fun resetCore() = resetCoreAfterTest()

    private fun launch(model: String, hasNothingFeature: Boolean, check: (MainActivity) -> Unit) {
        ShadowBuild.setModel(model)
        // MainActivity uses its display on start. Give it a visual context as Android does.
        val key = "robolectric.createActivityContexts"
        val previous = System.setProperty(key, "true")
        try {
            Robolectric.buildActivity(MainActivity::class.java).use { controller ->
                val activity = controller.get()
                shadowOf(activity.packageManager).setSystemFeature("com.nothing.feature", hasNothingFeature)
                controller.setup()
                check(activity)
            }
        } finally {
            if (previous == null) System.clearProperty(key) else System.setProperty(key, previous)
        }
    }

    @Test fun `Phone 3 on a ROM without the store feature reaches onboarding`() {
        launch("A024", hasNothingFeature = false) { activity ->
            assertEquals(OnboardingActivity::class.java.name, shadowOf(activity).nextStartedActivity?.component?.className)
        }
    }

    @Test fun `stock Phone 4a Pro reaches onboarding`() {
        launch("A069P", hasNothingFeature = true) { activity ->
            assertEquals(OnboardingActivity::class.java.name, shadowOf(activity).nextStartedActivity?.component?.className)
        }
    }

    @Test fun `a Nothing phone without a matrix is still rejected`() {
        launch("A065", hasNothingFeature = true) { activity ->
            compose.onNodeWithText(activity.getString(R.string.unsupported_title)).assertIsDisplayed()
        }
    }
}
