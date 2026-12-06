package space.linuxct.glyphworks.toyengine

/** Turning a picture the toy drew into a frame it can store. */
object ToyFrames {
    /** [percent] is 169 brightnesses `0..100`. The most common lit one becomes the frame's default. */
    fun fromPercent(percent: IntArray): ToyFrame {
        require(percent.size == CELLS)
        val lit = percent.indices.filter { percent[it] > 0 }
        if (lit.isEmpty()) return ToyFrame()
        val default = lit.groupingBy { percent[it] }.eachCount().maxWithOrNull(compareBy({ it.value }, { it.key }))!!.key
        return ToyFrame(lit, default, lit.filter { percent[it] != default }.associateWith { percent[it] })
    }
}
