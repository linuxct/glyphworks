package space.linuxct.glyphworks.toyengine.ui

import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.ui.ShowOnMatrix

/** A toy or design as the builder lists it. [feedId] is `toy:<id>` or `design:<id>`. */
internal data class FeedItem(val feedId: String, val name: String)

/**
 * What the Toy builder needs from the toy feed. The app's real one talks to [Core]; tests, which
 * have no Core, use [NoFeed].
 */
internal interface FeedControl {
    fun isInFeed(feedId: String): Boolean
    fun setInFeed(feedId: String, inFeed: Boolean)
    fun play(feedId: String): ShowOnMatrix?

    /** A toy that may be in the feed was edited or renamed. */
    fun changed()

    /** The person's designs, off the main thread. */
    fun designs(): List<FeedItem>
}

internal object NoFeed : FeedControl {
    override fun isInFeed(feedId: String) = false
    override fun setInFeed(feedId: String, inFeed: Boolean) = Unit
    override fun play(feedId: String): ShowOnMatrix? = null
    override fun changed() = Unit
    override fun designs(): List<FeedItem> = emptyList()
}

internal object CoreFeed : FeedControl {
    override fun isInFeed(feedId: String) = Core.isInFeed(feedId)
    override fun setInFeed(feedId: String, inFeed: Boolean) = Core.setInFeed(feedId, inFeed)
    override fun play(feedId: String): ShowOnMatrix = playOnMatrix(feedId)
    override fun changed() = Core.refreshFeed()
    override fun designs(): List<FeedItem> =
        Core.designStore.list().map { FeedItem(space.linuxct.glyphworks.core.FeedIds.design(it.id), it.name.ifBlank { "Design" }) }
}
