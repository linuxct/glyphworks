package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sign

internal enum class FluidMaterial { SAND, WATER, GOO }

internal class FluidScreen : GlyphScreen {
    override val id = "fluid"
    override val interactive = false

    override fun onActivate(ctx: ScreenContext) {
        val flow = FlowGrid(ctx.size)
        var displayed: FluidMaterial? = null
        var tick = 0
        ctx.scheduler.setTicker(50L) {
            val selected = ctx.prefs.getInt(PrefKeys.FLUID_MATERIAL, PrefKeys.FLUID_MATERIAL_DEF)
            val material = FluidMaterial.entries.getOrElse(selected) {
                FluidMaterial.SAND
            }
            val pitch = ctx.ports.incline.pitchDegrees()
            val roll = ctx.ports.incline.rollDegrees()
            // Sand may have scattered even if the phone is now flat.
            if (displayed == FluidMaterial.SAND && material != FluidMaterial.SAND) flow.gatherLiquid()
            val tilted = pitch != null && roll != null && pitch.isFinite() && roll.isFinite() &&
                pitch * pitch + roll * roll > 16f
            val moved = if (tilted && (material != FluidMaterial.GOO || tick % 3 == 0)) {
                val down = direction(pitch, roll)
                if (material == FluidMaterial.SAND) flow.stepSand(down, tick % 2 == 0)
                else flow.stepLiquid(down, material)
            } else false
            if (moved || displayed != material) {
                ctx.pushFrame(flow.frame(material))
                displayed = material
            }
            tick++
        }
    }

    // ScreenManager and ToyPreview own the ticker and clear it when switching toys.
    override fun onDeactivate() = Unit

    private fun direction(pitch: Float, roll: Float): Int =
        (atan2(-pitch.toDouble(), roll.toDouble()) * (4 / PI)).roundToInt() and 7
}

private class FlowGrid(private val size: Int) {
    private val neighbours = IntArray(size * size * 8) { -1 }
    private val grains = BooleanArray(size * size)
    private val moved = BooleanArray(grains.size)
    private val liquid by lazy(LazyThreadSafetyMode.NONE) { LiquidPool() }

    init {
        val centre = size / 2
        val radius = size / 4
        for (y in 0 until size) for (x in 0 until size) {
            if (!PanelMask.contains(x, y, size)) continue
            val cell = y * size + x
            val dx = x - centre
            val dy = y - centre
            grains[cell] = dx * dx + dy * dy <= radius * radius
            for (d in 0..7) {
                val nx = x + DX[d]
                val ny = y + DY[d]
                if (PanelMask.contains(nx, ny, size)) neighbours[cell * 8 + d] = ny * size + nx
            }
        }
    }

    fun stepSand(down: Int, forward: Boolean): Boolean {
        moved.fill(false)
        var changed = false
        val side = if (forward) 1 else -1
        for (i in grains.indices) {
            val cell = if (forward) i else grains.lastIndex - i
            if (!grains[cell] || moved[cell]) continue
            var target = emptyNeighbour(cell, down)
            if (target < 0) {
                target = emptyNeighbour(cell, down + side)
                if (target < 0) target = emptyNeighbour(cell, down - side)
            }
            if (target < 0) continue
            grains[cell] = false
            grains[target] = true
            moved[target] = true
            changed = true
        }
        return changed
    }

    fun gatherLiquid() = liquid.gather()

    fun stepLiquid(down: Int, material: FluidMaterial): Boolean = liquid.step(down, material)

    // A single pool, not independent drops. Move its centre of attraction with the tilt,
    // growing a fixed volume towards it from inside the panel. An attraction point beyond
    // the rim flattens the pool against the wall; water spreads further than viscous goo.
    private inner class LiquidPool {
        private var x = size / 2
        private var y = size / 2
        private val cells = IntArray(grains.count { it })
        private val frontier = IntArray(grains.size)

        fun gather() {
            var sumX = 0
            var sumY = 0
            for (cell in grains.indices) if (grains[cell]) {
                sumX += cell % size
                sumY += cell / size
            }
            x = (sumX + cells.size / 2) / cells.size
            y = (sumY + cells.size / 2) / cells.size
            fill()
        }

        fun step(down: Int, material: FluidMaterial): Boolean {
            val reach = if (material == FluidMaterial.WATER) size else size / 2
            val offset = if (down and 1 == 0) reach else (reach / SQRT_TWO).roundToInt()
            val dx = (size / 2 + DX[down] * offset - x).sign
            val dy = (size / 2 + DY[down] * offset - y).sign
            if (dx == 0 && dy == 0) return false
            x += dx
            y += dy
            return fill()
        }

        // Pack the cell index as a deterministic tie breaker for equal squared distances.
        private fun priority(cell: Int): Int {
            val dx = cell % size - x
            val dy = cell / size - y
            return (dx * dx + dy * dy) * grains.size + cell
        }

        private fun nearestSeed(): Int {
            if (PanelMask.contains(x, y, size)) return y * size + x
            var seed = Int.MAX_VALUE
            for (cell in grains.indices) {
                val key = priority(cell)
                if (key < seed && PanelMask.contains(cell % size, cell / size, size)) seed = key
            }
            return seed
        }

        private fun fill(): Boolean {
            val seed = nearestSeed()
            frontier[0] = seed
            var queued = 1
            moved.fill(false)
            moved[seed % grains.size] = true
            var changed = false
            for (i in cells.indices) {
                // Only edge-sharing LEDs join the pool, even at a stepped panel boundary.
                var best = 0
                for (j in 1 until queued) if (frontier[j] < frontier[best]) best = j
                val cell = frontier[best] % grains.size
                frontier[best] = frontier[--queued]
                cells[i] = cell
                if (!grains[cell]) changed = true
                for (d in 0..6 step 2) {
                    val next = neighbour(cell, d)
                    if (next < 0 || moved[next]) continue
                    moved[next] = true
                    frontier[queued++] = priority(next)
                }
            }
            if (changed) {
                grains.fill(false)
                for (cell in cells) grains[cell] = true
            }
            return changed
        }
    }

    private fun neighbour(cell: Int, direction: Int): Int = neighbours[cell * 8 + (direction and 7)]

    private fun emptyNeighbour(cell: Int, direction: Int): Int {
        val next = neighbour(cell, direction)
        return if (next >= 0 && !grains[next]) next else -1
    }

    fun frame(material: FluidMaterial): IntArray {
        // ScreenManager may retain and send the frame as-is at full brightness.
        val pixels = IntArray(grains.size)
        for (cell in pixels.indices) {
            pixels[cell] = if (!grains[cell]) 0 else when (material) {
                FluidMaterial.SAND -> if ((cell xor (cell / size)) and 2 == 0) MAX_BRIGHTNESS else 2700
                FluidMaterial.WATER -> MAX_BRIGHTNESS
                FluidMaterial.GOO -> if (exposed(cell)) MAX_BRIGHTNESS else 2200
            }
        }
        return pixels
    }

    private fun exposed(cell: Int): Boolean {
        for (direction in 0..6 step 2) {
            val next = neighbour(cell, direction)
            if (next < 0 || !grains[next]) return true
        }
        return false
    }

    private companion object {
        const val SQRT_TWO = 1.4142135623730951
        val DX = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val DY = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
    }
}
