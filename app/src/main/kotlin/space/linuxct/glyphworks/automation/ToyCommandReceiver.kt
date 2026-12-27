package space.linuxct.glyphworks.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.key.ToyCommand

/** Public component and action names are part of saved Tasker/Key Mapper configurations. */
class ToyCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val command = when (action) {
            ACTION_TOY_ACTION -> ToyCommand.TOY_ACTION
            ACTION_NEXT_TOY -> ToyCommand.NEXT_TOY
            ACTION_OPEN_TOY_MENU -> ToyCommand.OPEN_TOY_MENU
            ACTION_RETURN_TO_DEFAULT -> ToyCommand.RETURN_TO_DEFAULT
            ACTION_RELEASE_ESSENTIAL_KEY, ACTION_RECLAIM_ESSENTIAL_KEY -> null
            else -> return
        }
        Core.init(context)
        val prefs = Core.prefs
        if (!prefs.getBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, PrefKeys.EXTERNAL_CONTROL_ENABLED_DEF)) return
        if (command == null) {
            // Serialized with the settings switch on main: never leave a queued release behind a revocation.
            prefs.putBoolean(PrefKeys.EXTERNAL_KEY_OWNERSHIP, action == ACTION_RELEASE_ESSENTIAL_KEY)
        } else {
            val pending = goAsync()
            Core.router.executeCommand(command, pending::finish)
        }
    }

    companion object {
        private const val PREFIX = "space.linuxct.glyphworks.action."
        const val ACTION_TOY_ACTION = "${PREFIX}TOY_ACTION"
        const val ACTION_NEXT_TOY = "${PREFIX}NEXT_TOY"
        const val ACTION_OPEN_TOY_MENU = "${PREFIX}OPEN_TOY_MENU"
        const val ACTION_RETURN_TO_DEFAULT = "${PREFIX}RETURN_TO_DEFAULT"
        const val ACTION_RELEASE_ESSENTIAL_KEY = "${PREFIX}RELEASE_ESSENTIAL_KEY"
        const val ACTION_RECLAIM_ESSENTIAL_KEY = "${PREFIX}RECLAIM_ESSENTIAL_KEY"
    }
}
