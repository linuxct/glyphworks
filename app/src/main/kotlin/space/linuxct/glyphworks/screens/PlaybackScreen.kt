package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.Cancelable
import space.linuxct.glyphworks.core.Events
import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.core.design.MarqueeFont
import space.linuxct.glyphworks.core.design.MarqueeText
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask

internal class PlaybackScreen(private val systemFont: ((String, Int) -> IntArray)? = null) : GlyphScreen {
    override val id = "playback"
    override val interactive = true
    private var context: ScreenContext? = null
    private var subscription: Cancelable? = null
    private var generation = 0L

    override fun onActivate(ctx: ScreenContext) {
        context = ctx
        val token = ++generation
        var displayed: String? = null
        subscription = ctx.ports.playback.observe { text ->
            ctx.scheduler.run {
                // A binder callback can be in flight when leaving or re-entering the toy.
                if (token != generation || text == displayed) return@run
                displayed = text
                val marquee = PlaybackMarquee(ctx.size, text, systemFont)
                val start = ctx.ports.clock.elapsedMillis()
                if (marquee.scrolls) ctx.scheduler.setTicker(PlaybackMarquee.STEP_MS) {
                    ctx.pushFrame(marquee.frame(ctx.ports.clock.elapsedMillis() - start))
                } else {
                    ctx.scheduler.clearTicker()
                    ctx.pushFrame(marquee.frame(0))
                }
            }
        }
    }

    override fun onEvent(event: String) {
        if (event == Events.CHANGE) context?.handleMediaPress()
    }

    override fun onDeactivate() {
        ++generation
        subscription?.cancel()
        subscription = null
        context?.scheduler?.clearTicker()
        context = null
    }
}

/** Store columns once per track; render only the columns visible on the circular panel. */
internal class PlaybackMarquee(
    private val size: Int, text: String, systemFont: ((String, Int) -> IntArray)? = null,
) {
    private val step = MarqueeText.scaleFor(size)
    private val height = MarqueeFont.HEIGHT * step
    private val top = (size - height) / 2
    private val columns: IntArray
    private val scale: Int
    init {
        val pixelFont = MarqueeFont.strip(text)
        if (pixelFont.isEmpty() && systemFont != null) {
            columns = systemFont(text, height)
            scale = 1
        } else {
            columns = if (pixelFont.isEmpty()) MarqueeFont.strip("?") else pixelFont
            scale = step
        }
    }
    private val width = columns.size * scale
    val scrolls = !PanelMask.contains((size - width) / 2, top, size) || width > size

    fun frame(elapsedMs: Long): IntArray {
        val result = IntArray(size * size)
        val period = width + 3 * step
        val shift = if (scrolls) ((elapsedMs / STEP_MS * step) % period).toInt() else -(size - width) / 2
        for (x in 0 until size) {
            val col = if (scrolls) (x + shift) % period else x + shift
            if (col !in 0 until width) continue
            val bits = columns[col / scale]
            for (row in 0 until height) {
                if (bits and (1 shl (row / scale)) != 0 && PanelMask.contains(x, row + top, size)) {
                    result[(row + top) * size + x] = MAX_BRIGHTNESS
                }
            }
        }
        return result
    }

    companion object { const val STEP_MS = 100L }
}
