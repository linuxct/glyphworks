package space.linuxct.glyphworks.core

import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.screens.CustomScreen
import space.linuxct.glyphworks.screens.ToyScreen
import space.linuxct.glyphworks.toyengine.Toy
import java.util.concurrent.CopyOnWriteArrayList

enum class FeedKind { TOY, DESIGN }

/** One person-made toy or design that has its own place in the toy feed. */
data class FeedEntry(val id: String, val title: String, val kind: FeedKind)

/** Feed ids look like `toy:<id>` and `design:<id>`; nothing else in the app has a colon. */
object FeedIds {
    const val TOY = "toy:"
    const val DESIGN = "design:"

    fun toy(id: String) = TOY + id
    fun design(id: String) = DESIGN + id
    fun isFeed(id: String) = id.startsWith(TOY) || id.startsWith(DESIGN)
    fun kindOf(id: String): FeedKind? = when {
        id.startsWith(TOY) -> FeedKind.TOY
        id.startsWith(DESIGN) -> FeedKind.DESIGN
        else -> null
    }
    fun rawId(id: String) = id.substringAfter(':')

    /** Ids in a stored list, in order, without blanks, repeats or anything that is not a feed id. */
    fun parse(stored: String): List<String> =
        stored.split(',').map { it.trim() }.filter { isFeed(it) && rawId(it).isNotEmpty() }.distinct()

    internal fun setIncluded(prefs: Prefs, id: String, include: Boolean) {
        if (!isFeed(id)) return
        val ids = parse(prefs.getString(PrefKeys.FEED_ITEMS, PrefKeys.FEED_ITEMS_DEF))
        if ((id in ids) == include) return
        if (include) prefs.putBoolean(PrefKeys.screenEnabled(id), true)
        prefs.putString(PrefKeys.FEED_ITEMS, (if (include) ids + id else ids - id).joinToString(","))
    }
}

/**
 * Which toys and designs are in the feed right now, by name. An immutable list swapped whole, so
 * the render thread and the UI can both read it without a lock.
 */
class FeedCatalog {
    @Volatile
    var entries: List<FeedEntry> = emptyList()
        private set

    /**
     * A toy or design that is being played right now without being in the feed. It is not in the
     * rotation: the next change of toy leaves it behind and it is gone.
     */
    @Volatile
    var playing: FeedEntry? = null

    private val listeners = CopyOnWriteArrayList<(List<FeedEntry>) -> Unit>()

    fun update(next: List<FeedEntry>) {
        if (next == entries) return
        entries = next.toList()
        listeners.forEach { it(entries) }
    }

    fun addListener(l: (List<FeedEntry>) -> Unit) { listeners.add(l) }
    fun removeListener(l: (List<FeedEntry>) -> Unit) { listeners.remove(l) }

    fun title(id: String): String? = entries.firstOrNull { it.id == id }?.title
}

/**
 * Builds the screens for feed entries. [create] always makes a new one, which the in-app previews
 * need; [screensFor] keeps one per id for the real session, so a screen that is running is never
 * swapped for a copy of itself.
 */
class FeedScreens(
    private val toys: (String) -> Toy?,
    private val designs: (String) -> Design?,
) {
    private val live = HashMap<String, GlyphScreen>()

    fun create(entry: FeedEntry): GlyphScreen? = create(entry.id)

    fun create(id: String): GlyphScreen? = when (FeedIds.kindOf(id)) {
        FeedKind.TOY -> ToyScreen(id) { toys(FeedIds.rawId(id)) }
        FeedKind.DESIGN -> CustomScreen(id) { designs(FeedIds.rawId(id)) }
        null -> null
    }

    @Synchronized
    fun screensFor(entries: List<FeedEntry>): List<GlyphScreen> {
        live.keys.retainAll(entries.mapTo(HashSet()) { it.id })
        return entries.mapNotNull { e -> live[e.id] ?: create(e.id)?.also { live[e.id] = it } }
    }
}

/**
 * Where toys sit in the rotation and in the Toys tab, as one rule both use so they cannot disagree.
 * A saved order is kept. Toys you added to the feed that have no saved place yet go right after the
 * first toy: close to home, where a double press or a swipe reaches them, not after thirty others.
 */
object FeedOrdering {
    fun arrange(saved: List<String>, builtIn: List<String>, feed: List<String>): List<String> {
        val known = (builtIn + feed).toHashSet()
        val ordered = saved.map { it.trim() }.filter { it in known }.distinct()
        val placed = ordered + builtIn.filter { it !in ordered }
        val fresh = feed.filter { it !in ordered }.distinct()
        return placed.take(1) + fresh + placed.drop(1)
    }
}
