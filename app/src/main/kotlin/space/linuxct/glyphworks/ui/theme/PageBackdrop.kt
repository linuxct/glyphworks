package space.linuxct.glyphworks.ui.theme

import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

private val FrostRadius = 16.dp
private class WindowBackdrop {
    var readers by mutableIntStateOf(0)
    var modals by mutableIntStateOf(0)
    var window by mutableStateOf<View?>(null)
    var bounds by mutableStateOf<IntRect?>(null)
    var scene by mutableStateOf<GraphicsLayer?>(null)
}
private val LocalBackdrop = staticCompositionLocalOf<WindowBackdrop?> { null }

@Composable
internal fun backdropTintAlpha(): Float = if (LocalBackdrop.current != null) LUCENT_OVERLAY_ALPHA else 1f

/** Paint the whole popup surface inside its animation, never a separate patch in the parent. */
@Composable
internal fun Modifier.boundedBackdrop(shape: Shape, tint: Color = dialogSurface()): Modifier {
    val host = LocalBackdrop.current
    val base = tint.copy(alpha = 1f)
    if (host == null || tint.alpha == 1f) return background(base, shape)
    // Material keeps the anchor composed while the actual popup enters and exits.
    return composed {
        var origin by remember(host) { mutableStateOf<IntOffset?>(null) }
        DisposableEffect(host) {
            host.readers++
            onDispose { host.readers-- }
        }
        val source = host.window
        val target = LocalView.current
        if (source != null && source !== target.rootView) {
            DisposableEffect(source, target) {
                // A scrolling child may redraw its own RenderNode without re-recording the
                // host. Submit the updated tree in the popup window as well. A same-window
                // callout shares its host's frame already and must not wake itself.
                val observer = source.viewTreeObserver
                val listener = ViewTreeObserver.OnDrawListener(target::postInvalidateOnAnimation)
                observer.addOnDrawListener(listener)
                onDispose { if (observer.isAlive) observer.removeOnDrawListener(listener) }
            }
        }
        Modifier.onLayoutRectChanged(0, 0) { origin = it.boundsInScreen.topLeft }
            .clip(shape).drawWithCache {
                val radius = FrostRadius.toPx()
                val padding = ceil(3 * radius).toInt()
                val frost = obtainGraphicsLayer().apply {
                    renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                    clip = true
                }
                onDrawBehind {
                    // The recorded scene can itself be translucent (e.g. inside a dialog).
                    // Never let sharp pixels from the real window show through the blur.
                    drawRect(base)
                    val page = host.scene ?: return@onDrawBehind
                    val popupOrigin = origin ?: return@onDrawBehind
                    val offset = popupOrigin - (host.bounds?.topLeft ?: return@onDrawBehind)
                    val left = maxOf(0, offset.x - padding)
                    val top = maxOf(0, offset.y - padding)
                    val right = minOf(page.size.width, offset.x + size.width.roundToInt() + padding)
                    val bottom = minOf(page.size.height, offset.y + size.height.roundToInt() + padding)
                    if (right <= left || bottom <= top) return@onDrawBehind
                    frost.record(IntSize(right - left, bottom - top)) {
                        translate(-left.toFloat(), -top.toFloat()) { drawLayer(page) }
                    }
                    translate((left - offset.x).toFloat(), (top - offset.y).toFloat()) { drawLayer(frost) }
                    drawRect(tint)
                }
            }
    }
}

@Composable
internal fun PageBackdrop(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    BackdropHost { backdrop -> Box(backdrop.then(modifier), content = content) }
}

@Composable
internal fun BackdropHost(content: @Composable (Modifier) -> Unit) {
    val host = remember { WindowBackdrop() }
    val modifier = if (host.readers == 0) Modifier else Modifier.recordScene(host)
    CompositionLocalProvider(LocalBackdrop provides host) {
        content(if (host.modals > 0) modifier.blur(FrostRadius) else modifier)
    }
}

// Materialize in the host's actual window, which can differ from the composable creating it.
private fun Modifier.recordScene(host: WindowBackdrop): Modifier = composed {
    val page = rememberGraphicsLayer()
    val window = LocalView.current.rootView
    DisposableEffect(host, window) {
        host.window = window
        onDispose {
            host.scene = null
            host.window = null
            host.bounds = null
        }
    }
    Modifier.onLayoutRectChanged(0, 0) { host.bounds = it.boundsInScreen }
        .drawWithContent {
            page.record { this@drawWithContent.drawContent() }
            host.scene = page
            drawLayer(page)
        }
}

/** Modal cards, sheets and full-screen dialogs all obscure interaction with their entire host. */
@Composable
internal fun DialogBackdropBlur() {
    val host = LocalBackdrop.current ?: return
    DisposableEffect(host) {
        host.modals++
        onDispose { host.modals-- }
    }
}
