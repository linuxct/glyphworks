package space.linuxct.glyphworks.toyengine

import android.content.Context
import android.media.AudioManager
import android.os.BatteryManager
import android.view.Display
import space.linuxct.glyphworks.toyengine.AndroidToyRead.Member

internal data class AndroidReadDescription(
    val title: String,
    val hint: String? = null,
    val arguments: Map<Int, String> = emptyMap(),
)

/** A process-wide snapshot of API metadata. No Context, services or readings are retained. */
internal class AndroidReadIndex private constructor(private val entries: List<Entry>) {
    private val popular = entries.map { it.member }

    /** Keep the precomputed order within each rank; typing never re-sorts or reflects. */
    fun search(query: String): List<Member> {
        if (query.isBlank()) return popular
        val input = normalize(query.trim()).replace("().", ".")
        val takesInt = when {
            input.endsWith("(int)") || integer.containsMatchIn(input) -> true
            input.endsWith("()") -> false
            else -> null
        }
        val signature = if (takesInt == null) input else input.substringBeforeLast('(')
        val terms = separators.split(signature).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptyList()
        val exact = mutableListOf<Member>()
        val titles = mutableListOf<Member>()
        val other = mutableListOf<Member>()
        for (entry in entries) {
            if (takesInt != null && entry.member.takesInt != takesInt) continue
            when {
                entry.path == signature || entry.method == signature || entry.title == signature -> exact.add(entry.member)
                entry.title.startsWith(signature) -> titles.add(entry.member)
                terms.all { it in entry.text } -> other.add(entry.member)
            }
        }
        if (exact.isEmpty() && titles.isEmpty()) return other
        return buildList(exact.size + titles.size + other.size) {
            addAll(exact)
            addAll(titles)
            addAll(other)
        }
    }

    private class Entry(val member: Member) {
        val path = normalize(member.key)
        val method = path.substringAfterLast('.')
        val title: String
        val text: String
        val rank: Int

        init {
            val info = guide[member.signature]
            title = normalize(info?.description?.title ?: humanName(member))
            text = buildString {
                append(path).append(' ').append(title)
                if (info != null) {
                    append(' ').append(info.synonyms)
                    for (choice in info.description.arguments.values) append(' ').append(normalize(choice))
                }
            }
            rank = info?.rank ?: when {
                member.key.substringAfterLast('.').first().isUpperCase() -> Int.MAX_VALUE
                member.continues -> Int.MAX_VALUE - 1
                else -> Int.MAX_VALUE - 2
            }
        }
    }

    companion object {
        private var cached: AndroidReadIndex? = null

        @Synchronized
        fun load(context: Context): AndroidReadIndex {
            cached?.let { return it }
            val entries = mutableMapOf<String, Entry>()
            fun include(member: Member) {
                val signature = member.signature
                if (signature in entries) return
                if (member.continues) {
                    // Inspect the declared return type, never invoke the method. A public
                    // object or interface with no readable members is a dead end.
                    val prefix = if (member.takesInt) "${member.key}(0)" else member.key
                    if (AndroidToyRead.members(context, prefix).isEmpty()) return
                }
                entries[signature] = Entry(member)
            }
            // Each asset line is a scope and its sorted public SDK names. The device
            // determines which of those actually exist and pass the read-path rules.
            context.assets.open("android-reads.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    val names = line.split(' ')
                    for (member in AndroidToyRead.members(context, names.first())) {
                        val name = member.signature.substringAfterLast('.')
                        if (names.binarySearch(name, fromIndex = 1) >= 0) include(member)
                    }
                }
            }
            // members inserts .now for a bare java.time class. Only expand the small
            // value objects that need a second getter for weekday, month or UTC offset.
            val calendars = listOf(
                "LocalDate", "LocalTime", "LocalDateTime", "Instant", "Year", "YearMonth",
                "MonthDay", "OffsetTime", "OffsetDateTime", "ZonedDateTime",
            )
            for (type in calendars) {
                for (member in AndroidToyRead.members(context, "java.time.$type")) {
                    include(member)
                    if (member.continues && !member.takesInt && member.type in timeParts) {
                        for (part in AndroidToyRead.members(context, member.key)) include(part)
                    }
                }
            }
            val ranked = entries.values.sortedWith(compareBy<Entry> { it.rank }.thenBy { it.path }.thenBy { it.member.takesInt })
            return AndroidReadIndex(ranked).also { cached = it }
        }

        fun describe(member: Member): AndroidReadDescription =
            guide[member.signature]?.description ?: AndroidReadDescription(humanName(member))

        private fun humanName(member: Member): String {
            val name = member.key.substringAfterLast('.')
            val words = if (name.first().isUpperCase()) name.replace('_', ' ') else {
                camel.replace(name.removePrefix("get"), " ")
            }
            return words.lowercase().replaceFirstChar { it.uppercase() }
        }

        private val timeParts = setOf("DayOfWeek", "Month", "ZoneOffset")
        private val camel = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
        private val wifi = Regex("wi[-‑ ]fi")
        private val separators = Regex("[\\s_-]+")
        private val integer = Regex("\\(-?[0-9]+\\)$")
        private fun normalize(text: String) = wifi.replace(text.lowercase().replace('$', '.').replace('#', '.'), "wifi")

        private val streams = mapOf(
            AudioManager.STREAM_MUSIC to "Media",
            AudioManager.STREAM_RING to "Ringtone",
            AudioManager.STREAM_ALARM to "Alarm",
            AudioManager.STREAM_NOTIFICATION to "Notifications",
            AudioManager.STREAM_VOICE_CALL to "Voice call",
            AudioManager.STREAM_SYSTEM to "System",
            AudioManager.STREAM_ACCESSIBILITY to "Accessibility",
            AudioManager.STREAM_DTMF to "Dial pad",
        )
        private val properties = mapOf(
            BatteryManager.BATTERY_PROPERTY_CAPACITY to "Capacity (%)",
            BatteryManager.BATTERY_PROPERTY_CURRENT_NOW to "Current (µA)",
            BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE to "Average current (µA)",
            BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER to "Charge (µAh)",
            BatteryManager.BATTERY_PROPERTY_STATUS to "Charging status code",
        )

        // These annotations only improve ranking and wording. They cannot add an API.
        private class Guide(val description: AndroidReadDescription, val synonyms: String, val rank: Int)
        private val guide = buildMap<String, Guide> {
            fun label(key: String, title: String, hint: String? = null, synonyms: String = "", arguments: Map<Int, String> = emptyMap()) {
                put(key, Guide(AndroidReadDescription(title, hint, arguments), synonyms, size))
            }
            val power = "android.os.PowerManager"
            val battery = "android.os.BatteryManager"
            val audio = "android.media.AudioManager"
            val phone = "android.telephony.TelephonyManager"
            val wlan = "android.net.wifi.WifiManager"
            val network = "android.net.ConnectivityManager"
            label("$power.isPowerSaveMode", "Battery saver", synonyms = "power saving low power mode")
            label("$battery.getIntProperty(int)", "Battery level and status", synonyms = "percentage percent remaining", arguments = properties)
            label("$audio.getStreamVolume(int)", "Stream volume", "Volume step, not a percentage. The maximum depends on the stream and device.", "music sound loudness", streams)
            label("$phone.getSignalStrength.getLevel", "Cellular signal strength", "0–4, from none or unknown to strongest. Android may have no reading.", "mobile network reception bars")
            label("$wlan.getConnectionInfo.getRssi", "Wi-Fi signal strength", "RSSI in dBm. Less negative means stronger. Android may return −127 when unavailable.", "wireless reception dbm")
            label("$power.isInteractive", "Screen on", "Whether the device is interactive. An always-on display can be lit while this is false.", "awake display wake")
            label("$audio.getRingerMode", "Ringer mode", "0 = silent, 1 = vibrate, 2 = normal.", "silent vibration ringtone")
            label("$battery.isCharging", "Battery charging", "Also true when fully charged and still connected to power.", "plugged in")
            label("$phone.isDataEnabled", "Mobile data enabled", "The cellular data setting, not a connection check. Android may restrict access.", "cellular internet")
            label("$phone.getDataNetworkType", "Network type", "Mobile data network code: 0 = unknown, 13 = LTE, 20 = NR. Android may restrict access.", "mobile cellular data 4g 5g lte radio")
            label("$audio.isMusicActive", "Music playing", synonyms = "media audio active playback")
            label("$wlan.isWifiEnabled", "Wi-Fi enabled", "The Wi-Fi setting, not a connection check.", "wireless")
            label("$audio.getStreamMaxVolume(int)", "Maximum stream volume", "Highest volume step for the selected stream.", "music sound", streams)
            label("$audio.getStreamMinVolume(int)", "Minimum stream volume", "Lowest volume step for the selected stream.", "music sound", streams)
            label("$audio.isStreamMute(int)", "Stream muted", synonyms = "music sound volume silent", arguments = streams)
            label("$audio.isMicrophoneMute", "Microphone muted", synonyms = "mic")
            label("$battery.getLongProperty(int)", "Battery property", synonyms = "energy remaining", arguments = mapOf(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER to "Energy (nWh)"))
            label("$power.getCurrentThermalStatus", "Device thermal status", "0 = no throttling, 6 = shutdown. This is not a temperature.", "overheating heat")
            label("$power.isDeviceIdleMode", "Device idle mode", synonyms = "doze")
            label("$phone.getNetworkOperatorName", "Mobile network operator", synonyms = "cellular carrier name")
            label("$phone.isNetworkRoaming", "Mobile network roaming", synonyms = "cellular")
            label("$wlan.getConnectionInfo.getLinkSpeed", "Wi-Fi link speed", "Negotiated speed in Mbps, not internet throughput.", "wireless mbps")
            label("$wlan.getConnectionInfo.getFrequency", "Wi-Fi frequency", "Channel frequency in MHz.", "wireless band mhz")
            label("$network.isActiveNetworkMetered", "Metered network", synonyms = "mobile data cost")
            label("android.app.KeyguardManager.isDeviceLocked", "Device locked", synonyms = "screen lock")
            label("android.app.AlarmManager.getNextAlarmClock.getTriggerTime", "Next alarm", "Milliseconds since the Unix epoch. No reading if no alarm is set.", "time clock")
            label("android.app.NotificationManager.getCurrentInterruptionFilter", "Do Not Disturb", "1 = all, 2 = priority, 3 = none, 4 = alarms, 0 = unknown.", "dnd notifications")
            label("android.bluetooth.BluetoothManager.getAdapter.isEnabled", "Bluetooth enabled")
            label("android.nfc.NfcManager.getDefaultAdapter.isEnabled", "NFC enabled")
            label("android.location.LocationManager.isLocationEnabled", "Location enabled", "The location setting, not your position.", "gps")
            label("android.hardware.display.DisplayManager.getDisplay(int)", "Display", "Choose a display ID to browse its properties.", "screen", mapOf(Display.DEFAULT_DISPLAY to "Default display"))
            label("android.view.WindowManager.getDefaultDisplay.getRefreshRate", "Screen refresh rate", "Reported refresh rate in Hz.", "display hz")
            label("android.os.Build.MODEL", "Device model", synonyms = "phone name")
            label("android.os.Build\$VERSION.SDK_INT", "Android API level", synonyms = "sdk version")
            label("android.os.Build\$VERSION.RELEASE", "Android version", synonyms = "release")
            label("java.time.LocalDate.now.getDayOfWeek.getValue", "Day of the week", "Monday = 1, Sunday = 7.", "weekday date")
            label("java.time.LocalDate.now.getDayOfMonth", "Day of the month", "1–31.", "date today")
            label("java.time.LocalDate.now.getMonthValue", "Month number", "January = 1, December = 12.", "date today")
            label("java.time.LocalDate.now.getYear", "Year", synonyms = "date today")
            label("java.time.LocalTime.now.getHour", "Hour", "Local time, 0–23.", "clock")
            label("java.time.LocalTime.now.getMinute", "Minute", "Local time, 0–59.", "clock")
            label("java.time.LocalTime.now.getSecond", "Second", "Local time, 0–59.", "clock")
            label("java.time.Instant.now.getEpochSecond", "Unix time", "Seconds since 1 January 1970, 00:00 UTC.", "timestamp")
            label("java.time.OffsetDateTime.now.getOffset.getTotalSeconds", "UTC offset", "Local time zone offset in seconds.", "timezone")
        }
    }
}
