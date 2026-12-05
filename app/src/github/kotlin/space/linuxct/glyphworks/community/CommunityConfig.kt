package space.linuxct.glyphworks.community

import space.linuxct.glyphworks.BuildConfig

/**
 * Where the gallery lives. Only public values ever go in the app: the project URL, the publishable
 * key and Turnstile's site key. Every rule that matters is enforced by row-level security and
 * Storage policies on the server (supabase/migrations); Turnstile's secret stays in the dashboard.
 */
data class CommunityConfig(
    val baseUrl: String,
    val anonKey: String,
    val turnstileSiteKey: String = "",
) {
    val isConfigured: Boolean
        get() = baseUrl.startsWith("https://") && baseUrl.none { it.isWhitespace() } && anonKey.isNotBlank()

    /** Whether to show a Turnstile check before an anonymous sign-in. Without a key there is none to show. */
    val usesTurnstile: Boolean get() = SITE_KEY.matches(turnstileSiteKey)

    companion object {
        /** What a Turnstile site key looks like. Checked because it is placed into a page. */
        val SITE_KEY = Regex("[0-9A-Za-z_-]{8,64}")

        fun fromBuildConfig() = CommunityConfig(
            BuildConfig.SUPABASE_URL.trimEnd('/'), BuildConfig.SUPABASE_ANON_KEY, BuildConfig.TURNSTILE_SITE_KEY,
        )
    }
}
