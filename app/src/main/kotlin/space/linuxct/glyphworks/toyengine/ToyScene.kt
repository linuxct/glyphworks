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

    fun setBase(frame: ToyFrame?) {
        base = frame?.toBuffer() ?: IntArray(CELLS)
        markDirty()
    }

    fun setBase(buffer: IntArray) {
        require(buffer.size == CELLS)
        base = buffer.copyOf()
        markDirty()
    }

    fun poly(vararg points: Pt, tag: String? = null, brightness: Int = 100): ToyPoly {
        val p = ToyPoly(this, tag, points.toList(), brightness)
        polys.add(p)
        markDirty()
        return p
    }

    fun polys(tag: String? = null): List<ToyPoly> =
        if (tag == null) polys.toList() else polys.filter { it.tag == tag }

    fun tags(): Set<String> = polys.mapNotNullTo(LinkedHashSet()) { it.tag }

    internal fun remove(p: ToyPoly) {
        polys.remove(p)
        markDirty()
    }

    internal fun markDirty() { dirty = true }

    internal fun cellsOf(p: ToyPoly): Set<Int> = cells[p] ?: emptySet()

    /** Rebuilds per-pixel ownership. Cheap (169 cells); runs lazily after any change. */
    internal fun resolve() {
        if (!dirty) return
        dirty = false
        cells.clear()
        val owners = Array(CELLS) { ArrayList<ToyPoly>(0) }
        val hit = HashSet<ToyPoly>()
        for (p in polys) {
            val lit = if (p.brightness > 0) p.rasterize() else emptySet()
            cells[p] = lit
            for (id in lit) {
                if (base[id] > 0) hit.add(p)
                val o = owners[id]
                if (o.isNotEmpty()) { hit.add(p); hit.addAll(o) }
                o.add(p)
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
        /** Final output only: drops the corner cells that have no LED on the Phone (4a) Pro. */
        fun maskForDisplay(buffer: IntArray): IntArray {
            require(buffer.size == CELLS)
            return IntArray(CELLS) { id ->
                if (PanelMask.contains(cellX(id), cellY(id), GRID)) buffer[id] else 0
            }
        }
    }
}
