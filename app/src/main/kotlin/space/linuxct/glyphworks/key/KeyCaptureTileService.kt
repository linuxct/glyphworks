package space.linuxct.glyphworks.key

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.DebugLog
import space.linuxct.glyphworks.core.PrefKeys

/** Named in AndroidManifest.xml, so never rename this class. */
class KeyCaptureTileService : TileService() {
    private val onCaptureChanged: (String) -> Unit = { key ->
        if (key == PrefKeys.MASTER_TOGGLE || key == PrefKeys.EXTERNAL_CONTROL_ENABLED ||
            key == PrefKeys.EXTERNAL_KEY_OWNERSHIP || key == PrefKeys.USE_ACCESSIBILITY_SERVICE
        ) refresh()
    }

    override fun onStartListening() {
        super.onStartListening()
        Core.init(this)
        Core.prefs.addChangeListener(onCaptureChanged)
        refresh()
    }

    override fun onStopListening() {
        Core.prefs.removeChangeListener(onCaptureChanged)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        Core.init(this)
        if (!PrefKeys.wantsAccessibility(Core.prefs)) return
        val newValue = !PrefKeys.capturesEssentialKey(Core.prefs)
        if (newValue && PrefKeys.keyHandedOff(Core.prefs)) Core.prefs.remove(PrefKeys.EXTERNAL_KEY_OWNERSHIP)
        Core.prefs.putBoolean(PrefKeys.MASTER_TOGGLE, newValue)
        DebugLog.i(C, "essential key capture toggled -> $newValue")
        refresh()
    }

    private fun refresh() {
        val on = PrefKeys.capturesEssentialKey(Core.prefs)
        qsTile?.apply {
            state = when {
                !PrefKeys.wantsAccessibility(Core.prefs) -> Tile.STATE_UNAVAILABLE
                on -> Tile.STATE_ACTIVE
                else -> Tile.STATE_INACTIVE
            }
            label = getString(R.string.tile_label)
            subtitle = getString(if (on) R.string.tile_on else R.string.tile_off)
            updateTile()
        }
    }

    private companion object {
        const val C = "Tile"
    }
}
