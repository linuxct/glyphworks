package space.linuxct.glyphworks.toyengine

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.editor.ExprKind
import space.linuxct.glyphworks.toyengine.editor.ExprKinds
import kotlin.random.Random

class FakeSensors : ToySensors {
    var x = 0.0; var y = 0.0; var z = 100.0; var head = 0.0; var lux = 150.0; var bat = 100.0; var chg = false
    var h = 12; var mi = 0; var sec = 0; var shakes = 0L
    override fun tiltX() = x
    override fun tiltY() = y
    override fun tiltZ() = z
    override fun heading() = head
    override fun lux() = lux
    override fun batteryPercent() = bat
    override fun charging() = chg
    override fun hour() = h
    override fun minute() = mi
    override fun second() = sec
    override fun shakeCount() = shakes
    fun shake() { shakes++ }
}

/** A toy running against pretend sensors and a clock the test moves. */
class SensorRun(code: String, toy: Toy = Toy(), val sensors: FakeSensors = FakeSensors(), seed: Int = 1) {
    val clock = ManualClock()
    val rt = ToyRuntime(toy.copy(code = code), clock, random = Random(seed), sensors = sensors).also { it.start() }
    fun run(ms: Long) = apply {
        val end = clock.t + ms
        while (true) {
            val due = rt.nextEventTime
            if (due == null || due > end) break
            clock.t = maxOf(clock.t, due); rt.advance()
        }
        clock.t = end; rt.advance()
    }
    fun press() = apply { rt.press() }
    fun v(n: String) = rt.vars[n]
    fun polys(tag: String? = null) = rt.scene.polys(tag)
    fun lit(): Map<Pair<Int, Int>, Int> = rt.render().withIndex().filter { it.value > 0 }.associate { (cellX(it.index) to cellY(it.index)) to it.value }
}

class ToySensorsTest {
    @Test fun everySensorReadsWhatThePhoneSays() {
        val s = FakeSensors().apply { x = 12.4; y = -30.6; z = -100.0; head = 271.0; lux = 80.0; bat = 42.0; chg = true; h = 7; mi = 8; sec = 9 }
        val r = SensorRun("def on_start():\n a=tilt_x()\n b=tilt_y()\n c=tilt_z()\n d=heading()\n e=light()\n f=battery()\n g=charging()\n h=now_hour()\n i=now_minute()\n j=now_second()", sensors = s)
        assertEquals(listOf<Any?>(12L, -31L, -100L, 271L, 80L, 42L, true, 7L, 8L, 9L), "abcdefghij".map { r.v(it.toString()) })
        assertTrue(r.rt.errors.isEmpty())
    }

    @Test fun shakenIsTrueOncePerShake() {
        val s = FakeSensors()
        val r = SensorRun("def on_start():\n n=0\n while every_bg(0.1,True):\n  if shaken():\n   n=n+1", sensors = s)
        r.run(500); assertEquals(0L, r.v("n"))
        s.shake(); r.run(500); assertEquals(1L, r.v("n"))
        r.run(1000); assertEquals(1L, r.v("n"))
        s.shake(); s.shake(); r.run(300); assertEquals("two shakes between two looks count as one", 2L, r.v("n"))
    }

    @Test fun aShakeBeforeTheToyStartedIsNotAShake() {
        val s = FakeSensors().apply { shakes = 5 }
        val r = SensorRun("def on_start():\n a=shaken()", sensors = s)
        assertEquals(false, r.v("a"))
    }

    @Test fun elapsedCountsSecondsFromStart() {
        val r = SensorRun("def on_start():\n while every_bg(0.1,True):\n  t=elapsed()")
        r.run(2500)
        assertEquals(2.5, r.v("t") as Double, 0.11)
    }

    @Test fun absMinMaxKeepWholeNumbersWhole() {
        val r = SensorRun("def on_start():\n a=abs(-3)\n b=abs(-2.5)\n c=min(4,9)\n d=max(4,9)\n e=max(2,7.5)\n f=min(1.5,2)")
        assertEquals(listOf<Any?>(3L, 2.5, 4L, 9L, 7.5, 1.5), "abcdef".map { r.v(it.toString()) })
    }

    @Test fun brokenSensorNumbersNeverCrashAToy() {
        val s = FakeSensors().apply { x = Double.NaN; y = Double.POSITIVE_INFINITY; head = Double.NaN; lux = -5.0; bat = 900.0 }
        val r = SensorRun("def on_start():\n a=tilt_x()\n b=tilt_y()\n c=heading()\n d=light()\n e=battery()", sensors = s)
        assertEquals(listOf<Any?>(0L, 0L, 0L, 0L, 100L), "abcde".map { r.v(it.toString()) })
        assertTrue(r.rt.errors.isEmpty())
    }

    @Test fun headingStaysInsideACircle() {
        for (h in listOf(-10.0, 359.6, 360.0, 725.0)) {
            val r = SensorRun("def on_start():\n a=heading()", sensors = FakeSensors().apply { head = h })
            assertTrue("$h -> ${r.v("a")}", (r.v("a") as Long) in 0..359)
        }
    }

    @Test fun sensorQuestionsTakeNoArguments() {
        val r = SensorRun("def on_start():\n a=tilt_x(3)\ndef on_press():\n b=5")
        assertEquals(1, r.rt.errors.size)
        r.press(); assertEquals("one bad line does not stop the toy", 5L, r.v("b"))
    }

    @Test fun withoutSensorsAToySeesAPhoneLyingStillOnATable() {
        val r = SensorRun("def on_start():\n a=tilt_x()\n b=tilt_z()\n c=shaken()", sensors = FakeSensors())
        assertEquals(listOf<Any?>(0L, 100L, false), "abc".map { r.v(it.toString()) })
    }

    @Test fun theDemoPhoneMovesSoPreviewsAreAlive() {
        var t = 0L
        val d = DemoSensors(ToyClock { t })
        val xs = (0..20).map { t = it * 700L; d.tiltX() }
        assertTrue(xs.max() > 20 && xs.min() < -20)
        t = 5999; val a = d.shakeCount(); t = 6001; assertEquals(a + 1, d.shakeCount())
        t = 123456; assertEquals(d.tiltY(), d.tiltY(), 0.0)           // the same instant is the same answer
        for (i in 0..200) { t = i * 997L; assertTrue(d.heading() in 0.0..360.0 && d.tiltZ() in -100.0..100.0 && d.hour() in 0..23) }
    }

    @Test fun theEditorKnowsEveryPhoneQuestionAndOffersThem() {
        for (fn in ToyCode.SENSORS) assertEquals(fn, ExprKind.SENSOR, ExprKinds.kindOf(Call(fn, emptyList())))
        assertEquals(ToyCode.SENSORS, ExprKinds.SENSOR_ORDER.toSet())
        assertNull("with arguments it is not a plain question", ExprKinds.kindOf(Call("tilt_x", listOf(IntLit(1)))))
        val d = ExprKinds.default(ExprKind.SENSOR, space.linuxct.glyphworks.toyengine.editor.EditorContext())
        assertEquals(ExprKind.SENSOR, ExprKinds.kindOf(d))
        // typed into a condition, it survives the round trip through the code view
        val src = "def on_tick():\n if tilt_x()>20 and not charging():\n  stop()\n"
        assertEquals(ToyCode.serialize(ToyCode.parse(src)), ToyCode.serialize(ToyCode.parse(ToyCode.serialize(ToyCode.parse(src)))))
    }

    @Test fun phoneQuestionsCannotBeUsedAsVariableNames() {
        assertThrows(ToyParseException::class.java) { ToyCode.parse("def on_start():\n heading=5\n") }
    }
}
