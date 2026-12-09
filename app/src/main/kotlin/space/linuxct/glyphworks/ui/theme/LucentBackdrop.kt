package space.linuxct.glyphworks.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor

/**
 * A same-window reader can reference a sibling's display list directly. The recorded subtree
 * must not include any reader of this source.
 */
@Stable
internal class Backdrop internal constructor(
    internal val content: GraphicsLayer,
) {
    internal var origin by mutableStateOf(Offset.Zero)
    internal var captured by mutableStateOf(IntSize.Zero)
}

@Composable
internal fun rememberBackdrop(): Backdrop {
    val content = rememberGraphicsLayer()
    return remember(content) { Backdrop(content) }
}

internal fun Modifier.recordBackdrop(backdrop: Backdrop): Modifier = onGloballyPositioned {
    backdrop.origin = it.positionInRoot()
}.layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    layout(child.width, child.height) {
        // Compose owns the recording and invalidation of this subtree. Never replay a
        // drawContent callback captured from a different DrawModifier's recording pass.
        child.placeWithLayer(0, 0, backdrop.content)
        backdrop.captured = IntSize(child.width, child.height)
    }
}

/**
 * Clip before this so the frost keeps the caller's shape. Each reader owns its own crop;
 * child display-list updates reach it through the placed layer without a frame tick.
 */
@Composable
internal fun Modifier.backdropBlur(
    backdrop: Backdrop,
    radius: Dp,
): Modifier {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val blurred = rememberGraphicsLayer()
    val drawDensity = LocalDensity.current
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithCache {
            val px = radius.toPx()
            val bleed = ceil(3f * px).toInt()
            blurred.renderEffect = BlurEffect(px, px, TileMode.Clamp)
            val captured = backdrop.captured
            val local = origin - backdrop.origin
            // Blur only the pill footprint plus the samples its kernel needs, rather than
            // rasterizing the entire page every time content moves behind the pill.
            val left = (floor(local.x).toInt() - bleed).coerceAtLeast(0)
            val top = (floor(local.y).toInt() - bleed).coerceAtLeast(0)
            val right = (ceil(local.x + size.width).toInt() + bleed).coerceAtMost(captured.width)
            val bottom = (ceil(local.y + size.height).toInt() + bleed).coerceAtMost(captured.height)
            if (right <= left || bottom <= top) return@drawWithCache onDrawBehind {}
            blurred.record(drawDensity, layoutDirection, IntSize(right - left, bottom - top)) {
                translate(-left.toFloat(), -top.toFloat()) { drawLayer(backdrop.content) }
            }
            onDrawBehind {
                translate(left - local.x, top - local.y) { drawLayer(blurred) }
            }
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
