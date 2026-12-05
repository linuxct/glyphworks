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

sealed interface Stmt

/** [target] is a [Name] or an [Attr] on `x`/`y`. */
data class Assign(val target: Expr, val value: Expr) : Stmt
data class ExprStmt(val e: Expr) : Stmt

/** [orelse] is null when there is no `else`. An empty body is written `pass`. */
data class If(val branches: List<Pair<Expr, List<Stmt>>>, val orelse: List<Stmt>?) : Stmt
data class ForEach(val v: String, val tag: String?, val body: List<Stmt>) : Stmt

enum class LoopMode { HOLD, ASYNC }

/** `while every(sec,cond):` is [LoopMode.HOLD]; `while every_bg(sec,cond):` is [LoopMode.ASYNC]. */
data class While(val cond: Expr, val every: Double, val mode: LoopMode, val body: List<Stmt>) : Stmt

data class ToyProgram(
    val onStart: List<Stmt> = emptyList(),
    val onPress: List<Stmt> = emptyList(),
    val onTick: List<Stmt> = emptyList(),
)

class ToyParseException(val line: Int, message: String) : Exception("line $line: $message")

object ToyCode {
    /** Questions a toy can ask the phone: all take no arguments. */
    val SENSORS = setOf("shaken", "tilt_x", "tilt_y", "tilt_z", "heading", "light", "battery", "charging", "now_hour", "now_minute", "now_second", "elapsed")
    val BUILTINS = setOf("random", "poly", "anim_done", "show_frame", "play_anim", "stop", "wait", "game_mode", "abs", "min", "max") + SENSORS
    val RESERVED = setOf("def", "if", "elif", "else", "for", "in", "while", "pass", "and", "or", "not", "True", "False") +
        BUILTINS + setOf("every", "every_bg", "polys")
    const val MAX_DEPTH = 48

    fun parse(src: String): ToyProgram = ToyParser(src).parseProgram()
    fun serialize(p: ToyProgram): String = ToySerializer.program(p)
}
