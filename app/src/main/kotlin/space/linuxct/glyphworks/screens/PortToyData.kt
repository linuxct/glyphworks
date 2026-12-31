package space.linuxct.glyphworks.screens

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.weather.WeatherStatus
import space.linuxct.glyphworks.toyengine.LocalSample
import space.linuxct.glyphworks.toyengine.ToyData
import space.linuxct.glyphworks.toyengine.ToyRequests
import java.time.LocalDate

/** Same permission checks, weather cache and mobile subscription as the built-in toys. */
internal class PortToyData private constructor(
    private val ports: Ports,
    private val extra: ToyData?,
    private val activateWeather: Boolean,
    private val keys: Collection<String>,
) : ToyData {
    constructor(ports: Ports, id: String, requests: ToyRequests) : this(
        ports, if (requests.needsConsent) ports.toyData?.open(id, requests) else null, requests.needsWeather, requests.keys,
    ) {
        // Tick-only toys never query awaitingSystemSample before the first tick.
        phone?.snapshot()
    }

    private class Field(val kind: PhoneStatusKind, val read: (PhoneStatusSnapshot) -> Any?)

    companion object {
        private const val FIRST_STATUS_TIMEOUT_MS = 1_000L
        private val fields = mapOf(
            "cell.bars" to Field(PhoneStatusKind.CELLULAR) { it.cellular?.bars?.toLong() },
            "cell.network" to Field(PhoneStatusKind.CELLULAR) { it.cellular?.network },
            "cell.data_enabled" to Field(PhoneStatusKind.CELLULAR) { it.cellular?.dataEnabled },
            "wifi.bars" to Field(PhoneStatusKind.WIFI) { it.wifi?.bars?.toLong() },
            "wifi.connected" to Field(PhoneStatusKind.WIFI) { it.wifi?.connected },
            "airplane" to Field(PhoneStatusKind.AIRPLANE) { it.airplane },
            "hotspot" to Field(PhoneStatusKind.HOTSPOT) { it.hotspot },
            "flashlight" to Field(PhoneStatusKind.FLASHLIGHT) { it.flashlight },
            "ringer" to Field(PhoneStatusKind.RINGER) { it.ringer?.name },
        )

        /** A single local reading. Don't subscribe to weather or open the toy's other sources. */
        suspend fun preview(ports: Ports, key: String): Any? {
            val data = PortToyData(ports, null, false, listOf(key))
            return data.read(key, data.awaitStatus())
        }

        /** One callback wait and one consistent snapshot for the whole preview, not one timeout per key. */
        fun previewSampler(ports: Ports, keys: Collection<String>): LocalSample {
            val data = PortToyData(ports, null, false, keys)
            var first = true
            return { values ->
                // A missing callback must not delay every subsequent Android poll.
                val snapshot = if (first) data.awaitStatus() else data.phone?.snapshot()
                first = false
                for (key in keys) data.read(key, snapshot)?.let { values[key] = it }
            }
        }
    }

    private val phone = ports.phoneStatus.takeIf { keys.any(fields::containsKey) }

    private fun awaiting(snapshot: PhoneStatusSnapshot): Boolean = snapshot.pending.isNotEmpty() && keys.any { key ->
        val field = fields[key]
        field != null && field.kind in snapshot.pending && field.read(snapshot) == null
    }

    private suspend fun awaitStatus(): PhoneStatusSnapshot? {
        val port = phone ?: return null
        val current = port.snapshot()
        if (!awaiting(current)) return current
        val updates = port.updates ?: return current
        return withTimeoutOrNull(FIRST_STATUS_TIMEOUT_MS) { updates.first { !awaiting(it) } } ?: updates.value
    }

    // Playback never waits on the render thread. ToyRuntime bounds the initial on_start deferral.
    override val awaitingSystemSample get() = phone?.snapshot()?.let(::awaiting) == true || extra?.awaitingSystemSample == true

    init { if (activateWeather) ports.weather.setActive(true) }

    private var batteryAt = Long.MIN_VALUE
    private var watts: Double? = null
    private fun chargeWatts(): Double? {
        val now = ports.clock.elapsedMillis()
        if (batteryAt == Long.MIN_VALUE || now - batteryAt >= 1_000) {
            watts = ports.battery.chargeWatts()?.toDouble()
            batteryAt = now
        }
        return watts
    }

    private var lastDay = Long.MIN_VALUE
    private lateinit var date: LocalDate

    private fun localDate(): LocalDate {
        val clock = ports.clock
        val day = Math.floorDiv(clock.nowMillis() + clock.utcOffsetMinutes() * 60_000L, 86_400_000L)
        if (day != lastDay) {
            date = LocalDate.ofEpochDay(day)
            lastDay = day
        }
        return date
    }

    override fun read(key: String): Any? = read(key, null)

    private fun read(key: String, status: PhoneStatusSnapshot?): Any? = when (key) {
        "date.year" -> localDate().year.toLong()
        "date.month" -> localDate().monthValue.toLong()
        "date.day" -> localDate().dayOfMonth.toLong()
        "date.weekday" -> localDate().dayOfWeek.value.toLong()
        "date.day_of_year" -> localDate().dayOfYear.toLong()
        "time.unix" -> Math.floorDiv(ports.clock.nowMillis(), 1000L)
        "time.utc_offset_minutes" -> ports.clock.utcOffsetMinutes().toLong()
        "battery.watts" -> chargeWatts()
        "network.received_bytes" -> ports.speed.totalRxBytes().takeIf { it >= 0 }
        "weather.status" -> ports.weather.snapshot().status.name
        "weather.temperature_c", "weather.condition", "weather.is_day", "weather.pressure_hpa" -> {
            val snapshot = ports.weather.snapshot()
            if (snapshot.status != WeatherStatus.READY && snapshot.status != WeatherStatus.STALE) null
            else when (key) {
                "weather.temperature_c" -> snapshot.temperatureC
                "weather.condition" -> snapshot.condition?.name
                "weather.is_day" -> snapshot.isDay
                else -> snapshot.surfacePressureHpa
            }
        }
        else -> {
            val field = fields[key]
            if (field == null) extra?.read(key) else field.read(status ?: ports.phoneStatus.snapshot())
        }
    }

    override fun json(url: String, path: String) = extra?.json(url, path)

    override fun close() {
        extra?.close()
        if (activateWeather) ports.weather.setActive(false)
    }
}
