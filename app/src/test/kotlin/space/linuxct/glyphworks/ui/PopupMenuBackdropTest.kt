package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager.LayoutParams
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.util.AndroidPrefs
import java.io.File
import kotlin.math.abs

private fun menuWindow() = WindowInspector.getGlobalWindowViews().singleOrNull {
    (it.layoutParams as? LayoutParams)?.type == LayoutParams.TYPE_APPLICATION_SUB_PANEL &&
        it.isShown && it.width > 0 && it.height > 0
}

internal fun View.captureMenuPixels(): Bitmap {
    val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val copy = PixelCopy.Request.Builder.ofWindow(this)
        .setSourceRect(android.graphics.Rect(0, 0, width, height))
        .setDestinationBitmap(image)
        .build()
    PixelCopy.request(copy, Runnable::run) { assertEquals(PixelCopy.SUCCESS, it.status) }
    return image
}

/** Find a genuinely translucent animation frame, independent of the spring's duration. */
internal fun movingMenuFrame(advance: () -> Unit): Bitmap {
    repeat(24) {
        advance()
        val image = menuWindow()?.captureMenuPixels() ?: return@repeat
        val opacity = android.graphics.Color.alpha(image.getPixel(image.width / 2, image.height / 2))
        if (opacity in 40..235) return image
    }
    throw AssertionError("No visible, partially faded popup frame")
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PopupMenuBackdropTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun timeoutMenuAnimatesItsOwnFrostAndLabelsOverASharpDialog() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val prefs = AndroidPrefs(activity.get())
            // Deliberately translucent token, as in the Lucent scheme from the reported screenshot.
            val scheme = lightColorScheme(surfaceContainerHigh = Color.White.copy(alpha = 0.65f))
            activity.get().setContent {
                MaterialTheme(colorScheme = scheme) {
                    MotionDialog(onDismiss = {}, edgeToEdge = true) {
                        Surface(Modifier.fillMaxSize()) {
                            Box {
                                Canvas(Modifier.fillMaxSize().testTag("dialog-edge")) {
                                    drawRect(Color.Black)
                                    for (x in 0 until size.width.toInt() step 24) {
                                        drawRect(Color.White, Offset(x.toFloat(), 0f), Size(12f, size.height))
                                    }
                                }
                                ToyTimeoutRow(prefs)
                            }
                        }
                    }
                }
            }
            val canvas = compose.onNodeWithTag("dialog-edge")
            val origin = canvas.fetchSemanticsNode().positionOnScreen
            fun assertSharpParent() {
                val popup = requireNotNull(menuWindow())
                val location = IntArray(2).also(popup::getLocationOnScreen)
                val left = location[0] - origin.x.toInt()
                val y = location[1] - origin.y.toInt() + popup.height / 2
                val parent = canvas.captureToImage().asAndroidBitmap()
                fun stripeContrast(x: Int): Int {
                    val reds = (x until x + 24).map { android.graphics.Color.red(parent.getPixel(it, y)) }
                    return reds.max() - reds.min()
                }
                assertTrue("Independent blur under the popup", stripeContrast(left + popup.width / 2) > 200)
                val outside = if (left >= 32) left - 32 else left + popup.width + 8
                assertTrue("Blur alongside the popup", stripeContrast(outside) > 200)
            }
            fun assertLabelsVisible(image: Bitmap) {
                val row = IntArray(image.width)
                val opacity = android.graphics.Color.alpha(image.getPixel(image.width / 2, image.height / 2))
                var edge = 0
                for (y in image.height / 6 until image.height * 5 / 6) {
                    image.getPixels(row, 0, row.size, 0, y, row.size, 1)
                    for (x in image.width / 10 until image.width * 9 / 10) {
                        // Ignore the outer silhouette: look for glyph edges on the actual surface.
                        if (android.graphics.Color.alpha(row[x]) != opacity ||
                            android.graphics.Color.alpha(row[x + 1]) != opacity) continue
                        edge = maxOf(edge, abs(android.graphics.Color.red(row[x]) -
                            android.graphics.Color.red(row[x + 1])))
                    }
                }
                assertTrue("Backdrop visible without legible menu labels: $edge", edge > 90)
            }
            fun captureTransition() = movingMenuFrame {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }

            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Turn off inactive toys").performClick()
            assertLabelsVisible(captureTransition())
            assertSharpParent()
            compose.mainClock.autoAdvance = true
            compose.onNodeWithText("10 seconds").assertExists()
            assertSharpParent()
            val image = requireNotNull(menuWindow()).captureMenuPixels()
            val file = File("build/reports/selector/timeout-menu-in-dialog.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val betweenRows = image.height * 2 / 5
            // Alternating narrow black/white stripes blur to grey; white at 86% over that is
            // about 237. An opaque white fallback or a translucent tint without a sample fails.
            for (x in image.width / 4 until image.width * 3 / 4) {
                val pixel = image.getPixel(x, betweenRows)
                assertEquals("Sharp content can bleed through the menu", 255, android.graphics.Color.alpha(pixel))
                assertTrue("Incorrect blurred sample at x=$x", android.graphics.Color.red(pixel) in 231..246)
            }
            assertTrue("Rectangular fill outside menu", android.graphics.Color.alpha(image.getPixel(0, 0)) < 20)
            assertLabelsVisible(image)

            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("10 seconds").performClick()
            assertLabelsVisible(captureTransition())
            assertSharpParent()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertTrue("Popup survived its exit animation", menuWindow() == null)
        } finally {
            activity.close()
        }
    }
}
