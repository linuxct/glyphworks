package space.linuxct.glyphworks.toyengine

/** GlyphWorks keys are part of the toy file format. An Android alternative is a separate,
 * consent-gated read, not an alias: the units, subscription or return type can be different. */
internal class PhoneReading(
    val title: String,
    val detail: String,
    val fallback: Expr = Unary("-", IntLit(1)),
    val androidKey: String? = null,
    private val keywords: String = "",
) {
    fun matches(key: String, words: List<String>) = words.all { word ->
        title.contains(word, true) || key.contains(word, true) || keywords.contains(word, true)
    }
}

private const val DATE = "java.time.LocalDate.now"
private const val PHONE = "android.telephony.TelephonyManager"

internal val phoneReadings = mapOf(
    "cell.bars" to PhoneReading("Cellular signal bars", "GlyphWorks converts the active data SIM’s signal level to 1–5 bars. Requires Phone permission. Android reports 0–4 for the default subscription.",
        androidKey = "$PHONE.getSignalStrength.getLevel", keywords = "mobile strength reception network"),
    "wifi.bars" to PhoneReading("Wi-Fi signal bars", "GlyphWorks converts Android’s signal strength in dBm to 1–5 bars while connected.",
        androidKey = "android.net.wifi.WifiManager.getConnectionInfo.getRssi", keywords = "wifi strength reception rssi"),
    "weather.temperature_c" to PhoneReading("Outdoor temperature (°C)", "Open-Meteo, not a phone sensor. Enable Weather and allow approximate location.",
        Unary("-", IntLit(999)), keywords = "weather celsius outside local"),
    "battery.watts" to PhoneReading("Charging power (W)", "GlyphWorks estimates watts from battery current and voltage while charging. This is not the charger’s rated power.", keywords = "charge wattage"),
    "cell.network" to PhoneReading("Cellular network type", "GlyphWorks shows 2G, 3G, 4G or 5G for the active data SIM. Requires Phone permission. Android returns a numeric network type.",
        StrLit(""), "$PHONE.getDataNetworkType", "mobile generation 5g lte"),
    "cell.data_enabled" to PhoneReading("Mobile data enabled", "GlyphWorks follows the active data SIM. Requires Phone permission. The Android getter uses the default subscription.",
        BoolLit(false), "$PHONE.isDataEnabled", "cellular"),
    "wifi.connected" to PhoneReading("Wi-Fi connected", "GlyphWorks checks Wi-Fi association. A connection doesn’t guarantee internet access.", BoolLit(false)),
    "network.received_bytes" to PhoneReading("Data received (bytes)", "Total bytes received across all interfaces since boot, from Android TrafficStats. This is not a speed.", keywords = "traffic network download"),
    "ringer" to PhoneReading("Ringer mode", "GlyphWorks converts Android’s numeric ringer mode to SOUND, VIBRATE or SILENT.",
        StrLit(""), "android.media.AudioManager.getRingerMode", "silent vibrate sound"),
    "airplane" to PhoneReading("Airplane mode", "GlyphWorks follows Android’s global airplane mode setting.", BoolLit(false), keywords = "flight"),
    "hotspot" to PhoneReading("Wi-Fi hotspot", "GlyphWorks listens for Android tethering changes. On older phones the initial state can be unknown.", BoolLit(false), keywords = "wifi tethering"),
    "flashlight" to PhoneReading("Flashlight", "GlyphWorks listens for camera torch changes. True if any torch is on.", BoolLit(false), keywords = "torch"),
    "weather.condition" to PhoneReading("Weather condition", "GlyphWorks groups Open-Meteo codes into names such as CLEAR, RAIN and SNOW. Requires Weather and approximate location.", StrLit("")),
    "weather.is_day" to PhoneReading("Daylight", "Open-Meteo reports whether it’s daytime at the weather location. Requires Weather and approximate location.", BoolLit(false), keywords = "day night"),
    "weather.pressure_hpa" to PhoneReading("Surface pressure (hPa)", "Open-Meteo surface pressure, not a barometer reading. Requires Weather and approximate location.", keywords = "atmospheric"),
    "weather.status" to PhoneReading("Weather status", "GlyphWorks reports the state of its weather data, such as DISABLED, NO_PERMISSION, READY or STALE.", StrLit("")),
    "date.day" to PhoneReading("Day of the month", "Local calendar day, 1–31.", androidKey = "$DATE.getDayOfMonth"),
    "date.month" to PhoneReading("Month", "Local calendar month, 1–12.", androidKey = "$DATE.getMonthValue"),
    "date.year" to PhoneReading("Year", "Local calendar year.", androidKey = "$DATE.getYear"),
    "date.weekday" to PhoneReading("Day of the week", "Local weekday, Monday = 1 through Sunday = 7.", androidKey = "$DATE.getDayOfWeek.getValue"),
    "date.day_of_year" to PhoneReading("Day of the year", "Local calendar day, 1–365 or 366 in a leap year.", androidKey = "$DATE.getDayOfYear"),
    "time.unix" to PhoneReading("Unix time", "Seconds since 1 January 1970 UTC, independent of the local time zone.", androidKey = "java.time.Instant.now.getEpochSecond", keywords = "epoch timestamp"),
    "time.utc_offset_minutes" to PhoneReading("UTC offset (minutes)", "Local time minus UTC, in minutes. Includes daylight saving time.", keywords = "timezone time zone"),
)
