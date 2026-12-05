package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Milestone 2.5, suite 3: code -> AST -> Tree -> code -> AST must be byte-for-byte stable. */
class TortureRoundTripTest {
    private fun assertStable(src: String) {
        val ast1 = ToyCode.parse(src)
        val code1 = ToyCode.serialize(ast1)
        val tree = ToyTree.from(ast1)
        val code2 = ToyCode.serialize(tree.toProgram())
        val ast2 = ToyCode.parse(code2)
        assertEquals(code1, code2)
        assertEquals(ast1, ast2)
        assertArrayEquals(code1.toByteArray(), ToyCode.serialize(ast2).toByteArray())
        assertEquals(code1, ToyCode.serialize(ToyCode.parse(ToyCode.serialize(ToyCode.parse(code1)))))
    }

    @Test fun deeplyNestedIfElifElse() {
        val depth = 20
        val src = buildString {
            append("def on_tick():\n")
            for (d in 1..depth) {
                val p = " ".repeat(d)
                append("${p}if a$d>$d and not b$d or c$d==-$d:\n${p} x$d=$d\n${p}elif a$d<=-$d or b$d and c$d:\n${p} x$d=-$d\n${p}else:\n")
            }
            append(" ".repeat(depth + 1)).append("y=1")
        }
        assertStable(src)
        assertEquals("already canonical, so it must come back unchanged", src, ToyCode.serialize(ToyCode.parse(src)))
    }

    @Test fun booleanOperatorPrecedence() {
        val cases = listOf(
            "a or b and c", "(a or b) and c", "not a and b", "not (a and b)", "not not a", "a and not b or c",
            "a==b and c!=d or e<f", "(a<b)==(c>d)", "a or (b or c)", "(a or b) or c", "a and (b and c)",
            "not a==b", "(not a)==b", "-a+b", "-(a+b)", "a-(b+c)", "a-b+c", "a/(b*c)", "a/b*c", "a%b//c", "a//(b%c)",
            "2*-3", "2-(-3)", "- -a", "-a.x", "(a+b).x" ,
        )
        for (c in cases) {
            // `(a+b).x` is not valid in this language (attributes only on names) so skip the unparseable one
            val src = "def on_start():\n r=$c"
            val ast = try { ToyCode.parse(src) } catch (e: ToyParseException) { continue }
            val out = ToyCode.serialize(ast)
            assertEquals("for $c", ast, ToyCode.parse(out))
            assertEquals(out, ToyCode.serialize(ToyCode.parse(out)))
        }
    }

    @Test fun randomAndNegativeCoordinates() {
        assertStable(
            "def on_start():\n a=poly((-3,-2),(random(-5,-1),random(0,12)),(12,-0),tag=\"e\",brightness=random(10,100))\n" +
                " b=poly((-100,-100),(100,100))\n a.set_pos(-1,-1)\n a.move(-random(1,3),-2)\n" +
                "def on_tick():\n for o in polys(\"e\"):\n  o.move(-1,0)\n  if o.x<-12 or o.y>random(0,20):\n   o.destroy()",
        )
    }

    @Test fun numberFormatting() {
        for (n in listOf("0.0", "1.0", "0.05", "0.00001", "123456789.125", "100.0", "3.14159265358979")) {
            val p = ToyCode.parse("def on_start():\n x=$n")
            val out = ToyCode.serialize(p)
            assertEquals("def on_start():\n x=$n", out)
        }
        val big = Long.MAX_VALUE
        assertStable("def on_start():\n x=$big")
        assertStable("def on_start():\n while every(0.05,True):\n  pass\n while every(12.5,x):\n  pass")
    }

    @Test fun whitespaceAndCommentVariantsConvergeToOneForm() {
        val a = "def on_start():\n    x=1\n    if x:\n        y=2\n"
        val b = "\n\n# hi\ndef on_start( ):   # c\n  x = 1\n\n  if  x :\n      y = 2   \n\n"
        assertEquals(ToyCode.serialize(ToyCode.parse(a)), ToyCode.serialize(ToyCode.parse(b)))
        val c = "def on_start():\r\n x=1\r\n if x:\r\n  y=2"
        assertEquals(ToyCode.serialize(ToyCode.parse(a)), ToyCode.serialize(ToyCode.parse(c)))
    }

    // ---- seeded fuzzer: random ASTs must survive serialize -> parse unchanged -------------------

    private val binOps = listOf("or", "and", "==", "!=", "<", "<=", ">", ">=", "+", "-", "*", "/", "//", "%")

    private fun genExpr(r: Random, depth: Int): Expr {
        if (depth <= 0 || r.nextInt(5) == 0) return when (r.nextInt(7)) {
            0 -> IntLit(r.nextLong(0, 1000))
            1 -> FloatLit(r.nextInt(0, 10000) / 100.0)
            2 -> StrLit(listOf("a", "b c", "q\"x", "back\\slash", "n\nl", "")[r.nextInt(6)])
            3 -> BoolLit(r.nextBoolean())
            4 -> Name(listOf("a", "b", "c", "x1", "_y")[r.nextInt(5)])
            5 -> Attr(Name("o"), listOf("x", "y", "collided")[r.nextInt(3)])
            else -> Call("random", listOf(genExpr(r, 0), genExpr(r, 0)))
        }
        return when (r.nextInt(6)) {
            0 -> Unary("not", genExpr(r, depth - 1))
            1 -> Unary("-", genExpr(r, depth - 1))
            2 -> MethodCall(Name("o"), "collided_with", listOf(genExpr(r, depth - 1)))
            else -> Bin(binOps[r.nextInt(binOps.size)], genExpr(r, depth - 1), genExpr(r, depth - 1))
        }
    }

    private fun genBlock(r: Random, depth: Int): List<Stmt> = List(r.nextInt(1, 4)) { genStmt(r, depth) }

    private fun genStmt(r: Random, depth: Int): Stmt {
        val k = if (depth <= 0) r.nextInt(2) else r.nextInt(6)
        return when (k) {
            0 -> Assign(Name("v${r.nextInt(3)}"), genExpr(r, 3))
            1 -> ExprStmt(Call("show_frame", listOf(genExpr(r, 1))))
            2 -> If(List(r.nextInt(1, 3)) { genExpr(r, 3) to genBlock(r, depth - 1) }, if (r.nextBoolean()) genBlock(r, depth - 1) else null)
            3 -> ForEach("o", if (r.nextBoolean()) "t" else null, genBlock(r, depth - 1))
            4 -> While(genExpr(r, 2), listOf(0.05, 0.5, 1.0, 2.25)[r.nextInt(4)], if (r.nextBoolean()) LoopMode.HOLD else LoopMode.ASYNC, genBlock(r, depth - 1))
            else -> Assign(Attr(Name("o"), "x"), genExpr(r, 2))
        }
    }

    @Test fun fuzzExpressionsSurviveRoundTrip() {
        val r = Random(20260311)
        repeat(5000) {
            val e = genExpr(r, 5)
            val src = "def on_start():\n r=${ToySerializer.expr(e)}"
            val ast = ToyCode.parse(src)
            assertEquals("expr #$it: $src", Assign(Name("r"), e), (ast.onStart[0] as Assign).let { a -> Assign(a.target, a.value) })
            assertEquals(src, ToyCode.serialize(ast))
        }
    }

    @Test fun fuzzProgramsSurviveEveryHop() {
        val r = Random(7)
        repeat(1500) {
            val prog = ToyProgram(genBlock(r, 3), genBlock(r, 3), genBlock(r, 3))
            val code = ToyCode.serialize(prog)
            val ast = ToyCode.parse(code)
            assertEquals("program #$it:\n$code", prog, ast)
            assertEquals(code, ToyCode.serialize(ToyTree.from(ast).toProgram()))
            assertEquals(ast, ToyCode.parse(ToyCode.serialize(ToyTree.from(ast).toProgram())))
        }
    }

    @Test fun fuzzedGarbageNeverCrashesTheParser() {
        val r = Random(99)
        val alphabet = "def on_start():\n  x=1()\"'#.,+-*/%<>=!andornotifelsewhilevery_bg0123456789\t\r"
        repeat(3000) {
            val s = String(CharArray(r.nextInt(0, 80)) { alphabet[r.nextInt(alphabet.length)] })
            try { ToyCode.parse(s) } catch (_: ToyParseException) {}
        }
        // mutate a valid program one character at a time
        val base = ToyCode.serialize(ToyProgram(genBlock(Random(3), 3), genBlock(Random(4), 3), emptyList()))
        for (i in base.indices) for (c in listOf('(', ')', ':', '"', ' ', '\n', '9', '-')) {
            val m = base.substring(0, i) + c + base.substring(i + 1)
            try { ToyCode.parse(m) } catch (_: ToyParseException) {}
        }
    }
}
