package space.linuxct.glyphworks.toyengine.ui

import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.SessionArbiter
import space.linuxct.glyphworks.ui.ShowOnMatrix

/**
 * Plays the toy or design [feedId] on the Glyph Matrix right now. It is not added to the feed:
 * the next change of toy leaves it behind. ("Add to feed" is its own button.)
 */
internal fun playOnMatrix(feedId: String): ShowOnMatrix {
    Core.arbiter.revive()
    Core.playNow(feedId)
    val driven = Core.prefs.getBoolean(PrefKeys.MASTER_TOGGLE, PrefKeys.MASTER_TOGGLE_DEF) ||
        Core.arbiter.owner == SessionArbiter.Owner.TOY
    return if (driven) ShowOnMatrix.Shown else ShowOnMatrix.ShownWhenEnabled
}
