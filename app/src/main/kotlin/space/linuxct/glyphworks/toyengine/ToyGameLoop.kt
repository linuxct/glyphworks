package space.linuxct.glyphworks.toyengine

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The one dedicated game-loop thread. Button presses, ticks and loop steps all run here, so the
 * runtime never races. Other threads only [post] work; nothing else touches the runtime.
 */
class ToyGameLoop(private val runtime: ToyRuntime, private val clock: ToyClock, name: String = "toy-game-loop") {
    private val inbox = LinkedBlockingQueue<() -> Unit>()
    @Volatile private var running = true

    /** Called on the loop thread when the picture, the errors or the stopped flag change. */
    @Volatile var onFrame: ((Frame) -> Unit)? = null
    private var last: Frame? = null

    class Frame(val cells: IntArray, val stopped: Boolean, val errors: List<String>) {
        override fun equals(other: Any?) = other is Frame && stopped == other.stopped && errors == other.errors && cells.contentEquals(other.cells)
        override fun hashCode() = cells.contentHashCode()
    }
    private val thread = Thread({ run() }, name).apply { isDaemon = true }

    fun start() { post { runtime.start() }; thread.start() }
    fun press() = post { runtime.press() }
    fun post(work: () -> Unit) { inbox.put(work) }

    /** Stops the runtime on the loop thread, ends the thread and waits for it. */
    fun close() {
        post { runtime.close(); running = false }
        if (Thread.currentThread() !== thread && thread.isAlive) thread.join(2000)
    }

    private fun publish() {
        val cb = onFrame ?: return
        val f = Frame(runtime.render(), runtime.stopped, runtime.errors.toList())
        if (f != last) { last = f; cb(f) }
    }

    private fun run() {
        while (running) {
            val due = runtime.nextEventTime
            val wait = if (due == null) 50L else (due - clock.nowMs()).coerceIn(0L, 50L)
            val job = inbox.poll(wait, TimeUnit.MILLISECONDS)
            try {
                job?.invoke()
                runtime.advance()
                publish()
            } catch (t: Throwable) {
                // a hook must never take the loop down
            }
        }
    }
}
