package space.linuxct.glyphworks.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.community.CaptchaGate
import space.linuxct.glyphworks.community.Community
import space.linuxct.glyphworks.community.CommunityController

/** `src/play` has no gallery. Building this page ahead of a visit must not start any network requests. */
internal val communityAvailable: Boolean = true

@Composable
internal fun rememberCommunityPage(): CommunityPage {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember {
        val gate = CaptchaGate()
        val controller = CommunityController(
            Community.client(context), Community.auth(context), Core.toyStore, scope,
            configured = Community.config.isConfigured, captcha = gate, needsCaptcha = Community.config.usesTurnstile,
            saveDesign = Core.designStore::save,
            creatorPrefs = Core.prefs,
        )
        CommunityTabState(controller, Core.toyStore, gate, Community.config, Core.designStore::list, Core.designStore::load)
    }
}
