package space.linuxct.glyphworks.community

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException

data class CommunitySession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val userId: String,
)

/** Holds the anonymous session. Credential-protected storage, never backed up. */
interface SessionStore {
    fun load(): CommunitySession?
    fun save(session: CommunitySession)
    fun clear()
}

class PrefsSessionStore(context: Context, config: CommunityConfig) : SessionStore {
    // An unscoped legacy token has no trustworthy destination, even if its unverified JWT names one.
    private val sp = config.preferences(context, "session")
    internal val userId: String? get() = sp.getString("user", null)

    override fun load(): CommunitySession? {
        val a = sp.getString("access", null) ?: return null
        val r = sp.getString("refresh", null) ?: return null
        val u = userId ?: return null
        return CommunitySession(a, r, sp.getLong("expires", 0), u)
    }

    // commit, not apply: a sign-out that has not reached disk leaves a credential behind
    @Suppress("ApplySharedPref")
    override fun save(session: CommunitySession) {
        sp.edit().putString("access", session.accessToken).putString("refresh", session.refreshToken)
            .putLong("expires", session.expiresAtMs).putString("user", session.userId).commit()
    }

    @Suppress("ApplySharedPref")
    override fun clear() { sp.edit().clear().commit() }
}

sealed interface SignIn {
    data class Done(val session: CommunitySession) : SignIn
    data class Failed(val message: String) : SignIn
}

/**
 * An anonymous Supabase identity, for sharing and reporting. Creating one needs a Cloudflare
 * Turnstile token, which the server checks (CAPTCHA protection in the dashboard), so a script cannot
 * mint identities by the thousand. Once it exists it is kept and refreshed, so the check is a
 * one-time thing. Browsing needs none of this.
 *
 * Requests carry only the `apikey` header until there is a session: a publishable key is not a JWT
 * and is not sent as a bearer token.
 */
class CommunityAuth(
    private val config: CommunityConfig,
    private val http: HttpTransport,
    private val store: SessionStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    /** [captchaToken] is Turnstile's answer, or null when the project does not use Turnstile. */
    @Synchronized
    fun signInAnonymously(captchaToken: String?): SignIn {
        if (!config.isConfigured) return SignIn.Failed("The community gallery is not configured.")
        // There is no login to get an identity back, so one that is stored is never replaced by a new one
        // (that would orphan everything shared with it). It goes only when the server says it is gone.
        if (store.load() != null) return SignIn.Failed("An identity is already kept on this phone.")
        val body = buildJsonObject {
            put("data", buildJsonObject { })
            if (captchaToken != null) put("gotrue_meta_security", buildJsonObject { put("captcha_token", captchaToken) })
        }.toString()
        val r = try {
            http.execute(request("POST", "/auth/v1/signup", body))
        } catch (e: IOException) { return SignIn.Failed("No connection.") }
        if (r.code !in 200..299) return SignIn.Failed(errorMessage(r.body) ?: "The check was refused (${r.code}).")
        val s = parseSession(r.body) ?: return SignIn.Failed("The server's reply was not understood.")
        store.save(s)
        return SignIn.Done(s)
    }

    /** The current session, refreshed if it is about to expire; null when there is none. */
    @Synchronized
    fun session(): CommunitySession? {
        if (!config.isConfigured) return null
        val s = store.load() ?: return null
        if (s.expiresAtMs - EXPIRY_MARGIN_MS > nowMs()) return s
        val body = buildJsonObject { put("refresh_token", s.refreshToken) }.toString()
        val r = try {
            http.execute(request("POST", "/auth/v1/token?grant_type=refresh_token", body))
        } catch (e: IOException) {
            // offline: keep what we have, and keep using it only while it is still valid
            return s.takeIf { it.expiresAtMs > nowMs() }
        }
        // Only a refusal of the token itself ends the identity. A rate limit (429), a timeout or a server error
        // says "later", and a person who cannot log back in must not lose the ability to delete what they shared.
        if (r.code in GONE) { store.clear(); return null }
        if (r.code !in 200..299) return s.takeIf { it.expiresAtMs > nowMs() }
        val fresh = parseSession(r.body) ?: return s.takeIf { it.expiresAtMs > nowMs() }
        store.save(fresh)
        return fresh
    }

    /** True while an identity is kept on this phone, even if it cannot be renewed right now. */
    fun isSignedIn(): Boolean = config.isConfigured && store.load() != null


    /** Forgets the login on this phone; a kept owner code can still recover its shares. */
    fun signOut() {
        val s = store.load()
        store.clear()
        if (config.isConfigured && s != null) runCatching { http.execute(request("POST", "/auth/v1/logout", "{}", bearer = s.accessToken)) }
    }

    private fun request(method: String, path: String, body: String?, bearer: String? = null) = HttpRequest(
        method, config.baseUrl + path,
        buildMap {
            put("apikey", config.anonKey); put("Content-Type", "application/json")
            if (bearer != null) put("Authorization", "Bearer $bearer")
        },
        body,
    )

    private fun parseSession(text: String): CommunitySession? = try {
        val o = Json.parseToJsonElement(text).jsonObject
        val expiresIn = o["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        CommunitySession(
            accessToken = o["access_token"]!!.jsonPrimitive.content.also { require(it.isNotBlank()) },
            refreshToken = o["refresh_token"]!!.jsonPrimitive.content.also { require(it.isNotBlank()) },
            expiresAtMs = nowMs() + expiresIn.coerceIn(60, 7 * 24 * 3600) * 1000,
            userId = o["user"]!!.jsonObject["id"]!!.jsonPrimitive.content.also { require(UUID.matches(it)) },
        )
    } catch (_: Exception) { null }

    private fun errorMessage(body: String): String? = runCatching {
        val o: JsonObject = Json.parseToJsonElement(body).jsonObject
        (o["error_description"] ?: o["msg"] ?: o["message"])?.jsonPrimitive?.content
    }.getOrNull()

    companion object {
        /** What the auth server answers when the refresh token is unknown, used or revoked. */
        private val GONE = setOf(400, 401, 403, 404, 422)
        const val EXPIRY_MARGIN_MS = 60_000L
        val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    }
}
