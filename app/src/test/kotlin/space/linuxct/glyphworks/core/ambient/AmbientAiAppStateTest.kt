package space.linuxct.glyphworks.core.ambient

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.core.PrefKeys

class AmbientAiAppStateTest {
    @Test
    fun `monitoring is opt-in and requires key capture`() {
        val prefs = FakePrefs()
        assertFalse(prefs.aiAppWindowEventsEnabled())
        prefs.putBoolean(PrefKeys.AI_APP_TOY_ENABLED, true)
        assertTrue(prefs.aiAppWindowEventsEnabled())
        assertFalse(prefs.ambientAiAppEnabled())
        prefs.putBoolean(PrefKeys.AMBIENT_SHOW_AI_APP, true)
        prefs.putBoolean(PrefKeys.AI_APP_TOY_ENABLED, false)
        assertTrue(prefs.aiAppWindowEventsEnabled())
        assertFalse(prefs.aiAppToyEnabled())
        prefs.putBoolean(PrefKeys.MASTER_TOGGLE, false)
        assertFalse(prefs.aiAppWindowEventsEnabled())
    }

    @Test
    fun `dedicated packages match exactly`() {
        assertEquals(AmbientAiApp.CHATGPT, aiAppAfterWindow(null, "com.openai.chatgpt"))
        assertEquals(AmbientAiApp.CLAUDE, aiAppAfterWindow(null, "com.anthropic.claude"))
        assertEquals(AmbientAiApp.GEMINI, aiAppAfterWindow(null, "com.google.android.apps.bard"))
        assertNull(aiAppAfterWindow(AmbientAiApp.CHATGPT, "com.openai.chatgpt.beta"))
    }

    @Test
    fun `shared Google app matches only exact fullscreen Gemini window classes`() {
        val robin = "com.google.android.apps.search.assistant.surfaces.voice.robin."
        val entry = robin + "launcher.RobinEntryPointActivity"
        val main = robin + "main.MainActivity"
        assertEquals(AmbientAiApp.GEMINI, aiAppAfterWindow(null, GOOGLE_APP_PACKAGE, windowClass = entry))
        assertEquals(AmbientAiApp.GEMINI, aiAppAfterWindow(null, GOOGLE_APP_PACKAGE, windowClass = main))
        assertNull(aiAppAfterWindow(AmbientAiApp.GEMINI, GOOGLE_APP_PACKAGE))
        for (window in listOf("android.view.View", robin + "ui.floaty.activity.FloatyActivity", main + "Extra")) {
            assertNull(window, aiAppAfterWindow(AmbientAiApp.GEMINI, GOOGLE_APP_PACKAGE, windowClass = window))
        }
        assertNull(aiAppAfterWindow(null, "com.android.chrome", windowClass = main))
    }

    @Test
    fun `typing and missing package metadata preserve the match while app and system transitions clear it`() {
        val ime = "com.google.android.inputmethod.latin"
        val current = AmbientAiApp.CLAUDE
        assertEquals(current, aiAppAfterWindow(current, ime, inputMethodPackage = ime))
        assertEquals(current, aiAppAfterWindow(current, null))
        for (packageName in listOf("com.nothing.launcher", "com.android.systemui", "android", "com.android.chrome")) {
            assertNull(packageName, aiAppAfterWindow(current, packageName))
        }
    }

    @Test
    fun `state retains just the latest match and never restores it after clear`() {
        val state = AmbientAiAppState()
        assertNull(state.app)
        state.onWindow("com.openai.chatgpt")
        assertEquals(AmbientAiApp.CHATGPT, state.app)
        state.onWindow("com.anthropic.claude")
        assertEquals(AmbientAiApp.CLAUDE, state.app)
        state.clear()
        state.onWindow("com.google.android.inputmethod.latin", inputMethodPackage = "com.google.android.inputmethod.latin")
        assertNull(state.app)
        state.onWindow("com.google.android.apps.bard")
        state.onWindow("com.nothing.launcher")
        assertNull(state.app)
    }
}
