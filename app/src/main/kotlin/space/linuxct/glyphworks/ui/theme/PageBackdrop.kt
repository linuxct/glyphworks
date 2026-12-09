package space.linuxct.glyphworks.ui.theme

import android.view.View
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.ceil

private val FrostRadius = 16.dp
private class WindowBackdrop {
    var modals by mutableIntStateOf(0)
    var window by mutableStateOf<Window?>(null)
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
        val source = host.window
        val target = LocalView.current
        if (source == null || target.rootView === source.decorView) return@composed Modifier.background(base, shape)
        val drawDensity = LocalDensity.current
        val radius = with(drawDensity) { FrostRadius.toPx() }
        val sample = remember(source, target, radius) { PopupWindowSample(source, target, ceil(3 * radius).toInt()) }
        DisposableEffect(sample) {
            sample.start()
            onDispose { sample.stop() }
        }
        var origin by remember(sample) { mutableStateOf(IntOffset.Zero) }
        val frost = rememberGraphicsLayer()
        val effect = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
        Modifier.onLayoutRectChanged(0, 0) {
            origin = it.boundsInScreen.topLeft
            sample.placementChanged()
        }.clip(shape).drawWithCache {
            val frame = sample.frame
            if (frame != null) {
                frost.renderEffect = effect
                frost.clip = true
                frost.record(drawDensity, layoutDirection, frame.area.size) { drawImage(frame.image) }
            }
            onDrawBehind {
                // A translucent dialog window can contribute transparent pixels. Cover sharp
                // real content even on the first frame or if the parent surface goes away.
                drawRect(base)
                if (frame != null) {
                    val offset = frame.area.topLeft - origin
                    translate(offset.x.toFloat(), offset.y.toFloat()) { drawLayer(frost) }
                }
                drawRect(tint)
            }
        }
    }
}

/** For a reader drawn after (and outside) a recorded sibling in the same window. */
@Composable
internal fun Modifier.inlineBackdrop(shape: Shape, backdrop: Backdrop): Modifier {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
    return clip(shape).background(base).backdropBlur(backdrop, FrostRadius)
        .background(base.copy(alpha = LUCENT_OVERLAY_ALPHA))
}

@Composable
internal fun PageBackdrop(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    BackdropHost { backdrop -> Box(backdrop.then(modifier), content = content) }
}

@Composable
internal fun BackdropHost(content: @Composable (Modifier) -> Unit) {
    val host = remember { WindowBackdrop() }
    CompositionLocalProvider(LocalBackdrop provides host) {
        content(Modifier.presentBackdrop(host))
    }
}

// Materialize in the host's actual window, which can differ from the composable creating it.
private fun Modifier.presentBackdrop(host: WindowBackdrop): Modifier = composed {
    val view = LocalView.current
    val activityWindow = LocalActivity.current?.window
    val window = remember(view, activityWindow) { view.backdropWindow(activityWindow) }
    DisposableEffect(host, window) {
        host.window = window
        onDispose { host.window = null }
    }
    val radius = with(LocalDensity.current) { FrostRadius.toPx() }
    val effect = remember(radius) { BlurEffect(radius, radius, TileMode.Clamp) }
    // Keep this boundary fixed across all reader lifetimes. A modal changes only the effect
    // on its parent presentation, never the tree being recorded by an outgoing menu.
    Modifier.graphicsLayer {
        clip = host.modals > 0
        renderEffect = if (clip) effect else null
    }
}

private fun View.backdropWindow(activityWindow: Window?): Window? {
    var ancestor = parent
    while (ancestor != null) {
        if (ancestor is DialogWindowProvider) return ancestor.window
        ancestor = ancestor.parent
    }
    return activityWindow?.takeIf { rootView === it.decorView }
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
