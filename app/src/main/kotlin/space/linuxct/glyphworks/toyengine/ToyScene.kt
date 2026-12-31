package space.linuxct.glyphworks.toyengine

import space.linuxct.glyphworks.core.design.MarqueeFont
import space.linuxct.glyphworks.matrix.Font3x5
import space.linuxct.glyphworks.matrix.MatrixCanvas
import space.linuxct.glyphworks.matrix.PanelMask
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The two layers on the full 13x13 logical grid: a base frame, then poly objects on top in
 * creation order. Collision is pixel overlap: a poly collides when any pixel it lights is already
 * lit by the base frame or by another live poly. Overlap marks both polys involved.
 *
 * Not thread-safe by design; the runtime drives it from its single game-loop thread.
 */
class ToyScene {
    private var base = IntArray(CELLS)
    private val polys = ArrayList<ToyPoly>()
    private var dirty = true
    private val cells = HashMap<ToyPoly, Set<Int>>()
    internal var collidedIds: Set<ToyPoly> = emptySet()
        private set
    internal val polyCount: Int get() = polys.size
    private var rasterSteps = 0
    internal val pendingRasterSteps: Int get() = if (dirty) rasterSteps + CELLS else 0

    fun setBase(frame: ToyFrame?) {
        base = frame?.toBuffer() ?: IntArray(CELLS)
        markDirty()
    }

    fun setBase(buffer: IntArray) {
        require(buffer.size == CELLS)
        base = buffer.copyOf()
        markDirty()
    }

    /** Draw a compact number, or return the full text for scrolling if even the integer won't fit. */
    internal fun showNumber(number: Number, decimals: Int): String? {
        val value = number.toDouble()
        val precision = decimals.coerceIn(0, 2)
        var text = "?"
        if (value.isFinite()) {
            if (value <= -999.5 || value >= 9999.5) {
                // Don't route large phone counters through Double or use scientific notation.
                val exact = if (number is Long) BigDecimal.valueOf(number) else BigDecimal.valueOf(value)
                return exact.setScale(precision, RoundingMode.HALF_UP).toPlainString()
            }
            for (places in precision downTo 0) {
                val factor = when (places) { 2 -> 100; 1 -> 10; else -> 1 }
                val rounded = (abs(value) * factor).roundToInt()
                val sign = if (value < 0 && rounded != 0) "-" else ""
                text = sign + (rounded / factor) +
                    if (places > 0) "." + (rounded % factor).toString().padStart(places, '0') else ""
                if (Font3x5.stringWidth(text) <= GRID) break
            }
        }
        val canvas = MatrixCanvas(GRID)
        if (text.length == 4 && '.' !in text) {
            Font3x5.drawStringCentered(canvas, text.take(2), 1, 100)
            Font3x5.drawStringCentered(canvas, text.takeLast(2), 7, 100)
        } else {
            Font3x5.drawStringCentered(canvas, text, 4, 100)
        }
        base = canvas.buf
        markDirty()
        return null
    }

    /** The base is private to the scene. Update only its visible window, never a list of frames. */
    internal fun showMarquee(columns: IntArray, step: Int, period: Int) {
        base.fill(0)
        val top = (GRID - MarqueeFont.HEIGHT) / 2
        // Centre short messages; start longer ones just inside the rounded edge of the disc.
        val inset = maxOf(1, (GRID - columns.size) / 2)
        for (x in 0 until GRID) {
            val column = (x + step + period - inset) % period
            if (column >= columns.size) continue
            val bits = columns[column]
            for (row in 0 until MarqueeFont.HEIGHT) {
                if (bits and (1 shl row) != 0) base[cellId(x, top + row)] = 100
            }
        }
        markDirty()
    }

    fun poly(vararg points: Pt, tag: String? = null, brightness: Int = 100): ToyPoly =
        addPoly(points.asList(), tag, brightness)

    internal fun addPoly(points: List<Pt>, tag: String?, brightness: Int): ToyPoly {
        val p = ToyPoly(this, tag, points, brightness)
        if (p.rasterSteps > MAX_RASTER_STEPS - rasterSteps) throw ToyRuntimeError("scene too complex to draw")
        rasterSteps += p.rasterSteps.toInt()
        polys.add(p)
        markDirty()
        return p
    }

    fun polys(tag: String? = null): List<ToyPoly> =
        if (tag == null) polys.toList() else polys.filter { it.tag == tag }

    fun tags(): Set<String> = polys.mapNotNullTo(LinkedHashSet()) { it.tag }

    internal fun remove(p: ToyPoly) {
        polys.remove(p)
        rasterSteps -= p.rasterSteps.toInt()
        markDirty()
    }

    internal fun markDirty() { dirty = true }

    internal fun cellsOf(p: ToyPoly): Set<Int> = cells[p] ?: emptySet()

    /** Rebuilds per-pixel ownership. Cheap (169 cells); runs lazily after any change. */
    internal fun resolve() {
        if (!dirty) return
        dirty = false
        cells.clear()
        val firstOwner = arrayOfNulls<ToyPoly>(CELLS)
        val hit = HashSet<ToyPoly>()
        for (p in polys) {
            val lit = if (p.brightness > 0) p.rasterize() else emptySet()
            cells[p] = lit
            for (id in lit) {
                if (base[id] > 0) hit.add(p)
                val first = firstOwner[id]
                if (first == null) firstOwner[id] = p else { hit.add(first); hit.add(p) }
            }
        }
        collidedIds = hit
    }

    /** Composite brightness `0..100` per cell, all 169 cells, nothing masked. */
    fun render(): IntArray {
        resolve()
        val out = base.copyOf()
        for (p in polys) for (id in cells[p].orEmpty()) out[id] = p.brightness
        return out
    }

    companion object {
        // Drawing and collision resolution walk no more than this many virtual pixels per scene.
        private const val MAX_RASTER_STEPS = 16_384

        /** Final output only: drops the corner cells that have no LED on the Phone (4a) Pro. */
        fun maskForDisplay(buffer: IntArray): IntArray {
            require(buffer.size == CELLS)
            return IntArray(CELLS) { id ->
                if (PanelMask.contains(cellX(id), cellY(id), GRID)) buffer[id] else 0
            }
        }
    }
}
