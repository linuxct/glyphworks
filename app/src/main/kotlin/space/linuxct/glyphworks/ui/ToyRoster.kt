package space.linuxct.glyphworks.ui

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.FeedEntry
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.screens.ScreenRegistry

/**
 * Every toy the Toys tab can show: the built-in ones, then the person's own toys and designs that
 * they added to the feed. Built-in toys have string resources for their names; the others carry
 * the name the person gave them.
 */
internal object ToyRoster {
    private val BUILT_IN_INTERACTIVE = ScreenRegistry.create().filter { it.interactive }.map { it.id }.toSet()

    fun ids(feed: List<FeedEntry>): List<String> = SCREEN_DISPLAY_NAMES.keys.toList() + feed.map { it.id }

    fun isKnown(id: String, feed: List<FeedEntry>) = id in SCREEN_DISPLAY_NAMES || feed.any { it.id == id }

    /** A toy from the builder takes a press; a design may. Both are worth offering a tap on. */
    fun isInteractive(id: String) = id in BUILT_IN_INTERACTIVE || FeedIds.isFeed(id)

    fun title(resources: Resources, id: String, feed: List<FeedEntry>): String =
        SCREEN_DISPLAY_NAMES[id]?.let(resources::getString) ?: feed.firstOrNull { it.id == id }?.title ?: id

    @Composable
    fun title(id: String, feed: List<FeedEntry>): String =
        SCREEN_DISPLAY_NAMES[id]?.let { stringResource(it) } ?: feed.firstOrNull { it.id == id }?.title ?: id
}

/** The feed, following changes made anywhere (the Toy builder, the Create tab) while this is shown. */
@Composable
internal fun rememberFeedEntries(): List<FeedEntry> {
    var entries by remember { mutableStateOf(Core.feed.entries) }
    DisposableEffect(Unit) {
        val listener: (List<FeedEntry>) -> Unit = { entries = it }
        Core.feed.addListener(listener)
        entries = Core.feed.entries
        onDispose { Core.feed.removeListener(listener) }
    }
    return entries
}

/** A card's name: the built-in cards and the two special ones have string resources, a toy of the person's own has its name. */
@Composable
internal fun deckTitle(id: String, feed: List<FeedEntry>): String =
    if (id in SCREEN_DISPLAY_NAMES || id == ToyRequest.ID || id == DisabledToys.ID) stringResource(toyCardTitle(id)) else ToyRoster.title(id, feed)

internal fun deckTitle(resources: Resources, id: String, feed: List<FeedEntry>): String =
    if (id in SCREEN_DISPLAY_NAMES || id == ToyRequest.ID || id == DisabledToys.ID) resources.getString(toyCardTitle(id)) else ToyRoster.title(resources, id, feed)
