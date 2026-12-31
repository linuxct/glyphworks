package space.linuxct.glyphworks.toyengine

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.toyengine.net.ToyJsonClient

fun interface ToyDataProvider {
    fun open(id: String, requests: ToyRequests): ToyData
}

internal typealias LocalSample = suspend (MutableMap<String, Any>) -> Unit

/** One process-wide, bounded cache. Reselecting a toy must not bypass the request interval. */
internal class LiveToyData(
    val prefs: Prefs,
    private val resolve: (String) -> (() -> Any?)?,
    private val fetch: suspend (String, Set<String>) -> Map<String, Any>,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val local: ((Collection<String>) -> LocalSample)? = null,
) : ToyDataProvider {
    private companion object {
        val http by lazy { ToyJsonClient() }
    }

    constructor(context: Context, prefs: Prefs, local: (Collection<String>) -> LocalSample) : this(
        prefs, { key -> AndroidToyRead.resolve(context, key)?.let { it::snapshot } },
        { url, fields -> http.fetch(url, fields) }, local = local,
    )

    private class Entry(val values: Map<String, Any>, val next: Long)
    private class Feed {
        val lock = Mutex()
        var entry: Entry? = null
    }
    private val cache = LinkedHashMap<Pair<String, Set<String>>, Feed>()

    // Playback and a visible preview can be reading the same URL. Let the second
    // reader use the finished reply, not an empty placeholder for an in-flight call.
    private suspend fun latest(url: String, paths: Set<String>): Entry {
        val feed = synchronized(cache) {
            cache.getOrPut(url to paths) {
                if (cache.size == 32) cache.remove(cache.keys.first())
                Feed()
            }
        }
        return feed.lock.withLock {
            feed.entry?.takeIf { it.next > now() } ?: run {
                val values = fetch(url, paths)
                val interval = if (values.isEmpty()) 60_000L else 15 * 60_000L
                Entry(values, now() + interval).also { feed.entry = it }
            }
        }
    }

    // On the matrix PortToyData supplies built-in readings directly. A preview
    // samples them alongside custom queries, without activating weather.
    override fun open(id: String, requests: ToyRequests): ToyData =
        ToyAccess.permitted(prefs, id, requests)?.let { Session(id, it, it.customKeys) } ?: NoToyData

    fun openPreview(id: String, requests: ToyRequests): Session? =
        ToyAccess.permitted(prefs, id, requests)?.let { Session(id, it, it.keys) }

    internal inner class Session(id: String, val requests: ToyRequests, keys: Collection<String>) : ToyData {
        private val scope = CoroutineScope(dispatcher)
        private val system = MutableStateFlow<Map<String, Any>?>(if (keys.isEmpty()) emptyMap() else null)
        private val results = requests.feeds.mapValues { MutableStateFlow<Map<String, Any>?>(null) }
        val readings: StateFlow<Map<String, Any>?> get() = system
        fun fields(url: String): StateFlow<Map<String, Any>?>? = results[url]
        override val awaitingSystemSample get() = system.value == null && scope.isActive

        suspend fun awaitFirstValues() {
            system.first { it != null }
            for (fields in results.values) fields.first { it != null }
        }

        // The visible preview owns the subscription, not any one run of the toy.
        // stop(), Restart and expanding the preview must not close it for other readers.
        fun previewData(): ToyData = object : ToyData {
            override val awaitingSystemSample get() = this@Session.awaitingSystemSample
            override fun read(key: String) = this@Session.read(key)
            override fun json(url: String, path: String) = this@Session.json(url, path)
        }

        private val onChange: (String) -> Unit = { key ->
            if (ToyAccess.changedId(key) == id && !ToyAccess.allowed(prefs, id, requests)) scope.cancel()
        }

        init {
            prefs.addChangeListener(onChange)
            if (!ToyAccess.allowed(prefs, id, requests)) scope.cancel()
            if (keys.isNotEmpty()) scope.launch {
                val named = local?.let { sample ->
                    keys.filter { it in ToySources.keys }.takeIf { it.isNotEmpty() }?.let(sample)
                }
                val reads = keys.mapNotNull { key ->
                    if (named != null && key in ToySources.keys) null else resolve(key)?.let { key to it }
                }
                if (reads.isEmpty() && named == null) {
                    system.value = emptyMap()
                    return@launch
                }
                while (isActive) {
                    system.value = buildMap {
                        for ((key, read) in reads) {
                            if (!isActive) return@launch
                            read()?.let { put(key, it) }
                        }
                        if (!isActive) return@launch
                        named?.invoke(this)
                    }
                    delay(1_000)
                }
            }
            // Start every declared URL together, regardless of conditionals and sensor values.
            for ((url, paths) in requests.feeds) scope.launch {
                val fields = results.getValue(url)
                while (isActive) {
                    val entry = latest(url, paths)
                    fields.value = entry.values
                    delay((entry.next - now()).coerceAtLeast(1))
                }
            }
        }

        override fun read(key: String) = if (scope.isActive) system.value?.get(key) else null
        override fun json(url: String, path: String) = if (scope.isActive) results[url]?.value?.get(path) else null
        override fun close() {
            prefs.removeChangeListener(onChange)
            scope.cancel()
        }
    }
}
