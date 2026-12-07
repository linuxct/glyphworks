package space.linuxct.glyphworks.core

interface Cancelable {
    fun cancel()
}

/** All render work runs on one background thread. Callers from elsewhere hop in with [run]. */
interface RenderScheduler {
    fun setTicker(intervalMs: Long, tick: () -> Unit)
    fun clearTicker()
    fun postDelayed(delayMs: Long, action: () -> Unit): Cancelable
    /** A user-selected output deadline counts time asleep, unlike animation callbacks. */
    fun postIdleDeadline(delayMs: Long, action: () -> Unit): Cancelable = postDelayed(delayMs, action)
    fun run(action: () -> Unit)
}

class ScreenContext(
    val size: Int,
    val prefs: Prefs,
    val ports: Ports,
    val scheduler: RenderScheduler,
    private val sink: (IntArray) -> Unit,
) {
    fun pushFrame(frame: IntArray) = sink(frame)
}

interface GlyphScreen {
    val id: String
    val interactive: Boolean

    /** Take [Events.CHANGE] on the first press, before the multi-press window can tell it apart. */
    val instantAction: Boolean get() = false

    /**
     * True while this screen wants every Essential Key press for itself (a game). The router then
     * sends short presses straight to the screen and leaves the multi-click shortcuts alone;
     * changing screen takes two long presses. May be read from any thread.
     */
    val capturesKey: Boolean get() = false

    /** Previews press once after starting, for screens that wait for a press to show anything. */
    val demoPressOnStart: Boolean get() = false

    fun onActivate(ctx: ScreenContext)
    fun onDeactivate()
    fun onEvent(event: String) {}
}
