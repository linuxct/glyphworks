package space.linuxct.glyphworks.toyengine

import kotlin.math.abs

data class Pt(val x: Int, val y: Int)

/**
 * Virtual coordinates are clamped to this range. It is far outside the 13-wide grid, so clipping
 * looks the same, but it keeps Bresenham cheap and `Int` arithmetic from overflowing when a
 * shared toy supplies a huge number.
 */
const val COORD_LIMIT = 1024

internal fun clampCoord(v: Long): Int = v.coerceIn(-COORD_LIMIT.toLong(), COORD_LIMIT.toLong()).toInt()
internal fun clampCoord(v: Int): Int = clampCoord(v.toLong())

/**
 * Bresenham from [a] to [b] inclusive, in virtual coordinates. Nothing is clipped here, so a
 * line can start or end far outside the grid and still has the right slope inside it.
 */
fun bresenham(a: Pt, b: Pt): List<Pt> {
    val out = ArrayList<Pt>()
    var x = a.x
    var y = a.y
    val dx = abs(b.x - a.x)
    val dy = -abs(b.y - a.y)
    val sx = if (a.x < b.x) 1 else -1
    val sy = if (a.y < b.y) 1 else -1
    var err = dx + dy
    while (true) {
        out.add(Pt(x, y))
        if (x == b.x && y == b.y) break
        val e2 = 2 * err
        if (e2 >= dy) { err += dy; x += sx }
        if (e2 <= dx) { err += dx; y += sy }
    }
    return out
}

/**
 * A wireframe: one point is a dot, two or more are an open polyline (repeat the first point to
 * close it). [x]/[y] is the anchor, the first point; the other points keep their offsets from
 * it, so [move] and [setPos] slide the whole shape.
 */
class ToyPoly internal constructor(
    private val scene: ToyScene,
    val tag: String?,
    points: List<Pt>,
    val brightness: Int = 100,
) {
    init {
        require(points.isNotEmpty()) { "a poly needs at least one point" }
        require(brightness in 0..100) { "brightness out of range" }
    }

    private val rel: List<Pt> = points.map {
        Pt(clampCoord(it.x) - clampCoord(points[0].x), clampCoord(it.y) - clampCoord(points[0].y))
    }

    var x: Int = clampCoord(points[0].x)
        private set
    var y: Int = clampCoord(points[0].y)
        private set

    /** Where each point is right now: the anchor, then the others at their offsets from it. */
    val points: List<Pt> get() = rel.map { Pt(x + it.x, y + it.y) }

    var destroyed: Boolean = false
        private set

    /** True while any lit pixel of this poly overlaps the base frame or another live poly. */
    val collided: Boolean
        get() {
            if (destroyed) return false
            scene.resolve()
            return scene.collidedIds.contains(this)
        }

    fun move(dx: Int, dy: Int) = setPos(clampCoord(x.toLong() + dx), clampCoord(y.toLong() + dy))

    fun setPos(nx: Int, ny: Int) {
        if (destroyed) return
        x = clampCoord(nx)
        y = clampCoord(ny)
        scene.markDirty()
    }

    fun collidedWith(other: ToyPoly): Boolean {
        if (destroyed || other.destroyed || other === this) return false
        scene.resolve()
        val mine = scene.cellsOf(this)
        return scene.cellsOf(other).any { it in mine }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        scene.remove(this)
    }

    /** In-grid cell ids this poly lights, clipped. Off-screen parts are simply dropped. */
    internal fun rasterize(): Set<Int> {
        val abs = rel.map { Pt(it.x + x, it.y + y) }
        val pts = if (abs.size == 1) abs else abs.zipWithNext().flatMap { (a, b) -> bresenham(a, b) }
        val out = LinkedHashSet<Int>()
        for (p in pts) if (p.x in 0 until GRID && p.y in 0 until GRID) out.add(cellId(p.x, p.y))
        return out
    }
}
