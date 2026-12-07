package space.linuxct.glyphworks.toyengine

/**
 * A picture of a toy for a list card, taken from the frames it stores. No code is run, so a toy that
 * someone else wrote can never slow down or freeze the screen it is listed on; running it is for
 * Preview and Play, which do it on their own thread.
 */
object ToyStill {
    /** 169 brightnesses `0..100`, or null for a toy that is drawn entirely by code and so has no picture to show. */
    fun cells(toy: Toy): IntArray? {
        // an animation starts on its first frame; otherwise the fullest stored frame says the most about the toy
        val first = toy.animation.values.firstOrNull()?.frames?.firstNotNullOfOrNull { toy.framedata[it] }
        val frame = first?.takeIf { it.pixels.isNotEmpty() } ?: toy.framedata.values.maxByOrNull { it.pixels.size }
        return frame?.takeIf { it.pixels.isNotEmpty() }?.toBuffer()
    }
}
