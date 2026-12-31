package space.linuxct.glyphworks.toyengine

sealed interface Expr
data class IntLit(val v: Long) : Expr
data class FloatLit(val v: Double) : Expr
data class StrLit(val v: String) : Expr
data class BoolLit(val v: Boolean) : Expr
data class Name(val id: String) : Expr
data class Attr(val obj: Expr, val name: String) : Expr

/** A builtin call such as `random(0,5)` or `poly((0,0),(2,0),tag="x")`. */
data class Call(val fn: String, val args: List<Expr>, val kwargs: List<Pair<String, Expr>> = emptyList()) : Expr
data class MethodCall(val obj: Expr, val name: String, val args: List<Expr>) : Expr

/** `(x,y)`, only meaningful as a `poly` point. */
data class Point(val x: Expr, val y: Expr) : Expr

/** `op` is `-` or `not`. */
data class Unary(val op: String, val e: Expr) : Expr

/** `op` is one of + - * / // % == != < <= > >= and or. */
data class Bin(val op: String, val l: Expr, val r: Expr) : Expr

/** Only the local switch is stored. A disabled ancestor suppresses the whole subtree. */
sealed interface Stmt { val disabled: Boolean }

/** [target] is a [Name] or an [Attr] on `x`/`y`. */
data class Assign(val target: Expr, val value: Expr, override val disabled: Boolean = false) : Stmt
data class ExprStmt(val e: Expr, override val disabled: Boolean = false) : Stmt

/** [orelse] is null when there is no `else`. An empty body is written `pass`. */
data class If(
    val branches: List<Pair<Expr, List<Stmt>>>,
    val orelse: List<Stmt>?,
    override val disabled: Boolean = false,
    val disabledElifs: Set<Int> = emptySet(),
    val elseDisabled: Boolean = false,
) : Stmt
data class ForEach(val v: String, val tag: String?, val body: List<Stmt>, override val disabled: Boolean = false) : Stmt

enum class LoopMode { HOLD, ASYNC }

/** `while every(sec,cond):` is [LoopMode.HOLD]; `while every_bg(sec,cond):` is [LoopMode.ASYNC]. */
data class While(val cond: Expr, val every: Double, val mode: LoopMode, val body: List<Stmt>, override val disabled: Boolean = false) : Stmt

data class ToyProgram(
    val onStart: List<Stmt> = emptyList(),
    val onPress: List<Stmt> = emptyList(),
    val onTick: List<Stmt> = emptyList(),
    val disabledHooks: Set<String> = emptySet(),
) {
    /** Prune once, before scheduling or validation. Disabled conditions, waits and
     * loops never run, and a disabled-only tick handler doesn't start a timer. */
    internal fun executable(): ToyProgram {
        val start = if ("on_start" in disabledHooks) emptyList() else active(onStart)
        val press = if ("on_press" in disabledHooks) emptyList() else active(onPress)
        val tick = if ("on_tick" in disabledHooks) emptyList() else active(onTick)
        return if (start === onStart && press === onPress && tick === onTick && disabledHooks.isEmpty()) this
        else ToyProgram(start, press, tick)
    }

    private fun active(body: List<Stmt>): List<Stmt> = body.mapChanges { _, stmt ->
        if (stmt.disabled) null else when (stmt) {
            is Assign, is ExprStmt -> stmt
            is ForEach -> active(stmt.body).let { if (it === stmt.body) stmt else stmt.copy(body = it) }
            is While -> active(stmt.body).let { if (it === stmt.body) stmt else stmt.copy(body = it) }
            is If -> {
                val branches = stmt.branches.mapChanges { index, branch ->
                    if (index in stmt.disabledElifs) null else active(branch.second).let {
                        if (it === branch.second) branch else branch.first to it
                    }
                }
                val other = if (stmt.elseDisabled) null else stmt.orelse?.let(::active)
                if (branches === stmt.branches && other === stmt.orelse) stmt else If(branches, other)
            }
        }
    }

    /** Reuse unchanged lists, including the entire tree for ordinary programs. */
    private inline fun <T : Any> List<T>.mapChanges(transform: (Int, T) -> T?): List<T> {
        var changed: ArrayList<T>? = null
        for (i in indices) {
            val item = this[i]
            val next = transform(i, item)
            if (next !== item && changed == null) {
                changed = ArrayList(size)
                for (j in 0 until i) changed.add(this[j])
            }
            if (next != null) changed?.add(next)
        }
        return changed ?: this
    }
}

class ToyParseException(val line: Int, message: String) : Exception("line $line: $message")

object ToyCode {
    /** Questions a toy can ask the phone: all take no arguments. */
    val SENSORS = setOf("shaken", "tilt_x", "tilt_y", "tilt_z", "heading", "light", "battery", "charging", "now_hour", "now_minute", "now_second", "elapsed")
    private val original = setOf("random", "poly", "anim_done", "show_frame", "play_anim", "stop", "wait", "game_mode", "abs", "min", "max") + SENSORS
    val BUILTINS = original + setOf("system_read", "web_json", "show_number", "show_text")
    // Existing files may have used a new call name as a variable. Only '(' starts a call.
    val RESERVED = setOf("def", "if", "elif", "else", "for", "in", "while", "pass", "and", "or", "not", "True", "False") +
        original + setOf("every", "every_bg", "polys")
    const val MAX_DEPTH = 48

    fun parse(src: String): ToyProgram = ToyParser(src).parseProgram()
    fun serialize(p: ToyProgram): String = ToySerializer.program(p)
}
