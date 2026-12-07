package space.linuxct.glyphworks.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import space.linuxct.glyphworks.toyengine.ToyStore

/**
 * The empty half of the community seam, mirroring `src/github`'s names so `main` compiles
 * unchanged. The Play build has no gallery: no network calls for it, no accounts, no uploads.
 */
internal val communityAvailable: Boolean = false

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun CommunityTab(store: ToyStore, active: Boolean, onInstalled: (animation: Boolean) -> Unit, modifier: Modifier) = Unit
