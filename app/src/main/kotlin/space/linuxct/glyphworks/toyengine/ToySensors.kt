package space.linuxct.glyphworks.toyengine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * What a toy may ask the phone. The engine never touches Android: the screen that plays a toy gives it
 * one of these, the builder's previews give it [DemoSensors], and tests give it whatever they need.
 */
interface ToySensors {
    /** Roll, -90..90 degrees. Positive when the RIGHT edge of the matrix is low. 0 when flat. */
    fun tiltX(): Double
    /** Pitch, -90..90 degrees. Positive when the TOP edge is low. 0 when flat. */
    fun tiltY(): Double
    /** How face up the phone is: 100 lying face up, 0 on its edge, -100 face down. */
    fun tiltZ(): Double
    /** Compass, 0..359 degrees clockwise from north. */
    fun heading(): Double
    /** Ambient light in lux. */
    fun lux(): Double
    fun batteryPercent(): Double
    fun charging(): Boolean
    fun hour(): Int
    fun minute(): Int
    fun second(): Int
    /** Counts up by one for every shake. Only changes matter. */
    fun shakeCount(): Long
}

/** A phone lying flat on a table, facing north, with nothing happening. What a toy sees when it cannot know better. */
object NoSensors : ToySensors {
    override fun tiltX() = 0.0
    override fun tiltY() = 0.0
    override fun tiltZ() = 100.0
    override fun heading() = 0.0
    override fun lux() = 150.0
    override fun batteryPercent() = 100.0
    override fun charging() = false
    override fun hour() = 12
    override fun minute() = 0
    override fun second() = 0
    override fun shakeCount() = 0L
}

/**
 * A phone being turned and shaken for you, so a previewed toy visibly does something. Everything is a
 * function of [clock] alone, so a preview is the same every time.
 */
class DemoSensors(private val clock: ToyClock) : ToySensors {
    private fun t() = clock.nowMs() / 1000.0
    private fun wave(period: Double, phase: Double = 0.0) = sin(2 * PI * (t() / period + phase))
    override fun tiltX() = 40 * wave(5.0)
    override fun tiltY() = 40 * wave(7.0, 0.25)
    override fun tiltZ() = 100 * cos(Math.toRadians(maxOf(kotlin.math.abs(tiltX()), kotlin.math.abs(tiltY()))))
    override fun heading() = ((t() * 20) % 360 + 360) % 360
    override fun lux() = 200 + 180 * wave(11.0)
    override fun batteryPercent() = 72.0
    override fun charging() = false
    override fun hour() = (clock.nowMs() / 3_600_000 % 24).toInt()
    override fun minute() = (clock.nowMs() / 60_000 % 60).toInt()
    override fun second() = (clock.nowMs() / 1000 % 60).toInt()
    override fun shakeCount() = clock.nowMs() / 6000
}
