package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import android.view.PixelCopy
import android.view.WindowManager.LayoutParams
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PopupMenuBackdropTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun timeoutMenuBlursItsDialogAndKeepsLabelsOpaqueAndSharp() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val prefs = AndroidPrefs(activity.get())
            // Deliberately translucent token, as in the Lucent scheme from the reported screenshot.
            val scheme = lightColorScheme(surfaceContainerHigh = Color.White.copy(alpha = 0.65f))
            activity.get().setContent {
                MaterialTheme(colorScheme = scheme) {
                    MotionDialog(onDismiss = {}, fullScreen = true) {
                        Surface(Modifier.fillMaxSize()) {
                            Column {
                                Canvas(Modifier.fillMaxWidth().height(64.dp).testTag("dialog-edge")) {
                                    drawRect(Color.Black)
                                    drawRect(Color.White, topLeft = Offset((size.width.toInt() / 2).toFloat(), 0f))
                                }
                                ToyTimeoutRow(prefs)
                            }
                        }
                    }
                }
            }
            // Capture the dialog itself (not a composited screenshot): a popup tint cannot soften
            // this edge. When the menu closes it must restore the still-open dialog, not the page.
            fun edgeContrast(): Int {
                val image = compose.onNodeWithTag("dialog-edge").captureToImage().asAndroidBitmap()
                fun red(x: Int) = android.graphics.Color.red(image.getPixel(x, image.height / 2))
                return red(image.width / 2 + 2) - red(image.width / 2 - 2)
            }
            assertTrue(edgeContrast() > 160)
            compose.onNodeWithText("Turn off inactive toys").performClick()
            assertTrue("Backdrop is still sharp inside the dialog", edgeContrast() < 80)

            val popup = WindowInspector.getGlobalWindowViews().single {
                (it.layoutParams as? LayoutParams)?.type == LayoutParams.TYPE_APPLICATION_SUB_PANEL
            }
            val params = popup.layoutParams as LayoutParams
            assertTrue("The sub-panel must request compositor blur", params.flags and LayoutParams.FLAG_BLUR_BEHIND != 0)
            assertTrue(params.blurBehindRadius > 0)
            // Robolectric has no cross-window compositor. Read the popup's own ARGB plane to catch
            // translucent rows even when a composited screenshot happens to have a white backdrop.
            val image = Bitmap.createBitmap(popup.width, popup.height, Bitmap.Config.ARGB_8888)
            val copy = PixelCopy.Request.Builder.ofWindow(popup)
                .setSourceRect(android.graphics.Rect(0, 0, image.width, image.height))
                .setDestinationBitmap(image)
                .build()
            PixelCopy.request(copy, Runnable::run) { assertEquals(PixelCopy.SUCCESS, it.status) }
            val file = File("build/reports/selector/timeout-menu-in-dialog.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // The broad blank area of the rows must be opaque. Across a foreground glyph there
            // should still be a sharp transition; blurring the menu itself fails this assertion.
            val row = IntArray(image.width)
            var maxTextEdge = 0
            for (y in image.height / 8 until image.height * 7 / 8) {
                image.getPixels(row, 0, row.size, 0, y, row.size, 1)
                for (x in image.width / 10 until image.width * 9 / 10) {
                    val pixel = row[x]
                    assertEquals(255, android.graphics.Color.alpha(pixel))
                    val next = row[x + 1]
                    val delta = kotlin.math.abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(next))
                    maxTextEdge = maxOf(maxTextEdge, delta)
                }
            }
            assertTrue("Foreground labels were blurred away: $maxTextEdge", maxTextEdge > 100)
            compose.onNodeWithText("10 seconds").performClick()
            assertTrue("Dialog was not restored", edgeContrast() > 160)
        } finally {
            activity.close()
        }
    }
}
