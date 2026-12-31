package space.linuxct.glyphworks.toyengine

private enum class K { NUM, STR, NAME, OP, NEWLINE, INDENT, DEDENT, EOF }
private data class Tok(val k: K, val text: String, val line: Int, val marks: Int = 0)

// Only full-line comments shaped like a Toy statement are editable blocks. Ordinary
// notes and trailing comments stay comments; hashes inside quoted text are literal.
private val commentedStatement = Regex(
    """(?:(?:def|if|elif|else|for|while)\b.*:\s*(?:#.*)?$|pass\s*(?:#.*)?$|""" +
        """[A-Za-z_][\w.]*\s*(?:=(?!=)|\())""",
)

private fun tokenize(src: String): List<Tok> {
    // Allow formatting and comments in a paste without tokenizing arbitrarily large input.
    if (src.length > 4 * ToyBudget.MAX_BYTES) throw ToyParseException(1, "source is too long")
    val out = ArrayList<Tok>()
    val indents = ArrayList<Int>().apply { add(0) }
    val lines = src.replace("\r", "").split('\n')
    var lastLine = 1
    for ((i, raw) in lines.withIndex()) {
        val ln = i + 1
        lastLine = ln
        var ind = 0
        while (ind < raw.length && raw[ind] == ' ') ind++
        if (ind < raw.length && raw[ind] == '\t') throw ToyParseException(ln, "tabs are not allowed")
        if (ind == raw.length) continue
        var p = ind
        var marks = 0
        if (raw[p] == '#') {
            do {
                marks++
                p++
                val start = p
                while (p < raw.length && raw[p] == ' ') p++
                // Allow both "  # action()" and a # before the original indentation.
                if (p > start) ind += p - start - if (ind == 0) 0 else 1
            } while (p < raw.length && raw[p] == '#')
            if (!commentedStatement.matchesAt(raw, p)) continue
            if (raw.startsWith("def ", p) && raw[0] == '#') ind = 0
        }
        if (ind > indents.last()) { indents.add(ind); out.add(Tok(K.INDENT, "", ln)) }
        else while (ind < indents.last()) {
            indents.removeAt(indents.size - 1)
            if (ind > indents.last()) throw ToyParseException(ln, "inconsistent indentation")
            out.add(Tok(K.DEDENT, "", ln))
        }
        while (p < raw.length) {
            val c = raw[p]
            when {
                c == ' ' -> p++
                c == '#' -> p = raw.length
                c.isDigit() -> {
                    var q = p
                    while (q < raw.length && raw[q].isDigit()) q++
                    if (q + 1 < raw.length && raw[q] == '.' && raw[q + 1].isDigit()) {
                        q++
                        while (q < raw.length && raw[q].isDigit()) q++
                    }
                    out.add(Tok(K.NUM, raw.substring(p, q), ln)); p = q
                }
                c == '_' || (c in 'a'..'z') || (c in 'A'..'Z') -> {
                    var q = p
                    while (q < raw.length && (raw[q] == '_' || raw[q] in 'a'..'z' || raw[q] in 'A'..'Z' || raw[q].isDigit())) q++
                    out.add(Tok(K.NAME, raw.substring(p, q), ln, marks)); p = q
                }
                c == '"' || c == '\'' -> {
                    val sb = StringBuilder()
                    var q = p + 1
                    while (true) {
                        if (q >= raw.length) throw ToyParseException(ln, "unterminated string")
                        val d = raw[q]
                        if (d == c) break
                        if (d == '\\') {
                            q++
                            if (q >= raw.length) throw ToyParseException(ln, "unterminated string")
                            sb.append(when (raw[q]) { 'n' -> '\n'; 't' -> '\t'; else -> raw[q] })
                        } else sb.append(d)
                        q++
                    }
                    out.add(Tok(K.STR, sb.toString(), ln)); p = q + 1
                }
                else -> {
                    val two = if (p + 1 < raw.length) raw.substring(p, p + 2) else ""
                    if (two in setOf("==", "!=", "<=", ">=", "//")) { out.add(Tok(K.OP, two, ln)); p += 2 }
                    else if (c in "+-*/%<>=(),.:") { out.add(Tok(K.OP, c.toString(), ln)); p++ }
                    else throw ToyParseException(ln, "unexpected character '$c'")
                }
            }
        }
        out.add(Tok(K.NEWLINE, "", ln))
    }
    while (indents.size > 1) { indents.removeAt(indents.size - 1); out.add(Tok(K.DEDENT, "", lastLine)) }
    out.add(Tok(K.EOF, "", lastLine))
    return out
}

internal class ToyParser(src: String) {
    val requests = ToyRequests()
    private val t = tokenize(src)
    private var i = 0
    private var depth = 0

    private fun peek() = t[i]
    private fun next() = t[i++]
    private fun fail(msg: String, tok: Tok = peek()): Nothing = throw ToyParseException(tok.line, msg)
    private fun isOp(s: String) = peek().k == K.OP && peek().text == s
    private fun isWord(s: String) = peek().k == K.NAME && peek().text == s
    private fun expectOp(s: String) { if (!isOp(s)) fail("expected '$s'"); i++ }
    private fun expectWord(s: String) { if (!isWord(s)) fail("expected '$s'"); i++ }
    private fun expectNewline() { if (peek().k != K.NEWLINE) fail("unexpected '${peek().text}'"); i++ }
    private inline fun <T> nested(f: () -> T): T {
        if (++depth > ToyCode.MAX_DEPTH) fail("nested too deeply")
        try { return f() } finally { depth-- }
    }

    // Each disabled ancestor accounts for one # on every line below it. An
    // additional # belongs to this block and survives re-enabling its parent.
    private fun disabled(inherited: Int): Boolean = when (peek().marks) {
        inherited -> false
        inherited + 1 -> true
        in 0 until inherited -> fail("add # to every line in the disabled block, or enable its parent")
        else -> fail("too many # marks for this block")
    }

    fun parseProgram(): ToyProgram {
        val hooks = HashMap<String, List<Stmt>>()
        var disabledHooks = emptySet<String>()
        while (peek().k != K.EOF) {
            val off = disabled(0)
            expectWord("def")
            val nameTok = next()
            if (nameTok.k != K.NAME || nameTok.text !in setOf("on_start", "on_press", "on_tick"))
                fail("only on_start, on_press and on_tick may be defined", nameTok)
            if (nameTok.text in hooks) fail("${nameTok.text} defined twice", nameTok)
            expectOp("("); expectOp(")"); expectOp(":")
            if (off) disabledHooks = disabledHooks + nameTok.text
            hooks[nameTok.text] = block(nameTok.marks)
        }
        return ToyProgram(hooks["on_start"].orEmpty(), hooks["on_press"].orEmpty(), hooks["on_tick"].orEmpty(), disabledHooks)
    }

    private fun block(inherited: Int): List<Stmt> = nested {
        expectNewline()
        if (peek().k != K.INDENT) fail("expected an indented block")
        i++
        val out = ArrayList<Stmt>()
        while (peek().k != K.DEDENT && peek().k != K.EOF) {
            statement(disabled(inherited))?.let(out::add)
        }
        if (peek().k == K.DEDENT) i++
        out
    }

    private fun statement(off: Boolean): Stmt? {
        val tok = peek()
        if (tok.k == K.NAME) when (tok.text) {
            "pass" -> { i++; expectNewline(); return null }
            "if" -> return ifStmt(off)
            "for" -> return forStmt(off)
            "while" -> return whileStmt(off)
            "elif", "else" -> fail("'${tok.text}' needs a matching if at the same indentation")
            "def", "in" -> fail("unexpected '${tok.text}'")
        }
        val e = expr()
        if (isOp("=")) {
            i++
            val ok = e is Name || (e is Attr && e.obj is Name && e.name in setOf("x", "y"))
            if (!ok) fail("can only assign to a variable or a poly's x / y", tok)
            if (e is Name && e.id in ToyCode.RESERVED) fail("'${e.id}' is reserved", tok)
            val v = expr(); expectNewline()
            return Assign(e, v, off)
        }
        if (e !is Call && e !is MethodCall) fail("expected a statement", tok)
        expectNewline()
        return ExprStmt(e, off)
    }

    private fun ifStmt(off: Boolean): Stmt {
        val inherited = peek().marks
        val branches = ArrayList<Pair<Expr, List<Stmt>>>()
        var disabledElifs: MutableSet<Int>? = null
        do {
            if (branches.isNotEmpty() && disabled(inherited)) {
                if (disabledElifs == null) disabledElifs = mutableSetOf()
                disabledElifs.add(branches.size)
            }
            val header = next()
            val condition = expr()
            expectOp(":")
            branches.add(condition to block(header.marks))
        } while (isWord("elif"))
        var orelse: List<Stmt>? = null
        var elseDisabled = false
        if (isWord("else")) {
            elseDisabled = disabled(inherited)
            val header = next()
            expectOp(":")
            orelse = block(header.marks)
        }
        return If(branches, orelse, off, disabledElifs.orEmpty(), elseDisabled)
    }

    private fun forStmt(off: Boolean): Stmt {
        val header = next()
        val v = next()
        if (v.k != K.NAME || v.text in ToyCode.RESERVED) fail("bad loop variable", v)
        expectWord("in"); expectWord("polys"); expectOp("(")
        var tag: String? = null
        if (peek().k == K.STR) tag = next().text
        expectOp(")"); expectOp(":")
        return ForEach(v.text, tag, block(header.marks), off)
    }

    private fun whileStmt(off: Boolean): Stmt {
        val header = next()
        val f = next()
        val mode = when (f.text) { "every" -> LoopMode.HOLD; "every_bg" -> LoopMode.ASYNC; else -> fail("use while every(sec,cond) or while every_bg(sec,cond)", f) }
        expectOp("(")
        val n = next()
        if (n.k != K.NUM) fail("the interval must be a plain number", n)
        val sec = n.text.toDouble()
        expectOp(","); val cond = expr(); expectOp(")"); expectOp(":")
        return While(cond, sec, mode, block(header.marks), off)
    }

    fun expr(): Expr = subexpression().also { checkHeight(it, 1) }

    private fun subexpression(): Expr = nested { orExpr() }

    // The grammar parses operator and member chains iteratively. Bound the resulting tree too:
    // the editor, serializer and interpreter all walk it recursively.
    private fun checkHeight(e: Expr, height: Int) {
        if (height > ToyCode.MAX_DEPTH) fail("expression is too deeply nested")
        val child = height + 1
        when (e) {
            is Unary -> checkHeight(e.e, child)
            is Attr -> checkHeight(e.obj, child)
            is Bin -> { checkHeight(e.l, child); checkHeight(e.r, child) }
            is Point -> { checkHeight(e.x, child); checkHeight(e.y, child) }
            is MethodCall -> { checkHeight(e.obj, child); e.args.forEach { checkHeight(it, child) } }
            is Call -> { e.args.forEach { checkHeight(it, child) }; e.kwargs.forEach { checkHeight(it.second, child) } }
            is Name, is IntLit, is FloatLit, is StrLit, is BoolLit -> Unit
        }
    }

    private fun orExpr(): Expr {
        var l = andExpr()
        while (isWord("or")) { i++; l = Bin("or", l, andExpr()) }
        return l
    }
    private fun andExpr(): Expr {
        var l = notExpr()
        while (isWord("and")) { i++; l = Bin("and", l, notExpr()) }
        return l
    }
    private fun notExpr(): Expr = nested {
        if (isWord("not")) { i++; Unary("not", notExpr()) } else cmpExpr()
    }
    private val cmpOps = setOf("==", "!=", "<", "<=", ">", ">=")
    private fun cmpExpr(): Expr {
        val l = addExpr()
        if (peek().k == K.OP && peek().text in cmpOps) {
            val op = next().text
            val r = addExpr()
            if (peek().k == K.OP && peek().text in cmpOps) fail("chained comparisons are not supported")
            return Bin(op, l, r)
        }
        return l
    }
    private fun addExpr(): Expr {
        var l = mulExpr()
        while (isOp("+") || isOp("-")) { val op = next().text; l = Bin(op, l, mulExpr()) }
        return l
    }
    private fun mulExpr(): Expr {
        var l = unaryExpr()
        while (isOp("*") || isOp("/") || isOp("//") || isOp("%")) { val op = next().text; l = Bin(op, l, unaryExpr()) }
        return l
    }
    private fun unaryExpr(): Expr = nested {
        if (isOp("-")) { i++; Unary("-", unaryExpr()) } else postfix()
    }

    private fun postfix(): Expr {
        var e = atom()
        while (isOp(".")) {
            i++
            val n = next()
            if (n.k != K.NAME) fail("expected a name after '.'", n)
            e = if (isOp("(")) MethodCall(e, n.text, args(null).first) else Attr(e, n.text)
        }
        return e
    }

    private fun args(fn: String?): Pair<List<Expr>, List<Pair<String, Expr>>> {
        expectOp("(")
        val pos = ArrayList<Expr>(); val kw = ArrayList<Pair<String, Expr>>()
        if (!isOp(")")) while (true) {
            if (peek().k == K.NAME && t[i + 1].k == K.OP && t[i + 1].text == "=") {
                val k = next().text; i++
                if (fn != "poly" || k !in setOf("tag", "brightness")) fail("unexpected keyword '$k'")
                kw.add(k to subexpression())
            } else {
                if (kw.isNotEmpty()) fail("positional argument after keyword")
                pos.add(subexpression())
            }
            if (isOp(",")) i++ else break
        }
        expectOp(")")
        return pos to kw
    }

    // Variables and short-circuit expressions can change type at runtime.
    private fun canBeText(e: Expr, depth: Int = 1): Boolean = when (e) {
        is StrLit, is Name -> true
        is Attr -> e.name == "tag"
        // A flat chain of '+' operators hasn't passed the expression height check yet.
        is Bin -> e.op == "or" || e.op == "and" || (e.op == "+" && depth < ToyCode.MAX_DEPTH &&
            canBeText(e.l, depth + 1) && canBeText(e.r, depth + 1))
        is Call -> (e.fn == "system_read" || e.fn == "web_json") && e.args.last() is StrLit
        else -> false
    }

    private fun atom(): Expr {
        val tok = next()
        return when (tok.k) {
            K.NUM -> if ('.' in tok.text) FloatLit(tok.text.toDouble())
            else FloatLitOrInt(tok)
            K.STR -> StrLit(tok.text)
            K.NAME -> when (tok.text) {
                "True" -> BoolLit(true)
                "False" -> BoolLit(false)
                else -> if (isOp("(")) {
                    if (tok.text !in ToyCode.BUILTINS) fail("unknown function '${tok.text}'", tok)
                    val (p, k) = args(tok.text)
                    requests.declare(tok.text, p, tok.line, active = tok.marks == 0)
                    if (tok.text == "show_number" && (p.size != 2 || ((p[1] as? IntLit)?.v ?: -1L) !in 0L..2L)) {
                        fail("show_number needs a number and a precision of 0, 1 or 2", tok)
                    }
                    if (tok.text == "show_text" && (p.size != 1 || !canBeText(p[0]))) {
                        fail("show_text needs one text value", tok)
                    }
                    Call(tok.text, p, k)
                } else {
                    if (tok.text in ToyCode.RESERVED) fail("unexpected '${tok.text}'", tok)
                    Name(tok.text)
                }
            }
            K.OP -> if (tok.text == "(") {
                val a = subexpression()
                if (isOp(",")) { i++; val b = subexpression(); expectOp(")"); Point(a, b) } else { expectOp(")"); a }
            } else fail("unexpected '${tok.text}'", tok)
            else -> fail("unexpected end of input", tok)
        }
    }

    private fun FloatLitOrInt(tok: Tok): Expr =
        tok.text.toLongOrNull()?.let { IntLit(it) } ?: fail("number too large", tok)
}
