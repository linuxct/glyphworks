package space.linuxct.glyphworks.core

/** Observation lasts only while the standalone toy is on the matrix. */
fun interface PlaybackPort {
    fun observe(onText: (String) -> Unit): Cancelable
}

// Priority among simultaneous sessions; Android's own order breaks ties.
internal enum class MediaState(val label: String) {
    PLAYING("Playing"), BUFFERING("Buffering"), CONNECTING("Connecting"), PAUSED("Paused"),
    STOPPED("Stopped"), UNKNOWN("Unavailable"),
}

internal val unavailablePlayback = PlaybackPort { show ->
    show(MediaState.UNKNOWN.label)
    object : Cancelable { override fun cancel() = Unit }
}

/** Single-threaded intersection of two independent lifetimes: system access and toy selection. */
internal class PlaybackConnection<C : Any>(private val open: (C, (String) -> Unit) -> Cancelable?) : PlaybackPort {
    private var service: C? = null
    private var observer: ((String) -> Unit)? = null
    private var subscription: Cancelable? = null

    fun connected(service: C) {
        if (this.service === service) return
        this.service = service
        refresh()
    }

    fun disconnected(service: C) {
        if (this.service !== service) return
        this.service = null
        refresh()
    }

    override fun observe(onText: (String) -> Unit): Cancelable {
        observer = onText
        refresh()
        return object : Cancelable {
            override fun cancel() {
                if (observer !== onText) return
                observer = null
                refresh()
            }
        }
    }

    private fun refresh() {
        subscription?.cancel()
        subscription = null
        val show = observer ?: return
        subscription = service?.let { open(it, show) }
        if (subscription == null) show(MediaState.UNKNOWN.label)
    }
}

internal inline fun <T> playbackText(
    sessions: Iterable<T>, state: (T) -> MediaState, playingText: (T) -> String,
): String {
    var best: MediaState? = null
    for (session in sessions) {
        val current = state(session)
        if (current == MediaState.PLAYING) return playingText(session)
        if (best == null || current < best) best = current
    }
    return best?.label ?: "Nothing playing"
}

/** Bound the strip before rasterizing it; preserve whole code points and both fields. */
internal fun trackField(raw: CharSequence?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val limit = 160
    var end = 0
    var count = 0
    while (end < value.length && count++ < limit) {
        end += Character.charCount(Character.codePointAt(value, end))
    }
    val text = value.subSequence(0, end).toString().replace(whitespace, " ").trimEnd()
    return if (end < value.length) "$text..." else text
}

private val whitespace = Regex("[\\s\\p{Z}]+")

internal fun trackText(title: String?, artist: String?): String = when {
    title != null && artist != null -> "$title - $artist"
    title != null -> title
    artist != null -> "By $artist"
    else -> MediaState.PLAYING.label
}
