package space.linuxct.glyphworks.core.ambient

import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.Prefs

internal fun Prefs.ambientAiAppEnabled(): Boolean =
    getBoolean(PrefKeys.AMBIENT_SHOW_AI_APP, PrefKeys.AMBIENT_SHOW_AI_APP_DEF) &&
        getBoolean(PrefKeys.MASTER_TOGGLE, PrefKeys.MASTER_TOGGLE_DEF)

internal fun Prefs.aiAppToyEnabled(): Boolean =
    getBoolean(PrefKeys.AI_APP_TOY_ENABLED, PrefKeys.AI_APP_TOY_ENABLED_DEF) &&
        getBoolean(PrefKeys.MASTER_TOGGLE, PrefKeys.MASTER_TOGGLE_DEF)

internal fun Prefs.aiAppWindowEventsEnabled(): Boolean = ambientAiAppEnabled() || aiAppToyEnabled()

internal enum class AmbientAiApp { CHATGPT, CLAUDE, GEMINI }

internal const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"
private const val GEMINI_ACTIVITY_PREFIX = "com.google.android.apps.search.assistant.surfaces.voice.robin."
private const val GEMINI_ENTRY_ACTIVITY = GEMINI_ACTIVITY_PREFIX + "launcher.RobinEntryPointActivity"
private const val GEMINI_MAIN_ACTIVITY = GEMINI_ACTIVITY_PREFIX + "main.MainActivity"

/** Holds only the current match. The accessibility service writes it; the compositor reads it. */
class AmbientAiAppState {
    @Volatile
    internal var app: AmbientAiApp? = null
        private set

    internal fun onWindow(packageName: String, inputMethodPackage: String? = null, windowClass: CharSequence? = null) {
        app = aiAppAfterWindow(app, packageName, inputMethodPackage, windowClass)
    }

    internal fun clear() {
        app = null
    }
}

internal fun aiAppAfterWindow(
    currentApp: AmbientAiApp?,
    packageName: String?,
    inputMethodPackage: String? = null,
    windowClass: CharSequence? = null,
): AmbientAiApp? = when {
    // The keyboard can open while the app stays in front. Without a package there is no signal.
    packageName.isNullOrBlank() || packageName == inputMethodPackage -> currentApp
    packageName == "com.openai.chatgpt" -> AmbientAiApp.CHATGPT
    packageName == "com.anthropic.claude" -> AmbientAiApp.CLAUDE
    packageName == "com.google.android.apps.bard" -> AmbientAiApp.GEMINI
    // The Google app also hosts ordinary Search and floating Assistant windows.
    packageName == GOOGLE_APP_PACKAGE -> when (windowClass?.toString()) {
        GEMINI_ENTRY_ACTIVITY, GEMINI_MAIN_ACTIVITY -> AmbientAiApp.GEMINI
        else -> null
    }
    // Clear conservatively for other apps, the launcher, and system windows such as shade/recents.
    else -> null
}
