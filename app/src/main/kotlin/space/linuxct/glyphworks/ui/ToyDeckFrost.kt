package space.linuxct.glyphworks.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Frost only this card's ink and face, not the rounded silhouette, ripple, or anything behind it. */
@Composable
internal fun Modifier.lucentToyDeckFace(
    face: Color,
    page: Color,
    accent: Color,
    cornerRadius: Dp,
    visualSlot: () -> Float,
): Modifier {
    val radius = with(LocalDensity.current) { 5.dp.toPx() }
    val blur = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    val sharp = rememberGraphicsLayer()
    val frosted = rememberGraphicsLayer()
    val left = rememberGraphicsLayer()
    val right = rememberGraphicsLayer()
    return drawWithCache {
        val stroke = Stroke(1.5.dp.toPx())
        val inset = stroke.width / 2f
        val corner = CornerRadius(cornerRadius.toPx() - inset)
        val rimSize = Size(size.width - stroke.width, size.height - stroke.width)
        val rimOrigin = Offset(inset, inset)
        val clearSide = Color.Black.copy(alpha = 0.32f)
        val leftMask = Brush.horizontalGradient(listOf(Color.Black, clearSide))
        val rightMask = Brush.horizontalGradient(listOf(clearSide, Color.Black))
        val veil = page.copy(alpha = 0.38f)
        frosted.renderEffect = blur
        left.compositingStrategy = CompositingStrategy.Offscreen
        right.compositingStrategy = CompositingStrategy.Offscreen
        var blurRecorded = false
        var leftRecorded = false
        var rightRecorded = false
        onDrawWithContent {
            drawContent()
            val slot = visualSlot()
            val haze = (abs(slot) / 1.25f).coerceAtMost(1f)
            if (haze > 0f) {
                // Keep the display lists and blur kernel stable during a drag; only the
                // weight of the masked blur changes. The sharp pass is always opaque.
                if (!blurRecorded) {
                    frosted.record { drawLayer(sharp) }
                    blurRecorded = true
                }
                val outerLeft = slot < 0f
                val overlay = if (outerLeft) left else right
                if (if (outerLeft) !leftRecorded else !rightRecorded) {
                    overlay.record {
                        drawLayer(frosted)
                        drawRect(veil)
                        drawRect(if (outerLeft) leftMask else rightMask, blendMode = BlendMode.DstIn)
                    }
                    if (outerLeft) leftRecorded = true else rightRecorded = true
                }
                overlay.alpha = haze
                drawLayer(overlay)
            }
            val focus = (1f - abs(slot)).coerceAtLeast(0f)
            if (focus > 0f) {
                drawRoundRect(accent.copy(alpha = 0.72f * focus), rimOrigin, rimSize, corner, style = stroke)
            }
        }
    }.graphicsLayer().drawWithContent {
        sharp.record { this@drawWithContent.drawContent() }
        drawLayer(sharp)
    }.background(face)
}
