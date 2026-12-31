package space.linuxct.glyphworks.toyengine

import space.linuxct.glyphworks.core.design.MarqueeFont
import java.util.PriorityQueue
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.createCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.random.Random

private class StopSignal : RuntimeException(null, null, false, false)
private class RuntimeLimit(val reason: String) : RuntimeException(reason, null, false, false)
class ToyRuntimeError(msg: String) : RuntimeException(msg)

/**
 * Runs a toy. Single-threaded by construction: every hook, loop and animation step is an event on
 * one virtual-time queue, and nothing here is safe to call from two threads. [ToyGameLoop] owns
 * the one thread; tests call [advance] with a manual clock for fully deterministic runs.
 *
 * Hooks run as coroutines (plain stdlib `suspend`, no dependency). A `Hold` loop suspends its
 * coroutine between steps; an `Async` loop is a separate coroutine. All of them share one variable
 * scope and one [ToyScene].
 */
class ToyRuntime(
    val toy: Toy,
    private val clock: ToyClock,
    program: ToyProgram = ToyCode.parse(toy.code),
    private val random: Random = Random.Default,
    val tickMs: Long = 100,
    private val sensors: ToySensors = NoSensors,
    private val data: ToyData = if (sensors is DemoSensors) DemoToyData else NoToyData,
) {
    companion object {
        const val MIN_INTERVAL_MS = 50L
        const val MAX_HOLD_STEPS = 10_000
        const val MAX_ASYNC_LOOPS = 64
        const val MAX_POLYS = 200
        const val MAX_ERRORS = 50
        const val MAX_WAIT_SEC = 3600.0
        internal const val MAX_TASKS = 128
        internal const val MAX_TEXT_CHARS = 5120
        private const val MAX_WORK = 8192
        private const val MAX_EVENTS_PER_ADVANCE = 64
        private const val FIRST_SAMPLE_TIMEOUT_MS = 500L
    }

    init { require(tickMs > 0) { "tick interval must be positive" } }

    private val program = program.executable()
    internal val hasPressAction get() = program.onPress.isNotEmpty()
    val scene = ToyScene()
    val vars = LinkedHashMap<String, Any?>()
    val errors = ArrayList<String>()

    /** How many Hold loops were cut off by [MAX_HOLD_STEPS]. */
    var guardTrips = 0
        private set
    var stopped = false
        private set

    /**
     * True while the toy has asked for the Essential Key (`game_mode(True)`): every short press goes
     * to the toy, and changing to another toy takes two long presses. Read from the key thread.
     */
    @Volatile
    var keyCapture = false
        private set
    var started = false
        private set

    private class Task { var cancelled = false; var done = false }
    private class Ev(val time: Long, val seq: Long, val run: () -> Unit)

    private val queue = PriorityQueue<Ev>(compareBy<Ev>({ it.time }, { it.seq }))
    private val tasks = LinkedHashSet<Task>()
    private var seq = 0L
    private var now = clock.nowMs()
    private val bornAt = now
    private var shakesSeen = sensors.shakeCount()
    private var asyncLoops = 0
    private var tickTask: Task? = null
    private var awaitingStart = false
    private var earlyPresses = 0

    // animation
    private var animEvent: Ev? = null
    private var marquee: String? = null

    // Shared across every nested expression and loop in one uninterrupted hook/resumption.
    private var workLeft = 0

    val nextEventTime: Long? get() = queue.peek()?.time

    fun start() {
        check(!started) { "already started" }
        if (stopped) return
        started = true
        now = clock.nowMs()
        // Sampling starts on IO. A one-shot on_start must not permanently capture a
        // fallback just because the renderer won that race. Never block the render thread.
        awaitingStart = program.onStart.isNotEmpty() && data.awaitingSystemSample
        if (!awaitingStart) startHooks()
    }

    private fun startHooks() {
        dispatch {
            if (program.onStart.isNotEmpty()) spawn(program.onStart, immediate = true)
            if (program.onTick.isNotEmpty() && !stopped) schedule(tickMs, ::tick)
        }
    }

    fun press() {
        if (!started || stopped) return
        advance()
        if (stopped || program.onPress.isEmpty()) return
        if (awaitingStart) earlyPresses = (earlyPresses + 1).coerceAtMost(MAX_EVENTS_PER_ADVANCE)
        else dispatch { spawn(program.onPress, immediate = true) }
    }

    /** Drains a bounded batch. After a clock jump, remaining overdue timers resume at current time. */
    fun advance() {
        val target = clock.nowMs()
        if (awaitingStart && !stopped) {
            if (data.awaitingSystemSample && target - now < FIRST_SAMPLE_TIMEOUT_MS) return
            awaitingStart = false
            // Keep the original time origin: ticks already due still run in this advance.
            startHooks()
            repeat(earlyPresses) {
                if (!stopped) dispatch { spawn(program.onPress, immediate = true) }
            }
        }
        var remaining = MAX_WORK
        var events = 0
        while (!stopped && events < MAX_EVENTS_PER_ADVANCE && remaining > 0) {
            val e = queue.peek() ?: break
            if (e.time > target) break
            queue.poll()
            now = maxOf(now, e.time)
            dispatch(e.run)
            remaining -= MAX_WORK - workLeft
            events++
        }
        now = maxOf(now, target)
    }

    /** Terminates every task, loop and animation. Safe to call twice. */
    fun stop() {
        if (stopped) return
        stopped = true
        data.close()
        tasks.forEach { it.cancelled = true }
        tasks.clear()
        cancelAnimation()
        queue.clear()
        tickTask = null
        keyCapture = false
    }

    fun close() = stop()

    fun render(): IntArray = scene.render()

    // ---- scheduling -------------------------------------------------------------------------

    private inline fun dispatch(run: () -> Unit) {
        workLeft = MAX_WORK
        try { run() } catch (e: RuntimeLimit) { stopForLimit(e) }
    }

    private fun stopForLimit(e: RuntimeLimit) {
        recordError(e.reason)
        stop()
    }

    private fun charge(units: Int = 1) {
        workLeft -= units
        if (workLeft < 0) throw RuntimeLimit("toy exceeded its work limit")
    }

    // All callers supply non-negative delays. Never enqueue a wrapped (already due) timestamp.
    private fun schedule(delay: Long, run: () -> Unit): Ev {
        if (now > Long.MAX_VALUE - delay) throw RuntimeLimit("timer deadline out of range")
        return Ev(now + delay, seq++, run).also { queue.add(it) }
    }

    private fun intervalMs(seconds: Double): Long {
        if (seconds.isNaN()) throw ToyRuntimeError("interval needs a number")
        return Math.round(seconds.coerceIn(0.0, MAX_WAIT_SEC) * 1000.0).coerceAtLeast(MIN_INTERVAL_MS)
    }

    private fun tick() {
        if (stopped) return
        schedule(tickMs, ::tick)
        if (tickTask?.done == false) return // previous on_tick is still held; do not pile up
        tickTask = spawn(program.onTick, immediate = true)
    }

    // Each live task owns at most one queued continuation. Tick and animation own one event each.
    private fun spawn(body: List<Stmt>, immediate: Boolean, run: (suspend (Task) -> Unit)? = null): Task? {
        if (tasks.size >= MAX_TASKS) { recordError("too many pending tasks"); return null }
        val t = Task()
        tasks.add(t)
        val co = (suspend {
            if (run != null) run(t) else execBlock(body, t)
        }).createCoroutine(object : Continuation<Unit> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) {
                t.done = true; tasks.remove(t)
                result.exceptionOrNull()?.let { ex ->
                    when (ex) {
                        is StopSignal -> stop()
                        is RuntimeLimit -> stopForLimit(ex)
                        is ToyRuntimeError -> recordError(ex.message ?: "error")
                        is StackOverflowError -> recordError("too deeply nested")
                        else -> recordError("internal error: ${ex::class.simpleName}: ${ex.message}")
                    }
                }
            }
        })
        if (immediate) co.resume(Unit) else schedule(0) { if (!t.cancelled) co.resume(Unit) }
        return t
    }

    private fun recordError(m: String) { if (errors.size < MAX_ERRORS) errors.add(m) }

    private suspend fun sleep(t: Task, ms: Long) = suspendCoroutine<Unit> { c ->
        schedule(ms) { if (!t.cancelled) c.resume(Unit) }
    }

    // ---- statements -------------------------------------------------------------------------

    private suspend fun execBlock(b: List<Stmt>, t: Task) { for (s in b) exec(s, t) }

    private suspend fun exec(s: Stmt, t: Task) {
        charge()
        when (s) {
            is Assign -> {
                val v = eval(s.value)
                when (val tg = s.target) {
                    is Name -> vars[tg.id] = v
                    is Attr -> {
                        val p = poly(eval(tg.obj))
                        if (tg.name == "x") p.setPos(coord(v), p.y) else p.setPos(p.x, coord(v))
                    }
                    else -> throw ToyRuntimeError("bad assignment")
                }
            }
            is ExprStmt -> {
                val c = s.e
                if (c is Call && c.fn == "wait") {
                    // the one step that gives up the thread: everything after it happens later
                    if (c.args.size != 1 || c.kwargs.isNotEmpty()) throw ToyRuntimeError("wait takes one number of seconds")
                    val sec = dbl(eval(c.args[0]))
                    sleep(t, intervalMs(sec))
                } else eval(c)
            }
            is If -> {
                for ((c, b) in s.branches) if (truthy(eval(c))) { execBlock(b, t); return }
                s.orelse?.let { execBlock(it, t) }
            }
            is ForEach -> {
                // Snapshot creation scans the whole scene; a tag filter can compare text for each poly.
                val tagLength = s.tag?.length ?: 0
                charge(1 + scene.polyCount / 16 + scene.polyCount * (tagLength / 16))
                for (p in scene.polys(s.tag)) {
                    charge() // including a pass-only body and destroyed snapshot entries
                    if (p.destroyed) continue
                    vars[s.v] = p
                    execBlock(s.body, t)
                }
            }
            is While -> if (s.mode == LoopMode.HOLD) loop(s, t) else {
                if (asyncLoops >= MAX_ASYNC_LOOPS) throw ToyRuntimeError("too many background loops")
                val task = spawn(emptyList(), immediate = false) { self ->
                    try { loop(s, self) } finally { asyncLoops-- }
                }
                if (task != null) asyncLoops++
            }
        }
    }

    private suspend fun loop(s: While, t: Task) {
        val ms = intervalMs(s.every)
        var steps = 0
        while (truthy(eval(s.cond))) {
            // Only a Hold loop is capped: it blocks the branch, so a forgotten exit would freeze
            // it for good. A background loop is ended by stop() or by leaving the toy, which is
            // what lets rain, breathing or a game run for as long as the matrix is on.
            if (s.mode == LoopMode.HOLD) {
                if (steps >= MAX_HOLD_STEPS) { guardTrips++; recordError("loop stopped after $MAX_HOLD_STEPS steps"); return }
                steps++
            }
            execBlock(s.body, t)
            sleep(t, ms)
        }
    }

    // ---- expressions ------------------------------------------------------------------------

    private fun truthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Long -> v != 0L
        is Double -> v != 0.0
        is String -> v.isNotEmpty()
        else -> true
    }

    private fun isNum(v: Any?) = v is Long || v is Double
    private fun dbl(v: Any?): Double = when (v) {
        is Long -> v.toDouble(); is Double -> v
        else -> throw ToyRuntimeError("expected a number")
    }
    private fun coord(v: Any?): Int = when (v) {
        is Long -> clampCoord(v)
        is Double -> if (v.isNaN()) 0 else clampCoord(floor(v).coerceIn(-1e9, 1e9).toLong())
        else -> throw ToyRuntimeError("expected a number")
    }
    private fun poly(v: Any?): ToyPoly = v as? ToyPoly ?: throw ToyRuntimeError("expected a poly")
    private fun str(v: Any?): String = v as? String ?: throw ToyRuntimeError("expected text")

    private fun eval(e: Expr): Any? {
        charge()
        return evalNode(e)
    }

    private fun evalNode(e: Expr): Any? = when (e) {
        is IntLit -> e.v
        is FloatLit -> e.v
        is StrLit -> e.v.also { if (it.length > MAX_TEXT_CHARS) throw RuntimeLimit("text too long") }
        is BoolLit -> e.v
        is Name -> if (e.id in vars) vars[e.id] else throw ToyRuntimeError("'${e.id}' is not defined")
        is Point -> throw ToyRuntimeError("a point only belongs inside poly(...)")
        is Attr -> {
            val p = poly(eval(e.obj))
            when (e.name) {
                "x" -> p.x.toLong(); "y" -> p.y.toLong()
                "collided" -> { charge(scene.pendingRasterSteps / 16); p.collided }
                "tag" -> p.tag ?: ""
                else -> throw ToyRuntimeError("poly has no '${e.name}'")
            }
        }
        is MethodCall -> method(e)
        is Call -> call(e)
        is Unary -> {
            val v = eval(e.e)
            if (e.op == "not") !truthy(v) else when (v) {
                is Long -> -v; is Double -> -v
                else -> throw ToyRuntimeError("cannot negate that")
            }
        }
        is Bin -> binary(e)
    }

    private fun binary(e: Bin): Any? {
        if (e.op == "and") { val l = eval(e.l); return if (!truthy(l)) l else eval(e.r) }
        if (e.op == "or") { val l = eval(e.l); return if (truthy(l)) l else eval(e.r) }
        val l = eval(e.l); val r = eval(e.r)
        if (l is String && r is String && l !== r && e.op != "+") charge(minOf(l.length, r.length) / 16)
        when (e.op) {
            "==" -> return equal(l, r)
            "!=" -> return !equal(l, r)
            "<", "<=", ">", ">=" -> {
                val c = if (isNum(l) && isNum(r)) dbl(l).compareTo(dbl(r))
                else if (l is String && r is String) l.compareTo(r)
                else throw ToyRuntimeError("cannot compare those")
                return when (e.op) { "<" -> c < 0; "<=" -> c <= 0; ">" -> c > 0; else -> c >= 0 }
            }
        }
        if (e.op == "+" && l is String && r is String) {
            if (l.length > MAX_TEXT_CHARS - r.length) throw RuntimeLimit("text too long")
            if (l.isEmpty()) return r
            if (r.isEmpty()) return l
            charge(1 + (l.length + r.length) / 16)
            return l + r
        }
        if (!isNum(l) || !isNum(r)) throw ToyRuntimeError("'${e.op}' needs numbers")
        val ints = l is Long && r is Long
        return when (e.op) {
            "+" -> if (ints) Math.addExact(l, r) else dbl(l) + dbl(r)
            "-" -> if (ints) l - r else dbl(l) - dbl(r)
            "*" -> if (ints) l * r else dbl(l) * dbl(r)
            "/" -> { if (dbl(r) == 0.0) throw ToyRuntimeError("division by zero"); dbl(l) / dbl(r) }
            "//" -> { if (dbl(r) == 0.0) throw ToyRuntimeError("division by zero"); if (ints) Math.floorDiv(l, r) else floor(dbl(l) / dbl(r)) }
            "%" -> { if (dbl(r) == 0.0) throw ToyRuntimeError("division by zero"); if (ints) Math.floorMod(l, r) else dbl(l) - floor(dbl(l) / dbl(r)) * dbl(r) }
            else -> throw ToyRuntimeError("bad operator")
        }
    }

    private fun Double.finite() = if (isNaN() || isInfinite()) 0.0 else this

    private fun equal(l: Any?, r: Any?): Boolean =
        if (isNum(l) && isNum(r)) dbl(l) == dbl(r) else l == r

    private fun method(e: MethodCall): Any? {
        val p = poly(eval(e.obj))
        val a = e.args.map { eval(it) }
        fun need(n: Int) { if (a.size != n) throw ToyRuntimeError("${e.name} takes $n argument(s)") }
        return when (e.name) {
            "move" -> { need(2); p.move(coord(a[0]), coord(a[1])); null }
            "set_pos" -> { need(2); p.setPos(coord(a[0]), coord(a[1])); null }
            "destroy" -> { need(0); p.destroy(); null }
            "collided_with" -> { need(1); charge(scene.pendingRasterSteps / 16); p.collidedWith(poly(a[0])) }
            else -> throw ToyRuntimeError("poly has no method '${e.name}'")
        }
    }

    private fun reading(value: Any?, fallback: Any?): Any? = when (value) {
        is Long -> if (isNum(fallback)) value else fallback
        is Double -> if (value.isFinite() && isNum(fallback)) value else fallback
        is Boolean -> if (fallback is Boolean) value else fallback
        is String -> if (fallback is String && value.length <= MAX_TEXT_CHARS) value else fallback
        else -> fallback
    }

    private fun call(e: Call): Any? {
        if (e.fn == "poly") return makePoly(e)
        val a = e.args.map { eval(it) }
        fun need(lo: Int, hi: Int = lo) { if (a.size !in lo..hi) throw ToyRuntimeError("${e.fn} takes $lo..$hi argument(s)") }
        return when (e.fn) {
            "random" -> {
                need(2)
                if (a[0] is Long && a[1] is Long) {
                    val lo = minOf(a[0] as Long, a[1] as Long); val hi = maxOf(a[0] as Long, a[1] as Long)
                    if (hi == Long.MAX_VALUE) lo else random.nextLong(lo, hi + 1)
                } else {
                    val lo = minOf(dbl(a[0]), dbl(a[1])); val hi = maxOf(dbl(a[0]), dbl(a[1]))
                    if (lo == hi) lo else random.nextDouble(lo, hi)
                }
            }
            "anim_done" -> { need(0); animEvent == null }
            "abs" -> { need(1); val v = a[0]; if (v is Long) (if (v == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(v)) else kotlin.math.abs(dbl(v)) }
            "min" -> { need(2); if (dbl(a[0]) <= dbl(a[1])) a[0] else a[1] }
            "max" -> { need(2); if (dbl(a[0]) >= dbl(a[1])) a[0] else a[1] }
            // True once per shake: the first time it is asked after the phone was shaken
            "shaken" -> { need(0); val c = sensors.shakeCount(); (c != shakesSeen).also { shakesSeen = c } }
            "tilt_x" -> { need(0); sensors.tiltX().finite().roundToLong() }
            "tilt_y" -> { need(0); sensors.tiltY().finite().roundToLong() }
            "tilt_z" -> { need(0); sensors.tiltZ().finite().roundToLong() }
            "heading" -> { need(0); (sensors.heading().finite().roundToLong() % 360 + 360) % 360 }
            "light" -> { need(0); sensors.lux().finite().roundToLong().coerceAtLeast(0) }
            "battery" -> { need(0); sensors.batteryPercent().finite().roundToLong().coerceIn(0, 100) }
            "charging" -> { need(0); sensors.charging() }
            "now_hour" -> { need(0); sensors.hour().toLong() }
            "now_minute" -> { need(0); sensors.minute().toLong() }
            "now_second" -> { need(0); sensors.second().toLong() }
            "system_read" -> {
                need(2)
                charge(8)
                reading(data.read(str(a[0])), a[1])
            }
            "web_json" -> {
                need(3)
                charge(8)
                reading(data.json(str(a[0]), str(a[1])), a[2])
            }
            "show_number" -> {
                need(2)
                charge(CELLS)
                val number = a[0] as? Number ?: throw ToyRuntimeError("expected a number")
                val overflow = scene.showNumber(number, coord(a[1]))
                if (overflow == null) cancelAnimation() else showText(overflow)
                null
            }
            "show_text" -> {
                need(1)
                showText(str(a[0]))
                null
            }
            "elapsed" -> {
                need(0)
                val ms = now - bornAt
                (if (ms < 0 && now >= bornAt) now.toDouble() - bornAt.toDouble() else ms.toDouble()) / 1000.0
            }
            "stop" -> { need(0); throw StopSignal() }
            "wait" -> throw ToyRuntimeError("wait is a step of its own, not part of a sum")
            "game_mode" -> { need(1); keyCapture = truthy(a[0]); null }
            "show_frame" -> { need(1); showFrame(str(a[0])); null }
            "play_anim" -> { need(1, 3); playAnim(str(a[0]), a.getOrNull(1), a.getOrNull(2)); null }
            else -> throw ToyRuntimeError("unknown function '${e.fn}'")
        }
    }

    private fun makePoly(e: Call): ToyPoly {
        if (e.args.isEmpty()) throw ToyRuntimeError("poly needs at least one point")
        if (scene.polyCount >= MAX_POLYS) throw ToyRuntimeError("too many polys")
        val pts = e.args.map {
            val p = it as? Point ?: throw ToyRuntimeError("poly points look like (x,y)")
            Pt(coord(eval(p.x)), coord(eval(p.y)))
        }
        var tag: String? = null; var br = 100
        for ((k, v) in e.kwargs) {
            val value = eval(v)
            if (k == "tag") tag = str(value) else br = coord(value)
        }
        if (br !in 0..100) throw ToyRuntimeError("brightness must be 0..100")
        return scene.addPoly(pts, tag, br)
    }

    // ---- frames and animations ----------------------------------------------------------------

    private fun cancelAnimation() {
        animEvent?.let { queue.remove(it) }
        animEvent = null
        marquee = null
    }

    private fun showText(text: String) {
        if (text !== marquee) charge(text.length / 16)
        if (text == marquee) return
        charge(CELLS + text.length)
        cancelAnimation()
        marquee = text
        val message = text.trim()
        if (message.isEmpty()) {
            scene.setBase(null)
            return
        }
        // A missing glyph should not discard the rest of a phone reading.
        val strip = MarqueeFont.strip(message)
        val columns = if (strip.isNotEmpty()) strip else {
            MarqueeFont.strip(buildString(message.length) {
                for (i in message.indices) {
                    val c = message[i]
                    if (c.isLowSurrogate() && i > 0 && message[i - 1].isHighSurrogate()) continue
                    append(when {
                        c.isWhitespace() -> ' '
                        MarqueeFont.supports(c) -> c
                        else -> '?'
                    })
                }
            })
        }
        // Clear the entire panel for five 100 ms frames between the tail and the next head.
        val period = columns.size + GRID + 4
        animate(period, 100L, looping = true) { scene.showMarquee(columns, it, period) }
    }

    private fun showFrame(name: String) {
        val f = toy.framedata[name] ?: throw ToyRuntimeError("no frame named '$name'")
        cancelAnimation()
        scene.setBase(f)
    }

    private fun playAnim(name: String, dif: Any?, loop: Any?) {
        val a = toy.animation[name] ?: throw ToyRuntimeError("no animation named '$name'")
        if (a.frames.isEmpty()) { cancelAnimation(); return }
        charge(1 + a.frames.size / 16)
        for (f in a.frames) if (f !in toy.framedata) throw ToyRuntimeError("animation '$name' uses missing frame '$f'")
        val ms = intervalMs(if (dif == null) a.dif else dbl(dif))
        val looping = if (loop == null) a.loop else truthy(loop)
        cancelAnimation()
        animate(a.frames.size, ms, looping) { scene.setBase(toy.framedata[a.frames[it]]) }
    }

    /** One outstanding animation event, whether frames come from artwork or scrolling columns. */
    private fun animate(count: Int, ms: Long, looping: Boolean, draw: (Int) -> Unit) {
        var idx = 0
        draw(idx)
        fun step() {
            idx++
            if (idx == count) {
                if (!looping) { animEvent = null; return }
                idx = 0
            }
            draw(idx)
            animEvent = schedule(ms, ::step)
        }
        if (count > 1 || looping) animEvent = schedule(ms, ::step)
    }
}
