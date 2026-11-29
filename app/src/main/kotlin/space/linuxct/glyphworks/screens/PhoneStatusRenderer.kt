package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.CellularStatus
import space.linuxct.glyphworks.core.PHONE_STATUS_TRANSITION_MS
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.PhoneStatusTransition
import space.linuxct.glyphworks.core.RingerStatus
import space.linuxct.glyphworks.core.WifiStatus
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.MatrixCanvas
import space.linuxct.glyphworks.matrix.PanelMask

internal object PhoneStatusRenderer {
    private const val PALE = 600

    private val off = listOf("###.###.###", "#.#.#...#..", "#.#.##..##.", "#.#.#...#..", "###.#...#..")
    private val twoG = listOf("###..##", "..#.#..", "###.#.#", "#...#.#", "###..##")
    private val threeG = listOf("###..##", "..#.#..", ".##.#.#", "..#.#.#", "###..##")
    private val fourG = listOf("#.#..##", "#.#.#..", "###.#.#", "..#.#.#", "..#..##")
    private val fiveG = listOf("###..##", "#...#..", "###.#.#", "..#.#.#", "###..##")
    private val question = listOf("###", "..#", ".##", "...", ".#.")
    private val bell = listOf(
        "....#....", "...###...", "..#...#..", "..#...#..", "..#...#..", ".#.....#.", "#########", "....#....",
    )
    private val vibrate = listOf(
        "...#####...", "...#...#...", ".#.#...#.#.", "#..#...#..#", ".#.#...#.#.",
        "#..#...#..#", ".#.#...#.#.", "...#...#...", "...#####...",
    )
    private val airplane = listOf(
        ".....#.....", ".....#.....", ".....#.....", "....###....", "...#####...",
        "..#######..", "###########", "#....#....#", "....###....", "...#####...",
    )
    private val flashlight = listOf("#######", "#######", ".#####.", "..###..", "..#.#..", "..#.#..", "..###..")

    // Nothing OS Wi-Fi silhouette: two wide, upward-facing waves over a dot.
    private val wifi13 = listOf(
        "0000000000000",
        "0000000000000",
        "0000222220000",
        "0022222222200",
        "2222000002222",
        "2200011100022",
        "0001111111000",
        "0011100011100",
        "0010000000100",
    )

    fun render(
        size: Int,
        kind: PhoneStatusKind,
        snapshot: PhoneStatusSnapshot,
        nowMs: Long,
        transition: PhoneStatusTransition? = null,
    ): IntArray {
        if (kind == PhoneStatusKind.CELLULAR) return renderCellular(size, snapshot.cellular, nowMs)
        val c = MatrixCanvas(size)
        when (kind) {
            PhoneStatusKind.CELLULAR -> Unit // rendered above with its own time base
            PhoneStatusKind.WIFI -> snapshot.wifi?.let { wifi(c, it) } ?: unknown(c)
            PhoneStatusKind.RINGER -> when (snapshot.ringer) {
                RingerStatus.SOUND -> sprite(c, bell)
                RingerStatus.VIBRATE -> sprite(c, vibrate)
                RingerStatus.SILENT -> {
                    sprite(c, bell)
                    strike(c)
                }
                null -> unknown(c)
            }
            PhoneStatusKind.AIRPLANE -> snapshot.airplane?.let {
                val age = transitionAge(it, nowMs, transition)
                if (age != null) {
                    val travel = c.size * age / PHONE_STATUS_TRANSITION_MS
                    val offset = if (it) c.size - travel else -travel
                    sprite(c, airplane, dy = offset.toInt())
                } else if (it) {
                    sprite(c, airplane)
                } else {
                    Unit
                }
            } ?: unknown(c)
            PhoneStatusKind.FLASHLIGHT -> snapshot.flashlight?.let { flashlight(c, it) } ?: unknown(c)
            PhoneStatusKind.HOTSPOT -> snapshot.hotspot?.let { hotspot(c, it, transitionAge(it, nowMs, transition)) }
                ?: unknown(c)
        }
        return masked(c)
    }

    // This label is the connection identity; signal changes must not rewind the marquee.
    fun cellularLabel(status: CellularStatus?): String? = when {
        status == null -> null
        !status.dataEnabled -> "OFF"
        else -> status.network ?: "?"
    }

    /** Same cyclic two-panel hold and leftward slide as the Weather toy. */
    fun renderCellular(size: Int, status: CellularStatus?, elapsedMs: Long): IntArray {
        val c = MatrixCanvas(size)
        if (status == null) {
            unknown(c)
            return masked(c)
        }
        val label = cellularLabel(status)
        val hold = WeatherRenderer.HOLD_MS
        val slide = WeatherRenderer.SLIDE_MS
        val phase = elapsedMs.coerceAtLeast(0) % WeatherRenderer.LOOP_MS
        when {
            phase < hold -> network(c, label, 0)
            phase < hold + slide -> {
                val shift = ((phase - hold) * size / slide).toInt()
                network(c, label, -shift)
                signalBars(c, status.bars, size - shift)
            }
            phase < 2 * hold + slide -> signalBars(c, status.bars, 0)
            else -> {
                val shift = ((phase - 2 * hold - slide) * size / slide).toInt()
                signalBars(c, status.bars, -shift)
                network(c, label, size - shift)
            }
        }
        return masked(c)
    }

    private fun network(c: MatrixCanvas, label: String?, shift: Int) = when (label) {
        "OFF" -> sprite(c, off, dx = shift)
        "2G" -> sprite(c, twoG, dx = shift)
        "3G" -> sprite(c, threeG, dx = shift)
        "4G" -> sprite(c, fourG, dx = shift)
        "5G" -> sprite(c, fiveG, dx = shift)
        else -> unknown(c, shift)
    }

    private fun signalBars(c: MatrixCanvas, bars: Int?, shift: Int) {
        if (bars == null) {
            unknown(c, shift)
            return
        }
        val scale = scale(c)
        val width = 2 * scale - 1
        val left = (c.size - (5 * width + 4)) / 2 + shift
        val bottom = c.size / 2 + 2 * scale
        for (i in 0 until 5) {
            val height = (i + 2) * scale
            c.fillRect(left + i * (width + 1), bottom - height + 1, width, height,
                if (i < bars) MAX_BRIGHTNESS else PALE)
        }
    }

    private fun wifi(c: MatrixCanvas, status: WifiStatus) {
        if (c.size == 13) {
            for ((y, row) in wifi13.withIndex()) for (x in row.indices) {
                val wave = row[x] - '0'
                if (wave > 0) c.set(x, y, wifiBrightness(status, wave))
            }
            c.fillCircle(6, 10, 1, wifiBrightness(status, 0))
        } else {
            val center = c.size / 2
            val base = c.size - 7
            for (wave in 1..2) {
                val radius = if (wave == 1) 7.5f else 13.5f
                c.arcRing(
                    center.toFloat(), base.toFloat(), radius - 1f, radius + 1f,
                    302f, 116f, wifiBrightness(status, wave),
                )
            }
            c.fillCircle(center, base, 2, wifiBrightness(status, 0))
        }
        if (!status.connected) strike(c)
    }

    private fun wifiBrightness(status: WifiStatus, wave: Int): Int {
        if (!status.connected) return MAX_BRIGHTNESS
        val bars = status.bars ?: return PALE
        return when (wave) {
            0 -> MAX_BRIGHTNESS
            1 -> when (bars) {
                0 -> PALE
                1 -> 2350
                else -> MAX_BRIGHTNESS
            }
            else -> when (bars) {
                3 -> 1700
                4 -> 2850
                5 -> MAX_BRIGHTNESS
                else -> PALE
            }
        }
    }

    private fun flashlight(c: MatrixCanvas, on: Boolean) {
        val scale = scale(c)
        sprite(c, flashlight, dy = 2 * scale)
        if (!on) return
        val mid = c.size / 2
        c.fillRect(mid - scale / 2, mid - 5 * scale, scale, 2 * scale, MAX_BRIGHTNESS)
        for (i in 0 until scale) {
            c.line(mid - 4 * scale + i, mid - 3 * scale, mid - 3 * scale + i, mid - 2 * scale, MAX_BRIGHTNESS)
            c.line(mid + 4 * scale - i, mid - 3 * scale, mid + 3 * scale - i, mid - 2 * scale, MAX_BRIGHTNESS)
        }
    }

    private fun hotspot(c: MatrixCanvas, on: Boolean, age: Long?) {
        val mid = c.size / 2
        val scale = scale(c)
        c.fillCircle(mid, mid, scale, MAX_BRIGHTNESS)
        val rings = if (age == null) {
            if (on) 2 else 0
        } else {
            val step = (age * 3 / PHONE_STATUS_TRANSITION_MS).toInt()
            if (on) step else 2 - step
        }
        for (ring in 1..rings) {
            val radius = (2 * ring + 1f) * scale
            val halfWidth = 0.6f * scale
            c.arcRing(mid.toFloat(), mid.toFloat(), radius - halfWidth, radius + halfWidth, 225f, 270f, MAX_BRIGHTNESS)
        }
    }

    private fun transitionAge(on: Boolean, nowMs: Long, transition: PhoneStatusTransition?): Long? {
        if (transition == null || transition.previous == on) return null
        val age = nowMs - transition.startedAtMs
        return if (age >= 0 && age < PHONE_STATUS_TRANSITION_MS) age else null
    }

    private fun strike(c: MatrixCanvas) {
        val scale = scale(c)
        val reach = 4 * scale
        val mid = c.size / 2
        for (d in -reach..reach) {
            // Cut a gap below the slash so it reads clearly where it crosses the icon.
            val y = mid + d
            val x = mid + d
            for (offset in 1..scale) c.set(x - offset, y, 0)
            for (offset in 0 until scale) c.set(x + offset, y, MAX_BRIGHTNESS)
        }
    }

    private fun unknown(c: MatrixCanvas, shift: Int = 0) = sprite(c, question, dx = shift)

    private fun sprite(c: MatrixCanvas, rows: List<String>, dx: Int = 0, dy: Int = 0) {
        val scale = scale(c)
        val left = (c.size - rows.first().length * scale) / 2 + dx
        val top = (c.size - rows.size * scale) / 2 + dy
        for ((y, row) in rows.withIndex()) for (x in row.indices) {
            if (row[x] == '#') c.fillRect(left + x * scale, top + y * scale, scale, scale, MAX_BRIGHTNESS)
        }
    }

    private fun scale(c: MatrixCanvas): Int = if (c.size >= 25) 2 else 1

    private fun masked(c: MatrixCanvas): IntArray = c.buf.also { frame ->
        for (i in frame.indices) if (frame[i] != 0 && !PanelMask.contains(i % c.size, i / c.size, c.size)) frame[i] = 0
    }
}
