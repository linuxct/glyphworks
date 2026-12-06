package space.linuxct.glyphworks.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.PrefWatch
import space.linuxct.glyphworks.core.Prefs

@Composable
internal fun <T> rememberPref(key: String, prefs: Prefs = Core.prefs, read: (Prefs) -> T): State<T> {
    val state = remember(key, prefs) { mutableStateOf(read(prefs)) }
    DisposableEffect(key, prefs) {
        val watch = PrefWatch(prefs, key, read) { state.value = it }
        watch.start()
        onDispose { watch.stop() }
    }
    return state
}
