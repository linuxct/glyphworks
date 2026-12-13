package space.linuxct.glyphworks.screens.ambient

import space.linuxct.glyphworks.core.ambient.AmbientAiApp
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal object AmbientAiAppIcons {
    private fun artwork(size: Int, app: AmbientAiApp): IntArray {
        require(size == 13 || size == 25)
        return when (app) {
            AmbientAiApp.CHATGPT -> if (size == 13) chatGpt13 else chatGpt25
            AmbientAiApp.CLAUDE -> if (size == 13) claude13 else claude25
            AmbientAiApp.GEMINI -> if (size == 13) gemini13 else gemini25
        }
    }

    /** Static previews show the entire icon before the moving highlight or pulse is applied. */
    fun thumbnail(size: Int, app: AmbientAiApp): IntArray = artwork(size, app).copyOf()

    fun frame(size: Int, app: AmbientAiApp, elapsedMs: Long): IntArray {
        val art = artwork(size, app)
        if (app == AmbientAiApp.CHATGPT) {
            val sweep = if (size == 13) sweep13 else sweep25
            return sweep.render(art, phase(elapsedMs, SWEEP_MS))
        }
        val brightness = 0.68 + 0.32 * cos(phase(elapsedMs, PULSE_MS))
        return IntArray(art.size) { (art[it] * brightness).roundToInt() }
    }

    private fun phase(elapsedMs: Long, period: Int): Double =
        2 * PI * (elapsedMs % period) / period

    private class Sweep(size: Int) {
        private val fromTop = FloatArray(size * size)
        private val fromRight = FloatArray(size * size)

        init {
            val center = size / 2
            for (i in fromTop.indices) {
                val x = i % size - center
                val y = i / size - center
                if (x == 0 && y == 0) continue
                val radius = hypot(x.toFloat(), y.toFloat())
                fromTop[i] = -y / radius
                fromRight[i] = x / radius
            }
        }

        fun render(art: IntArray, phase: Double): IntArray {
            val top = cos(phase).toFloat()
            val right = sin(phase).toFloat()
            return IntArray(art.size) { i ->
                val dot = (top * fromTop[i] + right * fromRight[i]).coerceIn(0f, 1f)
                (art[i] * (0.28f + 0.72f * dot * dot)).roundToInt()
            }
        }
    }

    private const val PULSE_MS = 2_000
    private const val SWEEP_MS = 2_400
    private val sweep13 = Sweep(13)
    private val sweep25 = Sweep(25)

    private val levels = intArrayOf(0, 1100, 2600, MAX_BRIGHTNESS)

    private fun pixels(cells: String): IntArray = IntArray(cells.length) { levels[cells[it] - '0'] }

    // Monochrome pixel art adapted from Simple Icons (CC0): openai.svg (v13),
    // claude.svg and googlegemini.svg. Rasterized separately for each physical panel.
    // Full-bright strands preserve the knot's gaps on the smaller panel.
    private val chatGpt13 = pixels(
        "0000333000000" +
        "0003300333000" +
        "0033003300300" +
        "0333030030030" +
        "3303033303330" +
        "3003030330330" +
        "3303300033033" +
        "0330330303303" +
        "0333033003033" +
        "0300300303330" +
        "0030033003300" +
        "0003330033000" +
        "0000003330000",
    )

    private val chatGpt25 = pixels(
        "0000000001221000000000000" +
        "0000000133333320000000000" +
        "0000001332001233222000000" +
        "0000003300000233333320000" +
        "0000023100013331001332000" +
        "0002333001333100000023100" +
        "0033333003320002200003300" +
        "0232033013000133332002300" +
        "0330033013013310133312300" +
        "1310033013333320001333300" +
        "1310033013300033200023300" +
        "1310033013000003331001320" +
        "0330023113000003113200330" +
        "0231001333000003103300131" +
        "0033200023300033103300131" +
        "0033331000233333103300131" +
        "0032133310133103103300330" +
        "0032002333310003103302320" +
        "0033000022000233003333200" +
        "0013200000013331003332000" +
        "0002331001333100013200000" +
        "0000233333320000033000000" +
        "0000002223321002331000000" +
        "0000000000233333310000000" +
        "0000000000001221000000000",
    )

    // Keep the centre solid on both panels. At 13 LEDs the rays need a full dark cell
    // between their tips to stay distinct through the pulse, especially the pair on the right.
    private val claude13 = pixels(
        "0000200300000" +
        "0003300300300" +
        "0200330303300" +
        "0330030303000" +
        "0003331331000" +
        "0000333333333" +
        "3333333331000" +
        "0000333333333" +
        "0003333333000" +
        "0330130312300" +
        "0002303030230" +
        "0003003013000" +
        "0000003000000",
    )

    private val claude25 = pixels(
        "0000000000000131000000000" +
        "0000000330000231000000000" +
        "0000003330000330000000000" +
        "0000002332000330003330000" +
        "0000000333000330033330000" +
        "0033300233200320233330000" +
        "0033331033301322333300000" +
        "0002333213321333333100000" +
        "0000033333332333332000000" +
        "0000002333333333330000110" +
        "0000000133333333322233332" +
        "3322211003333333333333210" +
        "3333333333333333332100000" +
        "0000000113333333333322210" +
        "0000000133333333323333332" +
        "0000003332333333330012331" +
        "0000233203333333333000000" +
        "0013331033313133233300000" +
        "0033200233023103303330000" +
        "0000000330023002320333000" +
        "0000003300033000331023000" +
        "0000023100033000033000000" +
        "0000022000033000022000000" +
        "0000000000133000000000000" +
        "0000000000020000000000000",
    )

    private val gemini13 = pixels(
        "0000000000000" +
        "0000001000000" +
        "0000003000000" +
        "0000023200000" +
        "0000133310000" +
        "0002333332000" +
        "0133333333310" +
        "0002333332000" +
        "0000133310000" +
        "0000023200000" +
        "0000003000000" +
        "0000001000000" +
        "0000000000000",
    )

    private val gemini25 = pixels(
        "0000000000000000000000000" +
        "0000000000000000000000000" +
        "0000000000001000000000000" +
        "0000000000003000000000000" +
        "0000000000013100000000000" +
        "0000000000023200000000000" +
        "0000000000033300000000000" +
        "0000000000333330000000000" +
        "0000000002333332000000000" +
        "0000000023333333200000000" +
        "0000000333333333330000000" +
        "0000123333333333333210000" +
        "0013333333333333333333100" +
        "0000123333333333333210000" +
        "0000000333333333330000000" +
        "0000000023333333200000000" +
        "0000000002333332000000000" +
        "0000000000333330000000000" +
        "0000000000033300000000000" +
        "0000000000023200000000000" +
        "0000000000013100000000000" +
        "0000000000003000000000000" +
        "0000000000001000000000000" +
        "0000000000000000000000000" +
        "0000000000000000000000000",
    )
}
