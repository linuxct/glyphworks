package space.linuxct.glyphworks.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import space.linuxct.glyphworks.toyengine.ToyStore

/**
 * The real half of the community seam. `src/play` declares the same two names empty, so the Toy
 * builder in `main` can offer the tab unconditionally and no gallery, sign-in or upload code
 * reaches the Play APK. Keep the two in step; see docs/COMMUNITY.md.
 *
 * [active] is true while the Community tab is the page being looked at. The pager builds its
 * neighbours ahead of time, so being composed is not a reason to contact the server: nothing
 * does until the tab has been opened.
 */
internal val communityAvailable: Boolean = true

@Composable
internal fun CommunityTab(store: ToyStore, active: Boolean, onInstalled: (animation: Boolean) -> Unit, modifier: Modifier) {
    CommunityTabImpl(store, active, onInstalled, modifier)
}
