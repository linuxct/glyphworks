package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.core.ambient.aiAppToyEnabled
import space.linuxct.glyphworks.screens.ambient.AmbientAiAppIcons
import space.linuxct.glyphworks.screens.ambient.AmbientScreen

internal const val AI_APP_TOY_ID = "ai_app"

internal class AiAppScreen : GlyphScreen {
    override val id = AI_APP_TOY_ID
    override val interactive = false

    override fun onActivate(ctx: ScreenContext) {
        val blank = IntArray(ctx.size * ctx.size)
        var showingIcon: Boolean? = null
        ctx.scheduler.setTicker(AmbientScreen.TICK_MS) {
            val app = ctx.ports.ambientAiApp?.app?.takeIf { ctx.prefs.aiAppToyEnabled() }
            if (app != null) {
                ctx.pushFrame(AmbientAiAppIcons.frame(ctx.size, app, ctx.ports.clock.elapsedMillis()))
            } else if (showingIcon != false) {
                ctx.pushFrame(blank)
            }
            showingIcon = app != null
        }
    }

    override fun onDeactivate() = Unit
}
