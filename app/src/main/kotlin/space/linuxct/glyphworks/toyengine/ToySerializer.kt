package space.linuxct.glyphworks.toyengine

import java.math.BigDecimal

/** Deterministic minified Python: one space per indent level, no spaces except around keywords. */
internal object ToySerializer {
    fun program(p: ToyProgram): String {
        val sb = StringBuilder()
        fun hook(name: String, body: List<Stmt>) {
            if (body.isEmpty()) return
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append("def ").append(name).append("():")
            block(sb, body, 1)
        }
        hook("on_start", p.onStart); hook("on_press", p.onPress); hook("on_tick", p.onTick)
        return sb.toString()
    }

    private fun block(sb: StringBuilder, body: List<Stmt>, d: Int) {
        if (body.isEmpty()) { line(sb, d, "pass"); return }
        for (s in body) stmt(sb, s, d)
    }

    private fun line(sb: StringBuilder, d: Int, text: String) {
        sb.append('\n'); repeat(d) { sb.append(' ') }; sb.append(text)
    }

    private fun stmt(sb: StringBuilder, s: Stmt, d: Int) {
        when (s) {
            is Assign -> line(sb, d, "${expr(s.target)}=${expr(s.value)}")
            is ExprStmt -> line(sb, d, expr(s.e))
            is If -> {
                s.branches.forEachIndexed { n, (c, b) ->
                    line(sb, d, (if (n == 0) "if " else "elif ") + expr(c) + ":"); block(sb, b, d + 1)
                }
                s.orelse?.let { line(sb, d, "else:"); block(sb, it, d + 1) }
            }
            is ForEach -> {
                line(sb, d, "for ${s.v} in polys(${s.tag?.let { str(it) } ?: ""}):"); block(sb, s.body, d + 1)
            }
            is While -> {
                val fn = if (s.mode == LoopMode.HOLD) "every" else "every_bg"
                line(sb, d, "while $fn(${num(s.every)},${expr(s.cond)}):"); block(sb, s.body, d + 1)
            }
        }
    }

    fun num(d: Double): String {
        val s = BigDecimal(d.toString()).stripTrailingZeros().toPlainString()
        return if ('.' in s) s else "$s.0"
    }

    private fun str(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n"); '\t' -> sb.append("\\t")
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    private fun prec(e: Expr): Int = when (e) {
        is Bin -> binPrec(e.op)
        is Unary -> if (e.op == "not") 3 else 7
        else -> 8
    }

    private fun binPrec(op: String) = when (op) {
        "or" -> 1; "and" -> 2
        "==", "!=", "<", "<=", ">", ">=" -> 4
        "+", "-" -> 5
        else -> 6
    }

    private fun sub(e: Expr, min: Int, spaced: Boolean = false): String = expr(e, spaced).let { if (prec(e) < min) "($it)" else it }

    /** [spaced] is for people to read (`x > 3 and y`); the stored form is never spaced. */
    fun expr(e: Expr, spaced: Boolean = false): String = when (e) {
        is IntLit -> e.v.toString()
        is FloatLit -> num(e.v)
        is StrLit -> str(e.v)
        is BoolLit -> if (e.v) "True" else "False"
        is Name -> e.id
        is Attr -> sub(e.obj, 8, spaced) + "." + e.name
        is Point -> "(${expr(e.x, spaced)},${expr(e.y, spaced)})"
        is Call -> e.fn + "(" + (e.args.map { expr(it, spaced) } + e.kwargs.map { "${it.first}=${expr(it.second, spaced)}" }).joinToString(if (spaced) ", " else ",") + ")"
        is MethodCall -> sub(e.obj, 8, spaced) + "." + e.name + "(" + e.args.joinToString(if (spaced) ", " else ",") { expr(it, spaced) } + ")"
        is Unary -> if (e.op == "not") "not " + sub(e.e, 3, spaced) else "-" + sub(e.e, 7, spaced)
        is Bin -> {
            val p = binPrec(e.op)
            val cmp = p == 4
            val sp = if (spaced || e.op == "and" || e.op == "or") " ${e.op} " else e.op
            sub(e.l, if (cmp) p + 1 else p, spaced) + sp + sub(e.r, p + 1, spaced)
        }
    }
}
