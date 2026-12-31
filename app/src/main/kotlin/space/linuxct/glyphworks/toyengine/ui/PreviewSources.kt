package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.LifecycleResumeEffect
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.toyengine.LiveToyData
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyAccess
import space.linuxct.glyphworks.toyengine.ToyData
import space.linuxct.glyphworks.toyengine.ToyParseException
import space.linuxct.glyphworks.toyengine.ToyRequests
import space.linuxct.glyphworks.ui.rememberPref

/** An editor, its value sheet and its chat header share one foreground subscription. */
internal class PreviewSources(private val id: String, private val requests: ToyRequests, private val provider: LiveToyData) {
    var session by mutableStateOf<LiveToyData.Session?>(null)
        private set
    private var viewers = 0

    fun attach() {
        if (++viewers == 1) session = provider.openPreview(id, requests)
    }

    fun detach() {
        if (--viewers == 0) {
            session?.close()
            session = null
        }
    }
}

private val LocalPreviewSources = staticCompositionLocalOf<PreviewSources?> { null }

/** Only installed toys have an owner. Tutorials, shared thumbnails and model tools have none. */
@Composable
internal fun ToyPreviewSources(
    id: String,
    holder: EditorHolder,
    provider: LiveToyData? = null,
    content: @Composable () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE") val revision = holder.rev
    val owner = rememberPreviewSources(id, holder.state.toy, provider)
    CompositionLocalProvider(LocalPreviewSources provides owner, content = content)
}

@Composable
internal fun rememberPreviewSources(id: String, toy: Toy, provider: LiveToyData? = null): PreviewSources? {
    val requests = remember(toy.code) {
        if ("system_read" !in toy.code && "web_json" !in toy.code) null
        else try { ToyRequests.from(toy) } catch (_: ToyParseException) { null }
    } ?: return null
    if (requests.keys.isEmpty() && requests.feeds.isEmpty()) return null
    val service = provider ?: Core.liveToyData
    return key(id, requests.keys, requests.feeds) {
        val granted by rememberPref(ToyAccess.key(id), service.prefs) { ToyAccess.permitted(it, id, requests) }
        remember(service, granted) { granted?.let { PreviewSources(id, it, service) } }
    }
}

@Composable
internal fun rememberPreviewSession(owner: PreviewSources? = LocalPreviewSources.current): LiveToyData.Session? {
    if (owner == null) return null
    LifecycleResumeEffect(owner) {
        owner.attach()
        onPauseOrDispose { owner.detach() }
    }
    return owner.session
}

/** Read immediately on tick. Re-run startup once the first replies arrive, even
 * for a frozen stage or a toy that only looks at its sources in on_start. */
@Composable
internal fun rememberPreviewData(live: LiveToyData.Session?): ToyData? {
    if (live == null) return null
    var data by remember(live) { mutableStateOf(live.previewData()) }
    LaunchedEffect(live) {
        live.awaitFirstValues()
        data = live.previewData()
    }
    return data
}
