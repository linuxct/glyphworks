package space.linuxct.glyphworks.review

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.R
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w320dp-h460dp-notnight-xhdpi", fontScale = 1.8f)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewDialogTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun smallScreenCanReadThePromptAndDeclineFutureReminders() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val choices = mutableListOf<String>()
        fun capture(page: String) {
            val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            val output = File("build/reports/review/$page.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        try {
            activity.get().setContent {
                MaterialTheme {
                    ReviewDialog(
                        onDismiss = { choices.add("later") },
                        onNever = { choices.add("never") },
                        onReview = { choices.add("review") },
                    )
                }
            }
            compose.onNodeWithText(app.getString(R.string.review_title)).assertIsDisplayed()
            capture("prompt-large-text")
            for (id in listOf(R.string.review_body, R.string.review_leave, R.string.review_not_now, R.string.review_never)) {
                compose.onNodeWithText(app.getString(id)).performScrollTo().assertIsDisplayed()
            }
            capture("choices-large-text")
            compose.onNodeWithText(app.getString(R.string.review_never)).performClick()
            assertEquals(listOf("never"), choices)
        } finally {
            activity.close()
        }
    }
}
