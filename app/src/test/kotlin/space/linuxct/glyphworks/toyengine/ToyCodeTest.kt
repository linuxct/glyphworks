package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test

class ToyCodeTest {
    private fun canon(src: String) = ToyCode.serialize(ToyCode.parse(src))
    private fun roundTrips(src: String) {
        val p = ToyCode.parse(src)
        val s = ToyCode.serialize(p)
        assertEquals(p, ToyCode.parse(s))
        assertEquals(s, ToyCode.serialize(ToyCode.parse(s)))
        assertEquals(s, ToyCode.serialize(ToyTree.from(p).toProgram()))
    }

    @Test fun minifiesDeterministically() {
        val src = """
            def on_start():
                x = 1 + 2 * 3
                o = poly( (0, 0), (2, -1), tag = "a" )   # comment
            def on_tick():
                if x > 3 and not x == 9 :
                    pass
                elif x<1:
                    x=0
                else:
                    stop()
        """.trimIndent()
        assertEquals(
            "def on_start():\n x=1+2*3\n o=poly((0,0),(2,-1),tag=\"a\")\n" +
                "def on_tick():\n if x>3 and not x==9:\n  pass\n elif x<1:\n  x=0\n else:\n  stop()",
            canon(src),
        )
        roundTrips(src)
    }

    @Test fun parenthesesOnlyWhereTheyMatter() {
        for (e in listOf("(1+2)*3", "1-(2-3)", "1-2-3", "-(1+2)", "-x.y", "not (a and b)", "(a or b) and c", "a or b and c", "2*-3", "--3", "(a<b)==c", "1.5", "100.0", "0.00001")) {
            val p = ToyCode.parse("def on_start():\n x=$e")
            val s = ToyCode.serialize(p)
            assertEquals(p, ToyCode.parse(s))
        }
        assertEquals("def on_start():\n x=(1+2)*3", canon("def on_start():\n x = ( 1 + 2 ) * 3"))
        assertEquals("def on_start():\n x=1+2*3", canon("def on_start():\n x = 1 + (2 * 3)"))
        assertEquals("def on_start():\n x=1-(2-3)", canon("def on_start():\n x=1-(2-3)"))
    }

    @Test fun whileForms() {
        val src = "def on_tick():\n while every(0.5,x<3):\n  x=x+1\n while every_bg(1.0,True):\n  for o in polys(\"c\"):\n   o.move(-1,0)\n  for p in polys():\n   p.destroy()"
        assertEquals(src, canon(src)); roundTrips(src)
        val w = ToyCode.parse(src).onTick[0] as While
        assertEquals(LoopMode.HOLD, w.mode); assertEquals(0.5, w.every, 0.0)
    }

    @Test fun emptyHooksOmittedAndPassKept() {
        assertEquals("", canon(""))
        assertEquals("", canon("def on_press():\n pass")) // an empty hook is dropped
        assertEquals("def on_tick():\n if x:\n  pass", canon("def on_start():\n pass\ndef on_tick():\n if x:\n  pass"))
    }

    @Test fun attributeAssignmentAndStrings() {
        val src = "def on_start():\n o.x=5\n o.y=o.y-1\n s=\"a\\\"b\\\\c\\nd\""
        assertEquals(src, canon(src)); roundTrips(src)
    }

    @Test fun rejectsBadCode() {
        val bad = listOf(
            "x=1", "def foo():\n pass", "def on_start():\n pass\ndef on_start():\n pass",
            "def on_start():\n x=", "def on_start():\n\tx=1", "def on_start():\n  x=1\n y=2",
            "def on_start():\n x=1<2<3", "def on_start():\n nope()", "def on_start():\n 5", "def on_start():\n poly((0,0),color=1)",
            "def on_start():\n while x:\n  pass", "def on_start():\n while every(x,True):\n  pass",
            "def on_start():\n for o in polys():\n", "def on_start():\n x=\"abc", "def on_start():\n and=1",
            "def on_start():\n o.tag=1", "def on_start():\n x=99999999999999999999", "def on_start():\n if x:\n pass",
        )
        for (b in bad) try { ToyCode.parse(b); fail("accepted: $b") } catch (_: ToyParseException) {}
    }

    @Test fun nestingIsBounded() {
        val chain = "def on_start():\n x=" + List(ToyCode.MAX_DEPTH) { "1" }.joinToString("+")
        roundTrips(chain)
        assertThrows(ToyParseException::class.java) { ToyCode.parse("$chain+1") }
        val deepExpr = "def on_start():\n x=" + "(".repeat(5000) + "1" + ")".repeat(5000)
        try { ToyCode.parse(deepExpr); fail() } catch (_: ToyParseException) {}
        val deepNot = "def on_start():\n x=" + "not ".repeat(5000) + "1"
        try { ToyCode.parse(deepNot); fail() } catch (_: ToyParseException) {}
        val deepNeg = "def on_start():\n x=" + "-".repeat(5000) + "1"
        try { ToyCode.parse(deepNeg); fail() } catch (_: ToyParseException) {}
        val sb = StringBuilder("def on_start():\n")
        for (d in 1..200) sb.append(" ".repeat(d)).append("if x:\n")
        sb.append(" ".repeat(201)).append("pass")
        try { ToyCode.parse(sb.toString()); fail() } catch (_: ToyParseException) {}
    }

    @Test fun treeKeepsStructureAndAssignsIds() {
        val p = ToyCode.parse("def on_start():\n x=1\n if x:\n  y=2\n  z=3\n else:\n  pass")
        val tree = ToyTree.from(p)
        val ids = mutableListOf<Int>()
        fun walk(n: TNode) { ids.add(n.id); when (n) { is TIf -> { n.branches.forEach { it.body.forEach(::walk) }; n.orelse?.forEach(::walk) }; is TFor -> n.body.forEach(::walk); is TWhile -> n.body.forEach(::walk); else -> {} } }
        tree.start.forEach(::walk)
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(p, tree.toProgram())
    }
}
