package space.linuxct.glyphworks.toyengine

import space.linuxct.glyphworks.core.design.DEFAULT_LEVELS
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.design.DesignKind
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.core.design.KeyMode
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.core.design.nowIsoUtc
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import kotlin.math.roundToInt

/**
 * Lets the Toy builder use the app's real frame and animation editor. One toy animation becomes a
 * `glyph.design` (so the editor can open it), and what comes back becomes toy frames again.
 *
 *  - Steps that repeat a frame become one longer frame, and back (the editor times each frame; a
 *    toy animation has one step delay, so a hold is a repeat).
 *  - The design's brightness palette is the toy's own brightness values, so nothing is rounded.
 *  - Frames keep their names when they can, because `show_frame("x")` in the code refers to them.
 */
object ToyDesignBridge {
    const val SCRATCH_ID = "toyframes"
    private const val SCRATCH_ANIM = "frame"
    const val MIN_STEP_MS = 50L
    private const val MAX_STEPS = 240
    private const val MAX_PALETTE = DesignFrames.MAX_PALETTE
    private val BELL = PokemonCodename.BELLSPROUT

    sealed interface Back {
        data class Ok(val frames: Map<String, ToyFrame>, val animation: ToyAnimation, val removed: Set<String>) : Back
        data class Rejected(val reason: String) : Back
    }

    // ---- toy -> design -------------------------------------------------------------------------

    /** A design the editor can open for animation [name]; [name] need not exist yet. */
    fun toDesign(toy: Toy, name: String): Design {
        val anim = toy.animation[name]
        val steps = anim?.frames.orEmpty().filter { it in toy.framedata }
        val dif = anim?.dif ?: 0.2
        val runs = ArrayList<Pair<String, Int>>()
        for (n in steps) if (runs.lastOrNull()?.first == n) runs[runs.size - 1] = n to runs.last().second + 1 else runs.add(n to 1)
        if (runs.isEmpty()) runs.add("" to 1)

        val percents = sortedSetOf(0, 50, 100)
        for ((n, _) in runs) toy.framedata[n]?.toBuffer()?.forEach { if (it > 0) percents.add(it) }
        val levels = paletteFor(percents)

        val frames = runs.map { (n, count) ->
            val cells = toy.framedata[n]?.toBuffer()?.let { buf -> IntArray(CELLS) { toPanel(buf[it]) } } ?: IntArray(CELLS)
            DesignFrame(
                durationMs = (count * dif * 1000).roundToInt().coerceIn(DesignCodec.MIN_DURATION_MS, DesignCodec.MAX_DURATION_MS),
                cells = DesignFrames.encode(cells, levels, GRID) ?: DesignFrames.blank(BELL),
            )
        }
        return Design(
            id = SCRATCH_ID, name = name, author = toy.author.take(64),
            createdAt = nowIsoUtc(), modifiedAt = nowIsoUtc(), createdWith = "GlyphWorks Toy builder",
            // Always an animation, even with one frame: a static design has no timeline, and
            // with it no way to add the second frame.
            kind = DesignKind.DYNAMIC,
            keyMode = KeyMode.PLAY_PAUSE, loop = anim?.loop ?: true,
            levels = levels, variants = mapOf(BELL.codename to DesignVariant(frames)),
        )
    }

    private fun toPanel(percent: Int) = (percent * MAX_BRIGHTNESS / 100.0).roundToInt()

    /** 0 first, then the toy's own brightness values; if there are too many, the nearest are shared. */
    private fun paletteFor(percents: Set<Int>): List<Int> {
        val all = percents.toList().sorted()
        val keep = if (all.size <= MAX_PALETTE) all else {
            // keep 0, 50 and 100, then spread the rest evenly
            val must = listOf(0, 50, 100)
            val rest = all.filter { it !in must }
            val room = MAX_PALETTE - must.size
            (must + List(room) { rest[(it * rest.size) / room] }).distinct().sorted()
        }
        return keep.map { toPanel(it) }.ifEmpty { DEFAULT_LEVELS }
    }

    /**
     * A shared animation, as an ordinary design for the Create tab. [toy] is the file the community
     * holds (frames and an animation); the design gets a fresh id and is the installer's to edit.
     */
    fun animationDesign(toy: Toy, title: String, author: String): Design {
        val name = toy.animation.keys.firstOrNull() ?: "main"
        val withAnimation = if (name in toy.animation) toy
        else toy.copy(animation = mapOf(name to ToyAnimation(toy.framedata.keys.take(1), 0.2, loop = false)))
        return toDesign(withAnimation, name).copy(
            id = space.linuxct.glyphworks.core.design.newDesignId(),
            name = title.trim().take(DesignCodec.MAX_NAME_LENGTH), author = author.take(DesignCodec.MAX_AUTHOR_LENGTH),
            createdAt = nowIsoUtc(), modifiedAt = nowIsoUtc(), createdWith = "GlyphWorks community",
            keyMode = if ("on_press" in toy.code && ToyCode.parse(toy.code).executable().onPress.isNotEmpty())
                KeyMode.PLAY_ONCE else KeyMode.PLAY_PAUSE,
        )
    }

    /** A design that holds just frame [name], for the editor. (The person may add more frames there.) */
    fun frameToDesign(toy: Toy, name: String): Design {
        val one = toy.copy(animation = mapOf(SCRATCH_ANIM to ToyAnimation(listOf(name), 0.2, loop = true)))
        return toDesign(one, SCRATCH_ANIM).copy(name = name)
    }

    /**
     * The first frame of what the editor left replaces frame [name]; any more become new frames
     * `<name>_2`, `<name>_3` so nothing the person drew is lost.
     */
    fun framesFromDesign(toy: Toy, name: String, design: Design): Map<String, ToyFrame>? {
        val variant = design.variantFor(BELL)?.frames.orEmpty()
        if (variant.isEmpty()) return null
        val frames = LinkedHashMap<String, ToyFrame>()
        for ((i, f) in variant.withIndex()) {
            val buf = DesignFrames.decode(f.cells, design.levels, GRID) ?: return null
            val picture = normalise(ToyImport.toFrame(IntArray(CELLS) { buf[it] }))
            if (i == 0) frames[name] = picture else {
                var n = i + 1
                while ("${name}_$n" in toy.framedata || "${name}_$n" in frames) n++
                frames["${name}_$n"] = picture
            }
        }
        return frames
    }

    // ---- design -> toy -------------------------------------------------------------------------

    /**
     * What the editor left in [design], as frames and an animation for [name] in [toy]. Nothing is
     * applied here; [ToyEditorState.setArtwork] does that under the 5 KB rule.
     */
    fun fromDesign(toy: Toy, name: String, design: Design): Back {
        val variant = design.variantFor(BELL)?.frames.orEmpty()
        if (variant.isEmpty()) return Back.Rejected("An animation needs at least one frame.")
        val decoded = variant.map {
            DesignFrames.decode(it.cells, design.levels, GRID) ?: return Back.Rejected("A frame could not be read.")
        }
        val newFrames = decoded.map { buf -> ToyImport.toFrame(IntArray(CELLS) { buf[it] }) }

        val old = toy.animation[name]
        val oldSteps = old?.frames.orEmpty()
        val oldAtPos = oldSteps.distinct()             // the frames this animation used, in order
        val claimed = HashSet<String>()
        val byContent = HashMap<ToyFrame, String>()
        val frames = LinkedHashMap<String, ToyFrame>()
        val chosen = ArrayList<String>()

        fun fresh(): String {
            var n = 1
            while (true) { val c = "${name}_$n"; if (c !in toy.framedata && c !in frames) return c; n++ }
        }

        // 1. a frame identical to one of this animation's old frames keeps that name
        val sameAsOld = newFrames.map { f -> oldAtPos.firstOrNull { toy.framedata[it] == normalise(f) } }
        sameAsOld.filterNotNull().forEach { claimed.add(it) }
        for ((i, f) in newFrames.withIndex()) {
            val nf = normalise(f)
            val name1 = byContent[nf]
                ?: sameAsOld[i]
                // 2. an edited frame keeps the name of the one that stood in its place
                ?: oldAtPos.getOrNull(i)?.takeIf { it !in claimed }?.also { claimed.add(it) }
                // 3. anything else is new
                ?: fresh()
            byContent[nf] = name1
            frames[name1] = nf
            chosen.add(name1)
        }
        if (frames.size + toy.framedata.keys.count { it !in frames && it !in oldAtPos } > ToyJson.MAX_FRAMES)
            return Back.Rejected("A toy can hold ${ToyJson.MAX_FRAMES} frames.")

        // timing: one delay for the whole animation, holds as repeats
        val durations = variant.map { it.durationMs.toLong().coerceAtLeast(MIN_STEP_MS) }
        // keep the animation's own step delay while it still fits every frame, so opening and
        // closing the editor never changes how many steps there are (anim_done() depends on it)
        val oldMs = old?.dif?.times(1000)?.roundToInt()?.toLong()?.takeIf { it >= MIN_STEP_MS }
        var stepMs = if (oldMs != null && durations.all { it % oldMs == 0L }) oldMs
        else durations.reduce(::gcd).coerceAtLeast(MIN_STEP_MS)
        fun repeats(step: Long) = durations.map { (it.toDouble() / step).roundToInt().coerceAtLeast(1) }
        while (repeats(stepMs).sum() > MAX_STEPS) stepMs += MIN_STEP_MS
        val steps = chosen.zip(repeats(stepMs)).flatMap { (n, r) -> List(r) { n } }

        val removed = oldAtPos.filter { it !in frames }.toSet()
        return Back.Ok(frames, ToyAnimation(steps, stepMs / 1000.0, design.loop), removed)
    }

    /** What the toy stores for a frame: sorted ids, overrides only where they differ. */
    private fun normalise(f: ToyFrame) = ToyFrame(f.pixels.sorted(), f.defaultBrightness, f.overrides.filter { (id, b) -> id in f.pixels && b != f.defaultBrightness })

    private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
}
