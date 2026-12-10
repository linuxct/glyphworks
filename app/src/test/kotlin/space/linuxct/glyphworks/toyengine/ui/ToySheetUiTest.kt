package space.linuxct.glyphworks.toyengine.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w800dp-h933dp-notnight-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToySheetUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var activity: ActivityController<ComponentActivity>? = null

    @After fun tearDown() { activity?.pause()?.stop()?.destroy() }

    @Test fun centersHandleAboveFullHeightSheetOnWideDisplay() {
        showSheet(fraction = 1f)
        assertCenteredHandle()
    }

    @Test fun centersHandleAboveShorterSheetAndTappingItClosesTheSheet() {
        showSheet(fraction = 0.8f)
        assertCenteredHandle()

        compose.onNode(handleMatcher).performTouchInput { click() }
        compose.onNodeWithTag("toy-sheet").assertDoesNotExist()
    }

    private val handleMatcher = hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)

    private fun showSheet(fraction: Float) {
        val visible = mutableStateOf(true)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        controller.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        controller.setup()
        activity = controller
        controller.get().setContent {
            MaterialTheme {
                if (visible.value) {
                    ToySheet(onDismiss = { visible.value = false }, fraction = fraction) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    private fun assertCenteredHandle() {
        val body = compose.onNodeWithTag("toy-sheet").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val handle = compose.onNode(handleMatcher).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Only the handle should be tappable across the top of the sheet", handle.width < body.width)
        assertTrue("The handle should sit above the sheet content", handle.bottom <= body.top)
        assertEquals("Handle and sheet content should share a horizontal center", body.center.x, handle.center.x, 1f)
    }
}
