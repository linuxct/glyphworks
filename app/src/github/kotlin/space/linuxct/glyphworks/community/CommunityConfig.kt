package space.linuxct.glyphworks.community

import android.content.Context
import android.content.SharedPreferences
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.util.Base64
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
    val isConfigured: Boolean = anonKey.isNotBlank() && try {
        val uri = URI(baseUrl)
        uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
            uri.port != 0 && uri.port in -1..65535 && !uri.rawAuthority.endsWith(':') &&
            uri.rawQuery == null && uri.rawFragment == null
    } catch (_: URISyntaxException) { false }

    // Include the complete endpoint (also the port and any deployment path), never the public key:
    // rotating the key must not rotate the identity. No URL characters go into a filename.
    private val projectKey by lazy {
        if (isConfigured) Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(baseUrl.toByteArray(Charsets.UTF_8)),
        ) else "unconfigured"
    }

    internal fun preferences(context: Context, purpose: String): SharedPreferences =
        context.applicationContext.getSharedPreferences("community_${purpose}_$projectKey", Context.MODE_PRIVATE)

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
