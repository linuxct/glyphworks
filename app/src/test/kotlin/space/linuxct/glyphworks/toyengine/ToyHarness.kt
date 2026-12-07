package space.linuxct.glyphworks.toyengine

import kotlin.random.Random

class ManualClock(var t: Long = 0) : ToyClock {
    override fun nowMs() = t
}

class Harness(code: String, toy: Toy = Toy(), seed: Int = 1, tickMs: Long = 100) {
    val clock = ManualClock()
    val rt = ToyRuntime(toy.copy(code = code), clock, random = Random(seed), tickMs = tickMs)
    fun start() = apply { rt.start() }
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
    fun v(name: String) = rt.vars[name]
}

fun frameOf(vararg ids: Int) = ToyFrame(ids.toList())
