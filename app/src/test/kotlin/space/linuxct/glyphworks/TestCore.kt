package space.linuxct.glyphworks

import android.os.HandlerThread

/** The refresh-rate observer needs a visual Activity context, not Robolectric's default Application. */
internal fun <T> withDisplay(create: () -> T): T {
    val key = "robolectric.createActivityContexts"
    val previous = System.setProperty(key, "true")
    return try {
        create()
    } finally {
        if (previous == null) System.clearProperty(key) else System.setProperty(key, previous)
    }
}

/**
 * Robolectric can reuse a classloader across tests while replacing the Application.
 * A test that called Core.init must release its workers and let the next test
 * initialise a new graph, even if a different fixture temporarily replaces fields.
 */
internal fun resetCoreAfterTest() {
    val built = Core::class.java.getDeclaredField("built").apply { isAccessible = true }
    if (!built.getBoolean(null)) return

    fun worker(owner: Any, name: String): HandlerThread =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner) as HandlerThread

    try {
        val workers = listOf(worker(Core.scheduler, "thread"), worker(Core.glyphLink, "ioThread"))
        workers.forEach { it.quitSafely() }
        workers.forEach {
            it.join(5_000)
            check(!it.isAlive) { "Core worker ${it.name} did not stop" }
        }
        Core.feed.playing = null
        Core.feed.update(emptyList())
    } finally {
        built.setBoolean(null, false)
    }
}
