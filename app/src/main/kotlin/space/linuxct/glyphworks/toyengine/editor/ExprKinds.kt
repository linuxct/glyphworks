package space.linuxct.glyphworks.toyengine.editor

import space.linuxct.glyphworks.toyengine.*

/** What the editor knows about the toy, so chips can offer real names instead of a text box. */
data class EditorContext(
    val vars: List<String> = emptyList(),
    val polyVars: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val frames: List<String> = emptyList(),
    val animations: List<String> = emptyList(),
)

/** The shapes of expression the tap-to-build editor can make. Anything else is shown read-only. */
enum class ExprKind { NUMBER, TEXT, BOOL, VARIABLE, POLY_PROP, RANDOM, MATH, COMPARE, LOGIC, NOT, TOUCHING, ANIM_DONE, SENSOR }

object ExprKinds {
    val MATH_OPS = listOf("+", "-", "*", "/", "//", "%")
    val COMPARE_OPS = listOf("==", "!=", "<", "<=", ">", ">=")
    val LOGIC_OPS = listOf("and", "or")
    val POLY_PROPS = listOf("x", "y", "collided")

    /** The phone questions, in the order the editor offers them. */
    val SENSOR_ORDER = listOf("shaken", "tilt_x", "tilt_y", "tilt_z", "heading", "light", "battery", "charging", "now_hour", "now_minute", "now_second", "elapsed")

    fun kindOf(e: Expr): ExprKind? = when (e) {
        is IntLit, is FloatLit -> ExprKind.NUMBER
        is Unary -> if (e.op == "not") ExprKind.NOT else if (e.e is IntLit || e.e is FloatLit) ExprKind.NUMBER else null
        is BoolLit -> ExprKind.BOOL
        is StrLit -> ExprKind.TEXT
        is Name -> ExprKind.VARIABLE
        is Attr -> if (e.obj is Name && e.name in POLY_PROPS) ExprKind.POLY_PROP else null
        is Call -> when (e.fn) {
            "random" -> if (e.args.size == 2 && e.kwargs.isEmpty()) ExprKind.RANDOM else null
            "anim_done" -> if (e.args.isEmpty()) ExprKind.ANIM_DONE else null
            in ToyCode.SENSORS -> if (e.args.isEmpty() && e.kwargs.isEmpty()) ExprKind.SENSOR else null
            else -> null
        }
        is MethodCall -> if (e.name == "collided_with" && e.obj is Name && e.args.size == 1 && e.args[0] is Name) ExprKind.TOUCHING else null
        is Bin -> when (e.op) {
            in MATH_OPS -> ExprKind.MATH
            in COMPARE_OPS -> ExprKind.COMPARE
            else -> ExprKind.LOGIC
        }
        is Point -> null
    }

    /** What to show for a number: `-3`, `2.5`. Null when [e] is not a plain number. */
    fun numberText(e: Expr): String? = when {
        e is IntLit -> e.v.toString()
        e is FloatLit -> ToySerializer.expr(e)
        e is Unary && e.op == "-" && (e.e is IntLit || e.e is FloatLit) -> "-" + numberText(e.e)
        else -> null
    }

    /** Typed text to an expression; null while the text is not (yet) a number. */
    fun parseNumber(text: String): Expr? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val neg = t.startsWith("-")
        val body = if (neg) t.substring(1) else t
        val lit: Expr = body.toLongOrNull()?.takeIf { body.all { c -> c.isDigit() } }?.let { IntLit(it) }
            ?: Regex("\\d+\\.\\d+").matchEntire(body)?.let { FloatLit(body.toDouble()) }
            ?: return null
        return if (neg) Unary("-", lit) else lit
    }

    fun default(kind: ExprKind, ctx: EditorContext): Expr = when (kind) {
        ExprKind.NUMBER -> IntLit(0)
        ExprKind.TEXT -> StrLit(ctx.tags.firstOrNull() ?: "")
        ExprKind.BOOL -> BoolLit(true)
        ExprKind.VARIABLE -> Name(ctx.vars.firstOrNull() ?: "x")
        ExprKind.POLY_PROP -> Attr(Name(ctx.polyVars.firstOrNull() ?: "p"), "x")
        ExprKind.RANDOM -> Call("random", listOf(IntLit(0), IntLit(12)))
        ExprKind.MATH -> Bin("+", Name(ctx.vars.firstOrNull() ?: "x"), IntLit(1))
        ExprKind.COMPARE -> Bin("==", Name(ctx.vars.firstOrNull() ?: "x"), IntLit(0))
        ExprKind.LOGIC -> Bin("and", BoolLit(true), BoolLit(true))
        ExprKind.NOT -> Unary("not", BoolLit(false))
        ExprKind.TOUCHING -> {
            val a = ctx.polyVars.getOrNull(0) ?: "a"
            val b = ctx.polyVars.getOrNull(1) ?: ctx.polyVars.getOrNull(0) ?: "b"
            MethodCall(Name(a), "collided_with", listOf(Name(b)))
        }
        ExprKind.ANIM_DONE -> Call("anim_done", emptyList())
        ExprKind.SENSOR -> Call(SENSOR_ORDER.first(), emptyList())
    }

    /** Switches [e] to [kind], carrying operands across when both sides are two-operand shapes. */
    fun convert(e: Expr, kind: ExprKind, ctx: EditorContext): Expr {
        if (kindOf(e) == kind) return e
        val d = default(kind, ctx)
        val (l, r) = if (e is Bin) e.l to e.r else if (e is Unary && e.op == "not") e.e to null else null to null
        return when {
            d is Bin && l != null && r != null -> d.copy(l = l, r = r)
            d is Bin && l != null -> d.copy(l = l)
            d is Unary && d.op == "not" && l != null -> d.copy(e = l)
            else -> d
        }
    }

    fun withOp(e: Bin, op: String) = e.copy(op = op)

    /** One line for a person to read, never raw minified syntax. */
    fun pretty(e: Expr): String = ToySerializer.expr(e, spaced = true)
}
