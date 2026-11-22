package space.linuxct.glyphworks.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Compose has no backdrop filter, so frosting an overlay means keeping a copy of the page and
 * redrawing it blurred underneath. [recordBackdrop] takes the copy, [backdropBlur] spends it.
 */
@Stable
internal class Backdrop internal constructor(
    internal val content: GraphicsLayer,
    internal val blurred: GraphicsLayer,
) {
    // Written and read inside the draw phase, so plain vars: state here would loop recomposition.
    internal var captured = IntSize.Zero
    internal var origin = Offset.Zero
}

@Composable
internal fun rememberBackdrop(): Backdrop {
    val content = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    return remember(content, blurred) { Backdrop(content, blurred) }
}

internal fun Modifier.recordBackdrop(backdrop: Backdrop): Modifier = onGloballyPositioned {
    backdrop.origin = it.positionInRoot()
}.drawWithContent {
    backdrop.content.record { this@drawWithContent.drawContent() }
    backdrop.captured = IntSize(size.width.toInt(), size.height.toInt())
    drawLayer(backdrop.content)
}

/**
 * Clip before this so the frost keeps the caller's shape. [version] is read during the draw to
 * subscribe it to the page moving; without that the blur would freeze on the first frame.
 */
@Composable
internal fun Modifier.backdropBlur(
    backdrop: Backdrop,
    radius: Dp,
    version: () -> Int,
): Modifier {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val px = with(LocalDensity.current) { radius.toPx() }
    val effect = remember(px) { BlurEffect(px, px, TileMode.Clamp) }
    val bleed = ceil(3f * px).toInt()
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawBehind {
            version()
            val captured = backdrop.captured
            if (captured.width == 0 || captured.height == 0) return@drawBehind
            val local = origin - backdrop.origin
            // Blur only the pill footprint plus the samples its kernel needs, rather than
            // rasterizing the entire page every time content moves behind the pill.
            val left = (floor(local.x).toInt() - bleed).coerceAtLeast(0)
            val top = (floor(local.y).toInt() - bleed).coerceAtLeast(0)
            val right = (ceil(local.x + size.width).toInt() + bleed).coerceAtMost(captured.width)
            val bottom = (ceil(local.y + size.height).toInt() + bleed).coerceAtMost(captured.height)
            if (right <= left || bottom <= top) return@drawBehind
            backdrop.blurred.renderEffect = effect
            backdrop.blurred.record(IntSize(right - left, bottom - top)) {
                translate(-left.toFloat(), -top.toFloat()) { drawLayer(backdrop.content) }
            }
            translate(left - local.x, top - local.y) { drawLayer(backdrop.blurred) }
        }
}

/** A soft edge glint, not an outline of constant color around the glass. */
internal fun Modifier.lucentPillGlass(tint: Color, rim: Color): Modifier = drawWithCache {
    val stroke = Stroke(0.75.dp.toPx())
    val inset = stroke.width / 2f
    val edge = Brush.linearGradient(
        0f to rim,
        0.45f to rim.copy(alpha = rim.alpha * 0.28f),
        0.72f to Color.White.copy(alpha = 0.045f),
        1f to rim.copy(alpha = rim.alpha * 0.62f),
    )
    onDrawBehind {
        drawRect(tint)
        drawRoundRect(
            edge,
            topLeft = Offset(inset, inset),
            size = Size(size.width - stroke.width, size.height - stroke.width),
            cornerRadius = CornerRadius(size.height / 2f - inset),
            style = stroke,
        )
    }
}
