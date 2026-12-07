package space.linuxct.glyphworks.ui

import androidx.compose.runtime.Composable

/**
 * The empty half of the community seam, mirroring `src/github`'s names so `main` compiles
 * unchanged. The Play build has no gallery: no network calls for it, no accounts, no uploads.
 */
internal val communityAvailable: Boolean = false

@Composable
internal fun rememberCommunityPage(): CommunityPage? = null
