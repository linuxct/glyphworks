package space.linuxct.glyphworks.toyengine

/** The logical grid every toy computes on. The circular mask only applies at final output. */
const val GRID = 13
const val CELLS = GRID * GRID

fun cellId(x: Int, y: Int): Int = y * GRID + x
fun cellX(id: Int): Int = id % GRID
fun cellY(id: Int): Int = id / GRID

/**
 * One named frame. [pixels] are cell ids `0..168`; every id lights at [defaultBrightness] unless
 * [overrides] (id -> `0..100`) says otherwise.
 */
data class ToyFrame(
    val pixels: List<Int> = emptyList(),
    val defaultBrightness: Int = 100,
    val overrides: Map<Int, Int> = emptyMap(),
) {
    init {
        require(defaultBrightness in 0..100) { "default brightness out of range: $defaultBrightness" }
        require(pixels.all { it in 0 until CELLS }) { "pixel id out of 0..${CELLS - 1}" }
        require(overrides.all { it.key in 0 until CELLS && it.value in 0..100 }) { "bad brightness override" }
    }

    /** Brightness `0..100` for each of the 169 cells; unlisted cells are 0. */
    fun toBuffer(): IntArray {
        val out = IntArray(CELLS)
        for (id in pixels) out[id] = overrides[id] ?: defaultBrightness
        return out
    }
}

/** Step delay [dif] is in seconds; [loop] defaults to true. */
data class ToyAnimation(
    val frames: List<String>,
    val dif: Double = 0.1,
    val loop: Boolean = true,
)

data class Toy(
    val v: Int = 1,
    val author: String = "",
    val modified: Long = 0L,
    val framedata: Map<String, ToyFrame> = emptyMap(),
    val animation: Map<String, ToyAnimation> = emptyMap(),
    val code: String = "",
)
