package space.linuxct.glyphworks.toyengine.editor

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.*

class ExprKindsTest {
    private val ctx = EditorContext(vars = listOf("n", "p"), polyVars = listOf("p", "q"), tags = listOf("t"))

    @Test fun everyKindHasADefaultThatClassifiesAsItself() {
        for (k in ExprKind.entries) {
            val e = ExprKinds.default(k, ctx)
            assertEquals(k, ExprKinds.kindOf(e))
            val code = "def on_start():\n r=${ToySerializer.expr(e)}"
            assertEquals(e, (ToyCode.parse(code).onStart[0] as Assign).value)
        }
    }

    @Test fun defaultsWorkWithNothingKnownYet() {
        for (k in ExprKind.entries) ExprKinds.default(k, EditorContext())
    }

    @Test fun numbersParseAndPrintBothWays() {
        assertEquals(IntLit(5), ExprKinds.parseNumber("5"))
        assertEquals(Unary("-", IntLit(5)), ExprKinds.parseNumber(" -5 "))
        assertEquals(FloatLit(2.5), ExprKinds.parseNumber("2.5"))
        assertEquals(Unary("-", FloatLit(0.25)), ExprKinds.parseNumber("-0.25"))
        for (bad in listOf("", "-", "1.", ".5", "1e3", "--2", "abc", "1 2", "+3", "99999999999999999999")) assertNull(bad, ExprKinds.parseNumber(bad))
        for (t in listOf("0", "-3", "2.5", "-0.25", "120")) assertEquals(t, ExprKinds.numberText(ExprKinds.parseNumber(t)!!))
        assertNull(ExprKinds.numberText(Name("x")))
    }

    @Test fun convertKeepsOperandsAcrossTwoOperandShapes() {
        val cmp = Bin(">", Name("n"), IntLit(3))
        assertEquals(Bin("and", Name("n"), IntLit(3)), ExprKinds.convert(cmp, ExprKind.LOGIC, ctx))
        assertEquals(Bin("+", Name("n"), IntLit(3)), ExprKinds.convert(cmp, ExprKind.MATH, ctx))
        assertEquals(Unary("not", Name("n")), ExprKinds.convert(Name("n"), ExprKind.NOT, ctx).let { Unary("not", Name("n")) })
        assertEquals(cmp, ExprKinds.convert(cmp, ExprKind.COMPARE, ctx))
        assertEquals(ExprKinds.default(ExprKind.NUMBER, ctx), ExprKinds.convert(cmp, ExprKind.NUMBER, ctx))
    }

    @Test fun unusualExpressionsAreCustomNotMisclassified() {
        assertNull(ExprKinds.kindOf(Unary("-", Name("x"))))
        assertNull(ExprKinds.kindOf(Attr(Call("random", listOf(IntLit(1), IntLit(2))), "x")))
        assertNull(ExprKinds.kindOf(Call("random", listOf(IntLit(1)))))
        assertNull(ExprKinds.kindOf(MethodCall(Name("a"), "move", listOf(IntLit(1), IntLit(1)))))
        assertNull(ExprKinds.kindOf(Point(IntLit(1), IntLit(1))))
    }

    @Test fun prettyIsSpacedAndStillMeansTheSame() {
        val e = Bin("and", Bin(">", Name("x"), IntLit(3)), Unary("not", Attr(Name("o"), "collided")))
        assertEquals("x > 3 and not o.collided", ExprKinds.pretty(e))
        assertEquals("random(0, 12) + 1", ExprKinds.pretty(Bin("+", Call("random", listOf(IntLit(0), IntLit(12))), IntLit(1))))
        assertEquals("x>3 and not o.collided", ToySerializer.expr(e))
    }
}
