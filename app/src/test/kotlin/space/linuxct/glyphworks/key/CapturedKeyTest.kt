package space.linuxct.glyphworks.key

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.*
import space.linuxct.glyphworks.core.*
import space.linuxct.glyphworks.key.CapturedKey.Outcome
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.screens.ToyScreen

class CapturedKeyTest {
    private val k = CapturedKey()

    @Test fun aShortPressIsTheToysAndOnlyOnceItIsReleased() {
        k.down(); assertEquals(Outcome.TOY_PRESS, k.up())
        assertEquals("a release with no press is nothing", Outcome.NONE, k.up())
    }

    @Test fun manyFastPressesAreEachOneToyPressNeverADoublePressShortcut() {
        repeat(20) { k.down(); assertEquals(Outcome.TOY_PRESS, k.up()) }
    }

    @Test fun aLongPressNeverAlsoReachesTheToy() {
        k.down(); assertEquals(Outcome.NONE, k.held(1000)); assertEquals(Outcome.NONE, k.up())
    }

    @Test fun twoLongPressesCloseTogetherLeave() {
        k.down(); assertEquals(Outcome.NONE, k.held(1_000)); k.up()
        k.down(); assertEquals(Outcome.EXIT, k.held(2_500)); assertEquals(Outcome.NONE, k.up())
    }

    @Test fun twoLongPressesFarApartDoNot() {
        k.down(); k.held(1_000); k.up()
        k.down(); assertEquals(Outcome.NONE, k.held(1_000 + CapturedKey.EXIT_WINDOW_MS + 1)); k.up()
        k.down(); assertEquals("but that one now counts as the first of a new pair", Outcome.EXIT, k.held(1_000 + CapturedKey.EXIT_WINDOW_MS + 500))
    }

    @Test fun aShortPressBetweenForgetsTheFirstLongOneSoPlayNeverExitsByAccident() {
        k.down(); k.held(1_000); k.up()
        k.down(); assertEquals(Outcome.TOY_PRESS, k.up())
        k.down(); assertEquals(Outcome.NONE, k.held(2_000)); k.up()
    }

    @Test fun holdingOnForeverIsOneLongPressNotMany() {
        k.down(); assertEquals(Outcome.NONE, k.held(0)); assertEquals(Outcome.NONE, k.held(100)); assertEquals(Outcome.NONE, k.held(5_000))
        k.up(); k.down(); assertEquals(Outcome.EXIT, k.held(1_000))
    }

    @Test fun aTimerThatFiresAfterReleaseDoesNothing() {
        k.down(); k.up(); assertEquals(Outcome.NONE, k.held(600))
        k.down(); assertEquals(Outcome.TOY_PRESS, k.up())          // and does not leave a half-counted long press behind
    }

    @Test fun resetForgetsEverything() {
        k.down(); k.held(0); k.up(); k.reset()
        k.down(); assertEquals(Outcome.NONE, k.held(10)); k.up()
    }
}

class GameModeTest {
    private val frames = mapOf("a" to ToyFrame(listOf(cellId(6, 6))))
    private fun toy(code: String) = Toy(framedata = frames, code = code)

    private fun manager(h: TestHarness, vararg codes: String): Pair<ScreenManager, List<ToyScreen>> {
        val screens = codes.mapIndexed { i, c -> ToyScreen("toy:t$i") { toy(c) } }
        h.prefs.putString(PrefKeys.SCREEN_ORDER, screens.joinToString(",") { it.id })
        return h.manager(screens) to screens
    }

    @Test fun aToyAsksForTheKeyInItsOwnCodeAndCanGiveItBack() {
        val h = TestHarness(13)
        val s = ToyScreen("toy:x") { toy("def on_start():\n game_mode(True)\ndef on_press():\n game_mode(False)") }
        s.onActivate(h.context)
        assertTrue(s.capturesKey)
        s.onEvent(Events.CHANGE); assertFalse(s.capturesKey)
        s.onDeactivate(); assertFalse(s.capturesKey)
    }

    @Test fun otherToysNeverCaptureTheKey() {
        val h = TestHarness(13)
        val s = ToyScreen("toy:x") { toy("def on_start():\n show_frame(\"a\")") }; s.onActivate(h.context)
        assertFalse(s.capturesKey); assertFalse(space.linuxct.glyphworks.screens.DinoScreen().capturesKey)
    }

    @Test fun theManagerKnowsWhenTheScreenOnTheMatrixHasTheKey() {
        val h = TestHarness(13)
        val (m, _) = manager(h, "def on_start():\n game_mode(True)", "def on_start():\n show_frame(\"a\")")
        assertFalse(m.keyCaptured())                       // no session yet
        m.startSession()
        assertTrue(m.keyCaptured())
        m.next(); assertFalse(m.keyCaptured())
        m.next(); assertTrue(m.keyCaptured())
        m.stopSession(); assertFalse(m.keyCaptured())
    }

    @Test fun capturedPressesGoStraightToTheToyAndTwoLongPressesChangeToy() {
        val h = TestHarness(13)
        // one dot per press that reaches the toy, so the picture counts them
        val (m, _) = manager(h, "def on_start():\n game_mode(True)\n n=0\ndef on_press():\n poly((1+n%9,6))\n n=n+1", "def on_start():\n show_frame(\"a\")")
        m.startSession()
        val router = KeyActionRouter(object : SessionControl { override val sessionShouldRun = true; override fun revive() {} }, m, h.scheduler, h.prefs)
        val gesture = CapturedKey()
        repeat(9) { gesture.down(); if (gesture.up() == Outcome.TOY_PRESS) router.capturedPress() }
        assertEquals("every one of 9 quick presses reached the toy", 9, h.output.last().count { it > 0 })
        assertEquals("and none of them changed toy", "toy:t0", m.currentScreen().id)
        gesture.down(); gesture.held(0); gesture.up()
        gesture.down(); if (gesture.held(1_000) == Outcome.EXIT) router.capturedExit()
        assertEquals("toy:t1", m.currentScreen().id)
        assertFalse(m.keyCaptured())
        assertEquals("nothing was left running on the old toy", 1, h.output.last().count { it > 0 })
    }
}

class WaitStepTest {
    private fun r(code: String) = Harness(code, Toy(framedata = mapOf("a" to ToyFrame(listOf(1))))).start()

    @Test fun waitDelaysTheStepsAfterItAndNothingElse() {
        val h = r("def on_start():\n a=1\n wait(2.5)\n b=2\n wait(0.5)\n c=3\ndef on_tick():\n t=1")
        assertEquals(1L, h.v("a")); assertNull(h.v("b"))
        h.run(2_499); assertNull(h.v("b")); assertEquals("ticks keep running while it waits", 1L, h.v("t"))
        h.run(1); assertEquals(2L, h.v("b")); assertNull(h.v("c"))
        h.run(500); assertEquals(3L, h.v("c"))
    }

    @Test fun waitInsideALoopSetsTheRhythm() {
        val h = r("def on_start():\n n=0\n while every_bg(0.05,True):\n  n=n+1\n  wait(1.0)")
        h.run(5_000)
        assertTrue("n=${h.v("n")}", (h.v("n") as Long) in 5L..6L)
    }

    @Test fun waitDelaysAReactionToAPress() {
        val h = r("def on_start():\n n=0\ndef on_press():\n wait(1.0)\n n=n+1")
        h.press(); h.run(900); assertEquals(0L, h.v("n")); h.run(200); assertEquals(1L, h.v("n"))
    }

    @Test fun waitUsesTheMinimumIntervalAndCapsAtAnHour() {
        val h = r("def on_start():\n wait(0)\n a=1\n wait(0.001)\n b=1")
        h.run(50); assertEquals(1L, h.v("a")); h.run(50); assertEquals(1L, h.v("b"))
        val g = r("def on_start():\n wait(99999999)\n z=1")
        g.run(3_599_000); assertNull(g.v("z")); g.run(2_000); assertEquals(1L, g.v("z"))
    }

    @Test fun waitCanUseVariablesAndRandom() {
        val h = r("def on_start():\n d=2\n wait(d*0.5)\n a=1\n wait(random(1,1))\n b=1")
        h.run(1_000); assertEquals(1L, h.v("a")); assertNull(h.v("b")); h.run(1_000); assertEquals(1L, h.v("b"))
    }

    @Test fun waitMisuseIsAnErrorNotACrash() {
        for (code in listOf("def on_start():\n x=wait(1)\n y=1", "def on_start():\n wait()\n y=1", "def on_start():\n wait(\"a\")\n y=1", "def on_start():\n wait(1,2)\n y=1")) {
            val h = try { r(code) } catch (_: ToyParseException) { continue }
            assertTrue(code, h.rt.errors.isNotEmpty()); assertNull(h.v("y"))
        }
    }

    @Test fun stopEndsAWaitingBranch() {
        val h = r("def on_start():\n wait(5)\n a=1\ndef on_press():\n stop()")
        h.press(); h.run(10_000); assertNull(h.v("a")); assertTrue(h.rt.stopped)
    }

    @Test fun waitRoundTripsThroughTheEditorFormat() {
        val code = "def on_start():\n wait(1.5)\n game_mode(True)\n game_mode(False)"
        assertEquals(code, ToyCode.serialize(ToyCode.parse(code)))
        assertEquals(ToyCode.parse(code), ToyTree.from(ToyCode.parse(code)).toProgram())
    }

    @Test fun gameModeIsASwitch() {
        val h = r("def on_start():\n game_mode(True)\ndef on_press():\n game_mode(not 0)")
        assertTrue(h.rt.keyCapture)
        val g = r("def on_start():\n game_mode(True)\n game_mode(False)"); assertFalse(g.rt.keyCapture)
        val e = r("def on_start():\n game_mode()\n y=1"); assertTrue(e.rt.errors.isNotEmpty())
    }
}
