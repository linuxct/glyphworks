package space.linuxct.glyphworks.toyengine

import java.net.URI
import java.net.URISyntaxException

/** Snapshots only. Evaluating an expression never initiates I/O. */
interface ToyData : AutoCloseable {
    /** Only the first local API pass. Web feeds never hold up a hook. */
    val awaitingSystemSample: Boolean get() = false
    fun read(key: String): Any?
    fun json(url: String, path: String): Any?
    override fun close() = Unit
}

internal sealed interface ReadingSample {
    class Value(val value: Any) : ReadingSample
    data object Denied : ReadingSample
    data object Unavailable : ReadingSample
}

internal object NoToyData : ToyData {
    override fun read(key: String) = null
    override fun json(url: String, path: String) = null
}

/** Like DemoSensors, these values are for offline previews, not live readings. */
internal object DemoToyData : ToyData {
    override fun read(key: String): Any? = when (key) {
        "date.year" -> 2026L
        "date.month" -> 12L
        "date.day" -> 30L
        "date.weekday" -> 3L
        "cell.bars", "wifi.bars" -> 4L
        "weather.temperature_c" -> 24.0
        "weather.condition" -> "PARTLY_CLOUDY"
        "weather.pressure_hpa" -> 1013.2
        "weather.is_day" -> true
        else -> null
    }
    override fun json(url: String, path: String) = if (url == ToySources.RATE_URL && path == "rates.EUR") 0.94 else null
}

object ToySources {
    const val RATE_URL = "https://api.frankfurter.dev/v1/latest?base=USD&symbols=EUR"
    val keys = phoneReadings.keys
    fun defaultFor(key: String): Expr = phoneReadings[key]?.fallback ?: Unary("-", IntLit(1))

    private val source = Regex("(?:android|java\\.time)(?:\\.[a-z][a-z0-9_]*)*\\.[A-Z][A-Za-z0-9_$]*")
    private val getter = Regex("(?:get|is|has|can|are)[A-Z][A-Za-z0-9_]*(?:\\((?:-?[0-9]{1,9})?\\))?")
    private val constant = Regex("[A-Z][A-Z_0-9]*")
    private val jsonKey = Regex("[A-Za-z0-9_-]+")

    internal fun owner(key: String) = source.matchAt(key, 0)?.value

    /** The path declares reads, not general method calls. Never accept a program-supplied argument. */
    fun validKey(key: String): Boolean {
        if (key in keys) return true
        if (key.length !in 1..192) return false
        val type = owner(key) ?: return false
        if (key.getOrNull(type.length) != '.' || type.contains("Contact", ignoreCase = true)) return false
        val parts = key.substring(type.length + 1).split('.')
        if (parts.size !in 1..5) return false
        if (type.startsWith("java.time.")) {
            if (parts.size < 2 || parts.first() != "now") return false
        } else if (parts.size == 1 && constant.matches(parts.first())) return true
        for ((i, part) in parts.withIndex()) {
            if (i == 0 && part == "now" && type.startsWith("java.time.")) continue
            if (!getter.matches(part) || part.substringBefore('(') == "getClass" || part.contains("Contact") ||
                part.startsWith("getAnd") || part.startsWith("getOrCreate")) return false
        }
        return true
    }

    fun validPath(path: String): Boolean = path.length in 1..128 && path.count { it == '.' } < 12 &&
        path.split('.').all { jsonKey.matches(it) }

    fun validUrl(url: String): Boolean {
        if (url.length !in 1..512 || !url.startsWith("https://") || url.any { it !in '!'..'~' }) return false
        val uri = try { URI(url) } catch (_: URISyntaxException) { return false }
        val host = uri.host ?: return false
        return uri.rawUserInfo == null && uri.rawFragment == null && (uri.port == -1 || uri.port == 443) &&
            '.' in host && ':' !in host && host.last().isLetter() && !host.endsWith(".local", ignoreCase = true) &&
            !host.endsWith(".localhost", ignoreCase = true)
    }
}

/** Collected from enabled code, even when a condition happens to be false. */
class ToyRequests internal constructor() {
    private val reads = linkedSetOf<String>()
    private var disabledReads: MutableSet<String>? = null
    // Only the edit provenance check needs to know which queries predated an Enable.
    internal val authoredKeys get() = disabledReads?.let { reads + it } ?: reads
    private val endpoints = linkedMapOf<String, MutableSet<String>>()
    val keys: Set<String> get() = reads
    val feeds: Map<String, Set<String>> get() = endpoints
    val needsWeather get() = reads.any { it.startsWith("weather.") }
    val needsCellular get() = reads.any { it.startsWith("cell.") }
    val customKeys by lazy { reads.filterNot { it in ToySources.keys } }
    val needsConsent get() = endpoints.isNotEmpty() || customKeys.isNotEmpty()

    internal fun onlyReadings(keys: Collection<String>) = ToyRequests().also { it.reads.addAll(keys) }

    internal fun declare(fn: String, args: List<Expr>, line: Int, active: Boolean) {
        fun invalid(reason: String): Nothing = throw ToyParseException(line, reason)
        fun literal(i: Int) = (args.getOrNull(i) as? StrLit)?.v ?: invalid("$fn needs a fixed text literal, not a variable")
        when (fn) {
            "system_read" -> {
                if (args.size != 2) invalid("system_read needs a source and a fallback")
                val key = literal(0)
                if (!ToySources.validKey(key)) invalid("Use a phone value or an Android getter, e.g. android.os.PowerManager.isPowerSaveMode")
                if (active) {
                    reads.add(key)
                    if (reads.size > 16) invalid("A toy can read up to 16 phone values")
                } else {
                    val disabled = disabledReads ?: mutableSetOf<String>().also { disabledReads = it }
                    disabled.add(key)
                }
            }
            "web_json" -> {
                if (args.size != 3) invalid("web_json needs an HTTPS URL, a JSON path and a fallback")
                val url = literal(0)
                val path = literal(1)
                if (!ToySources.validUrl(url)) invalid("Use a public HTTPS URL without credentials or a fragment")
                if (!ToySources.validPath(path)) invalid("Enter a JSON path such as rates.EUR")
                if (active) {
                    val fields = endpoints.getOrPut(url) { linkedSetOf() }
                    fields.add(path)
                    if (endpoints.size > 2 || fields.size > 8) invalid("A toy can read up to two URLs with eight fields each")
                }
            }
            else -> return
        }
        val fallback = args.last()
        if (fallback !is StrLit && fallback !is BoolLit && fallback !is IntLit && fallback !is FloatLit &&
            !(fallback is Unary && fallback.op == "-" && (fallback.e is IntLit || fallback.e is FloatLit))) {
            invalid("$fn needs a number, text or True/False as its fallback")
        }
    }

    companion object {
        internal fun from(toy: Toy): ToyRequests {
            val parser = ToyParser(toy.code)
            parser.parseProgram()
            return parser.requests
        }
    }
}
