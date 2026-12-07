package space.linuxct.glyphworks.toyengine

import space.linuxct.glyphworks.matrix.PanelMask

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
