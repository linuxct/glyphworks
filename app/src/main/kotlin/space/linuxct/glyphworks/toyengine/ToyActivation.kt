package space.linuxct.glyphworks.toyengine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.FeedKind
import space.linuxct.glyphworks.core.Prefs

/** Physical keys and automation can select a toy without going through a Compose button.
 * Hold that choice until the foreground UI has reviewed this copy's current declaration. */
internal class ToyActivation(
    private val prefs: Prefs,
    private val load: (String) -> ToyStore.Entry?,
    private val onBackgroundRequest: () -> Unit,
) {
    class Request(val entry: ToyStore.Entry, val once: Boolean)
    private val waiting = MutableStateFlow<Request?>(null)
    val pending = waiting.asStateFlow()

    fun canSelect(id: String, once: Boolean): Boolean {
        if (FeedIds.kindOf(id) == FeedKind.TOY) {
            val entry = load(FeedIds.rawId(id)) ?: return false
            val sources = ToyRequests.from(entry.toy)
            if (sources.needsConsent && !ToyAccess.allowed(prefs, entry.id, sources)) {
                waiting.value = Request(entry, once)
                if (waiting.subscriptionCount.value == 0) onBackgroundRequest()
                return false
            }
        }
        waiting.value = null
        return true
    }

    fun dismiss(request: Request) = waiting.compareAndSet(request, null)
}
