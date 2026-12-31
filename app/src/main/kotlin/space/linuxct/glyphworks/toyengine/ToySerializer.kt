package space.linuxct.glyphworks.toyengine

import java.math.BigDecimal

/** Deterministic minified Python: one space per indent level, no spaces except around keywords. */
internal object ToySerializer {
    fun program(p: ToyProgram): String {
        val sb = StringBuilder()
        fun hook(name: String, body: List<Stmt>) {
            val disabled = name in p.disabledHooks
            if (body.isEmpty() && !disabled) return
            if (sb.isNotEmpty()) sb.append('\n')
            if (disabled) sb.append('#')
            sb.append("def ").append(name).append("():")
            block(sb, body, 1, if (disabled) 1 else 0)
        }
        hook("on_start", p.onStart); hook("on_press", p.onPress); hook("on_tick", p.onTick)
        return sb.toString()
    }

    private fun block(sb: StringBuilder, body: List<Stmt>, d: Int, inherited: Int) {
        fun line(text: String, marks: Int) {
            sb.append('\n')
            repeat(d) { sb.append(' ') }
            repeat(marks) { sb.append('#') }
            sb.append(text)
        }
        fun suite(header: String, children: List<Stmt>, marks: Int) {
            line(header, marks)
            block(sb, children, d + 1, marks)
        }
        var empty = true
        for (s in body) {
            val marks = if (s.disabled) inherited + 1 else inherited
            if (!s.disabled) empty = false
            when (s) {
                is Assign -> line("${expr(s.target)}=${expr(s.value)}", marks)
                is ExprStmt -> line(expr(s.e), marks)
                is If -> {
                    s.branches.forEachIndexed { n, (c, b) ->
                        val header = (if (n == 0) "if " else "elif ") + expr(c) + ":"
                        suite(header, b, if (n in s.disabledElifs) marks + 1 else marks)
                    }
                    s.orelse?.let { suite("else:", it, if (s.elseDisabled) marks + 1 else marks) }
                }
                is ForEach -> suite("for ${s.v} in polys(${s.tag?.let { str(it) } ?: ""}):", s.body, marks)
                is While -> {
                    val fn = if (s.mode == LoopMode.HOLD) "every" else "every_bg"
                    suite("while $fn(${num(s.every)},${expr(s.cond)}):", s.body, marks)
                }
            }
        }
        // Keep the active code valid even for readers that simply strip comments.
        if (empty) line("pass", inherited)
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
