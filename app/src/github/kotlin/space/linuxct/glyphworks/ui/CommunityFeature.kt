package space.linuxct.glyphworks.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import space.linuxct.glyphworks.toyengine.ToyStore

/**
 * The real half of the community seam. `src/play` declares the same two names empty, so the Toy
 * builder in `main` can offer the tab unconditionally and no gallery, sign-in or upload code
 * reaches the Play APK. Keep the two in step; see docs/COMMUNITY.md.
 */
internal val communityAvailable: Boolean = true

@Composable
internal fun CommunityTab(store: ToyStore, onInstalled: (animation: Boolean) -> Unit, modifier: Modifier) {
    CommunityTabImpl(store, onInstalled, modifier)
}
