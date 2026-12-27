package space.linuxct.glyphworks.automation

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.resetCoreAfterTest

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ToyCommandReceiverTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val receiver = ToyCommandReceiver()
    private val component get() = ComponentName(app.packageName, "space.linuxct.glyphworks.automation.ToyCommandReceiver")

    @After fun releaseCore() = resetCoreAfterTest()

    private fun receive(action: String?, extra: String? = null) {
        val intent = Intent(action).setComponent(component)
        if (extra != null) intent.putExtra("action", extra)
        receiver.onReceive(app, intent)
    }

    private fun ownership() = Core.prefs.getBoolean(PrefKeys.EXTERNAL_KEY_OWNERSHIP, false)

    @Test fun `the published receiver address exists but is disabled in a fresh install`() {
        val flags = PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
        val info = app.packageManager.getReceiverInfo(component, flags)
        assertFalse(info.enabled)
        assertTrue(info.exported)
    }

    @Test fun `all actions are refused without user opt in even if delivered`() {
        Core.init(app)
        Core.prefs.putString(PrefKeys.CURRENT_SCREEN, "clock")
        for (command in listOf("TOY_ACTION", "NEXT_TOY", "OPEN_TOY_MENU", "RETURN_TO_DEFAULT", "RELEASE_ESSENTIAL_KEY")) {
            receive("space.linuxct.glyphworks.action.$command")
        }
        assertFalse(ownership())
        Core.prefs.putBoolean(PrefKeys.EXTERNAL_KEY_OWNERSHIP, true)
        receive("space.linuxct.glyphworks.action.RECLAIM_ESSENTIAL_KEY")
        assertTrue(ownership())
        assertFalse(Core.screenManager.inMenu)
        assertEquals("clock", Core.prefs.getString(PrefKeys.CURRENT_SCREEN, ""))
    }

    @Test fun `release and reclaim are idempotent and do not require a live toy`() {
        Core.init(app)
        Core.prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, true)
        Core.prefs.putInt(PrefKeys.TOY_TIMEOUT, PrefKeys.TOY_MANUALLY_OFF)
        Core.prefs.putBoolean(PrefKeys.USE_ACCESSIBILITY_SERVICE, false)
        Core.prefs.putBoolean(PrefKeys.MASTER_TOGGLE, false)
        repeat(2) {
            receive("space.linuxct.glyphworks.action.RELEASE_ESSENTIAL_KEY")
            assertTrue(ownership())
        }
        repeat(2) {
            receive("space.linuxct.glyphworks.action.RECLAIM_ESSENTIAL_KEY")
            assertFalse(ownership())
        }
        Core.prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, false)
        assertFalse(Core.prefs.getBoolean(PrefKeys.MASTER_TOGGLE, true))
        assertFalse(PrefKeys.wantsAccessibility(Core.prefs))
        // A release delivered after revocation cannot leave the key released on the next opt-in.
        receive("space.linuxct.glyphworks.action.RELEASE_ESSENTIAL_KEY")
        Core.prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, true)
        assertFalse(ownership())
    }

    @Test fun `extras near matches and foreign namespaces cannot request a handoff`() {
        Core.init(app)
        Core.prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, true)
        val release = "space.linuxct.glyphworks.action.RELEASE_ESSENTIAL_KEY"
        for (invalid in listOf(null, "$release ", "other.action.RELEASE_ESSENTIAL_KEY", "RELEASE_ESSENTIAL_KEY")) {
            receive(invalid, extra = release)
            assertFalse(ownership())
        }
        receive(release)
        receive("space.linuxct.glyphworks.action.UNKNOWN", extra = "space.linuxct.glyphworks.action.RECLAIM_ESSENTIAL_KEY")
        assertTrue(ownership())
    }
}
