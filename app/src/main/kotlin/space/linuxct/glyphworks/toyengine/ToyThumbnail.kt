package space.linuxct.glyphworks.toyengine

/** What a toy looks like the moment it starts, for lists. Never throws: a broken toy is a blank disc. */
object ToyThumbnail {
    fun cells(toy: Toy, atMs: Long = 0L): IntArray = try {
        var now = 0L
        ToyRuntime(toy, ToyClock { now }, random = kotlin.random.Random(1), sensors = DemoSensors(ToyClock { now })).let { rt ->
            rt.start()
            // run a moment of virtual time, in steps, so animations and timed loops have moved
            while (now < atMs) { now = minOf(atMs, now + 50); rt.advance() }
            rt.render().also { rt.close() }
        }
    } catch (_: Exception) {
        IntArray(CELLS)
    }

    /** What the toy looks like [atMs] into its run, as a frame that can be edited. */
    fun snapshot(toy: Toy, atMs: Long = 700L): ToyFrame = ToyFrames.fromPercent(cells(toy, atMs))
}
