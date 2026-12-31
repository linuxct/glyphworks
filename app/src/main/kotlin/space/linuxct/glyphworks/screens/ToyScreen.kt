package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.Events
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.toyengine.CELLS
import space.linuxct.glyphworks.toyengine.GRID
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyClock
import space.linuxct.glyphworks.toyengine.ToyData
import space.linuxct.glyphworks.toyengine.ToyParser
import space.linuxct.glyphworks.toyengine.ToyRuntime
import space.linuxct.glyphworks.toyengine.ToyScene
import space.linuxct.glyphworks.toyengine.ToySensors
import space.linuxct.glyphworks.core.Ports

/**
 * One toy from the Toy builder, as its own place in the toy feed (id `toy:<id>`).
 *
 * The runtime is single-threaded and so is the render scheduler, so the toy lives entirely on the
 * render thread: the key event, the ticker and `onActivate` all arrive there. [load] does file I/O
 * and is only called from `onActivate`. Time comes from the app's monotonic clock port, which keeps
 * this deterministic under test and in the previews.
 *
 * A toy is 13x13. On a 13x13 panel it fills it; on the Phone (3)'s 25x25 it is centred, because
 * nothing in GlyphWorks scales artwork between the two geometries.
 */
class ToyScreen(
    override val id: String,
    private val previewData: ToyData? = null,
    private val load: () -> Toy?,
) : GlyphScreen {
    override val interactive = true

    override val capturesKey: Boolean get() = runtime?.keyCapture == true

    /** A toy with a button that draws nothing until it is pressed (a counter) would be a blank card. */
    override val demoPressOnStart: Boolean
        get() = runtime?.hasPressAction == true && last?.all { it == 0 } != false

    // The same reason as Dino: a game cannot wait out the multi-press window.
    override val instantAction = true

    private var ctx: ScreenContext? = null
    private var toy: Toy? = null
    private var runtime: ToyRuntime? = null
    private var last: IntArray? = null

    override fun onActivate(ctx: ScreenContext) {
        this.ctx = ctx
        last = null
        toy = load()
        val t = toy
        if (t == null) {
            ctx.pushFrame(CustomScreen.renderPlaceholder(ctx.size))
            return
        }
        startRuntime(ctx, t)
        ctx.scheduler.setTicker(TICK_MS) { tick() }
    }

    override fun onDeactivate() {
        runtime?.close()
        runtime = null; toy = null; ctx = null; last = null
    }

    override fun onEvent(event: String) {
        if (event != Events.CHANGE) return
        val c = ctx ?: return
        val rt = runtime
        when {
            rt == null -> Unit
            // stop() ended the toy; the next press plays it again from the start
            rt.stopped -> toy?.let { startRuntime(c, it); push() }
            else -> { rt.press(); push() }
        }
    }

    private fun startRuntime(c: ScreenContext, t: Toy) {
        runtime?.close()
        runtime = try {
            // seeded from the app's random port: truly random on the phone, repeatable in previews
            val seed = c.ports.random.nextInt(Int.MAX_VALUE)
            val parser = ToyParser(t.code)
            val program = parser.parseProgram()
            ToyRuntime(
                t, ToyClock { c.ports.clock.elapsedMillis() }, program, random = kotlin.random.Random(seed),
                sensors = PortToySensors(c.ports),
                data = previewData ?: PortToyData(c.ports, FeedIds.rawId(id), parser.requests),
            ).also { it.start() }
        } catch (_: Exception) {
            c.pushFrame(IntArray(c.size * c.size))   // code that does not parse: a blank panel, not a crash
            null
        }
        push()
    }

    private fun tick() {
        runtime?.advance()
        push()
    }

    /** Only a changed picture goes to the hardware. */
    private fun push() {
        val c = ctx ?: return
        val rt = runtime ?: return
        val cells = rt.render()
        if (last?.contentEquals(cells) == true) return
        last = cells
        c.pushFrame(place(cells, c.size))
    }

    companion object {
        const val TICK_MS = 50L

        /** Percent cells onto a panel of [size], masked to the LEDs the panel really has. */
        fun place(cells: IntArray, size: Int): IntArray {
            require(cells.size == CELLS)
            val masked = ToyScene.maskForDisplay(cells)
            val out = IntArray(size * size)
            val offset = (size - GRID) / 2
            if (offset < 0) return out
            for (y in 0 until GRID) for (x in 0 until GRID) {
                out[(y + offset) * size + x + offset] = masked[y * GRID + x] * MAX_BRIGHTNESS / 100
            }
            return out
        }
    }
}

/**
 * The phone's real sensors for a toy. They are read when the toy asks, so a toy that never asks never
 * wakes a sensor. A missing sensor reads as a phone lying still on a table, never as an error.
 */
class PortToySensors(private val ports: Ports) : ToySensors {
    private var lastShakeAge = Long.MAX_VALUE
    private var shakes = 0L

    override fun tiltX() = (ports.incline.rollDegrees() ?: 0f).toDouble()
    override fun tiltY() = (ports.incline.pitchDegrees() ?: 0f).toDouble()
    override fun tiltZ() = (ports.incline.faceUpPercent() ?: 100f).toDouble()
    override fun heading() = (ports.azimuth.azimuthDegrees() ?: 0f).toDouble()
    override fun lux() = (ports.light.lux() ?: 0f).toDouble()
    override fun batteryPercent() = ports.battery.levelPercent().toDouble()
    override fun charging() = ports.battery.isCharging()
    override fun hour() = ports.clock.hourOfDay()
    override fun minute() = ports.clock.minute()
    override fun second() = ports.clock.second()

    override fun shakeCount(): Long {
        val age = ports.shake.millisSinceLastShake()
        if (age < lastShakeAge) shakes++      // the time since the last shake went back down: a new one
        lastShakeAge = age
        return shakes
    }
}
