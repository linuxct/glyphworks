package space.linuxct.glyphworks.toyengine

import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.design.DesignKind
import space.linuxct.glyphworks.core.design.KeyMode
import space.linuxct.glyphworks.core.design.PokemonCodename
import java.time.Instant

/** Brings existing `glyph.design` files (and anything [DesignCodec] understands) in as toys. */
object ToyImport {
    sealed interface Result {
        /** Trailing frames omitted to meet the format's frame count and byte limits. */
        data class Ok(val toy: Toy, val framesDropped: Int = 0) : Result
        data class Invalid(val reason: String) : Result
    }

    private const val MIN_STEP_MS = 50L
    private const val MAX_STEPS = 240
    private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)

    const val NO_ARTWORK = "This design has no artwork for the 13×13 matrix."

    fun fromText(text: String): Result = when (val r = DesignCodec.decode(text, PokemonCodename.BELLSPROUT.size)) {
        is DesignCodec.Result.Ok -> fromDesign(r.design)
        is DesignCodec.Result.Invalid -> Result.Invalid(r.reason)
    }

    fun fromDesign(d: Design): Result {
        val variant = d.variantFor(PokemonCodename.BELLSPROUT)
        val source = variant?.frames.orEmpty()
        if (source.isEmpty()) return Result.Invalid(NO_ARTWORK)
        val playable = if (d.kind == DesignKind.STATIC) source.take(1) else source

        val frames = LinkedHashMap<String, ToyFrame>()
        val durations = ArrayList<Int>()
        for (i in 0 until minOf(playable.size, ToyJson.MAX_FRAMES)) {
            val f = playable[i]
            val cells = DesignFrames.decode(f.cells, d.levels, 13) ?: return Result.Invalid("This design has an unreadable frame.")
            frames["f${i + 1}"] = toFrame(cells)
            durations.add(f.durationMs)
        }
        val modified = runCatching { Instant.parse(d.modifiedAt).epochSecond.coerceAtLeast(0L) }.getOrDefault(0L)
        val author = d.author.take(ToyJson.MAX_AUTHOR)
        var keep = frames.size
        while (true) {
            val toy = build(d, frames.entries.take(keep).associate { it.key to it.value }, durations.take(keep), author, modified)
            if (ToyBudget.measure(toy).bytes <= ToyBudget.MAX_BYTES || keep == 1) {
                return Result.Ok(toy, playable.size - keep)
            }
            keep--
        }
    }

    private fun build(d: Design, frames: Map<String, ToyFrame>, durationsMs: List<Int>, author: String, modified: Long): Toy {
        val names = frames.keys.toList()
        if (names.size == 1) return Toy(1, author, modified, frames, emptyMap(), "def on_start():\n show_frame(\"f1\")")
        // A toy animation has one delay, so a frame held longer is that frame repeated: the delay is the
        // largest step every frame's duration is a multiple of, and nothing about the rhythm is lost.
        val ms = durationsMs.map { it.toLong().coerceAtLeast(MIN_STEP_MS) }
        var step = ms.reduce(::gcd).coerceAtLeast(MIN_STEP_MS)
        fun repeats(s: Long) = ms.map { Math.round(it.toDouble() / s).toInt().coerceAtLeast(1) }
        while (repeats(step).sum() > MAX_STEPS) step += MIN_STEP_MS
        val steps = names.zip(repeats(step)).flatMap { (n, r) -> List(r) { n } }
        val dif = step / 1000.0
        val looping = d.loop && d.keyMode == KeyMode.PLAY_PAUSE
        val anim = ToyAnimation(steps, dif, d.loop)
        val code = if (d.keyMode == KeyMode.PLAY_ONCE) "def on_start():\n show_frame(\"f1\")\ndef on_press():\n play_anim(\"main\",$dif,False)"
        else "def on_start():\n play_anim(\"main\")"
        return Toy(1, author, modified, frames, mapOf("main" to anim.copy(loop = if (d.keyMode == KeyMode.PLAY_ONCE) false else looping)), code)
    }

    /** Panel levels `0..4095` become percentages; the most common lit level becomes the default. */
    fun toFrame(cells: IntArray): ToyFrame {
        val pct = IntArray(cells.size) { Math.round(cells[it] * 100f / 4095f).coerceIn(0, 100) }
        val lit = pct.indices.filter { pct[it] > 0 }
        if (lit.isEmpty()) return ToyFrame()
        val default = lit.groupingBy { pct[it] }.eachCount().maxWithOrNull(compareBy({ it.value }, { it.key }))!!.key
        return ToyFrame(lit, default, lit.filter { pct[it] != default }.associateWith { pct[it] })
    }
}
