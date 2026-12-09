package space.linuxct.glyphworks.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp

private val LocalModalCount = staticCompositionLocalOf<MutableIntState?> { null }

internal fun Modifier.modalBackdrop(covered: Boolean): Modifier = if (covered) blur(16.dp) else this

/** Covers the header, scrollable page and floating navigation. Dialogs draw in separate windows. */
@Composable
internal fun PageBackdrop(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    BackdropHost { backdrop -> Box(modifier.then(backdrop), content = content) }
}

/** Place [content]'s modifier on the surface of this window. A nested window gets its own host. */
@Composable
internal fun BackdropHost(content: @Composable (Modifier) -> Unit) {
    val count = remember { mutableIntStateOf(0) }
    CompositionLocalProvider(LocalModalCount provides count) {
        content(Modifier.modalBackdrop(count.intValue > 0))
    }
}

@Composable
internal fun DialogBackdropBlur() {
    val count = LocalModalCount.current ?: return
    DisposableEffect(count) {
        count.intValue++
        onDispose { count.intValue-- }
    }
}
