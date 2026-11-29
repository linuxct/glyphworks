package space.linuxct.glyphworks.screens.ambient

import space.linuxct.glyphworks.core.ambient.AmbientAiApp
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal object AmbientAiAppIcons {
    fun frame(size: Int, app: AmbientAiApp, elapsedMs: Long): IntArray {
        require(size == 13 || size == 25)
        val art = when (app) {
            AmbientAiApp.CHATGPT -> if (size == 13) chatGpt13 else chatGpt25
            AmbientAiApp.CLAUDE -> if (size == 13) claude13 else claude25
            AmbientAiApp.GEMINI -> if (size == 13) gemini13 else gemini25
        }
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

    private val claude13 = pixels(
        "0000200100000" +
        "0003300300100" +
        "0100320303300" +
        "0230130313000" +
        "0003002230000" +
        "0000223002332" +
        "2332212322000" +
        "0000032022332" +
        "0012302300010" +
        "0130022323000" +
        "0002303032000" +
        "0002003002000" +
        "0000012000000",
    )

    private val claude25 = pixels(
        "0000000000000000000000000" +
        "0000000330000131000000000" +
        "0000003331000232000000000" +
        "0000001333000331000320000" +
        "0000000333100331003331000" +
        "0023200133300330033330000" +
        "0023330023110310233310000" +
        "0002333103000301333200000" +
        "0000133322301003312000000" +
        "0000003333202023010000000" +
        "0000000002200020000123331" +
        "0111000000011102333333330" +
        "1333333332012100001210000" +
        "0011111012011102332111100" +
        "0000000010200022023333331" +
        "0000001303220203310112331" +
        "0000033100030330331000000" +
        "0001333103000023123200000" +
        "0003320033101103312320000" +
        "0000000232013102330132000" +
        "0000001330023100332012000" +
        "0000003300023000033000000" +
        "0000002000033000012000000" +
        "0000000000033000000000000" +
        "0000000000011000000000000",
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
