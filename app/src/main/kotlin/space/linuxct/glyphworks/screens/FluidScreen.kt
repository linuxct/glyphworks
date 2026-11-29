package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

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
            val moved = pitch != null && roll != null && pitch.isFinite() && roll.isFinite() &&
                pitch * pitch + roll * roll > 16f &&
                (material != FluidMaterial.GOO || tick % 3 == 0) &&
                flow.step(direction(pitch, roll), material, tick % 2 == 0)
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

    fun step(down: Int, material: FluidMaterial, forward: Boolean): Boolean {
        moved.fill(false)
        var changed = false
        val side = if (forward) 1 else -1
        for (i in grains.indices) {
            val cell = if (forward) i else grains.lastIndex - i
            if (!grains[cell] || moved[cell]) continue
            var target = emptyNeighbour(cell, down)
            if (target < 0 && material != FluidMaterial.GOO) {
                target = emptyNeighbour(cell, down + side)
                if (target < 0) target = emptyNeighbour(cell, down - side)
            }
            if (target < 0 && material == FluidMaterial.WATER) {
                target = spill(cell, down, side * 2)
                if (target < 0) target = spill(cell, down, -side * 2)
            }
            if (target < 0) continue
            grains[cell] = false
            grains[target] = true
            moved[target] = true
            changed = true
        }
        return changed
    }

    private fun spill(cell: Int, down: Int, offset: Int): Int {
        // Water can cross a shelf to reach a drop beyond the neighbouring diagonals.
        val first = emptyNeighbour(cell, down + offset)
        if (first < 0) return -1
        var probe = first
        repeat(3) {
            if (emptyNeighbour(probe, down) >= 0) return first
            probe = emptyNeighbour(probe, down + offset)
            if (probe < 0) return -1
        }
        return -1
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
        val DX = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val DY = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
    }
}
