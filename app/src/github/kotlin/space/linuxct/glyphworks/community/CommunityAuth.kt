package space.linuxct.glyphworks.community

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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

/** An anonymous gallery login. Only creation can require Turnstile; browsing never needs a login. */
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
            if (captchaToken != null) put("captcha_token", captchaToken)
        }.toString()
        val r = try {
            http.execute(request("POST", "/v1/sessions", body))
        } catch (e: IOException) { return SignIn.Failed("No connection.") }
        if (r.code !in 200..299) return SignIn.Failed(when (errorCode(r.body)) {
            "captcha" -> if (captchaToken.isNullOrEmpty()) {
                "This gallery requires verification, but this build didn't send a challenge answer. Use a build configured with the gallery's Turnstile site key."
            } else "The verification check was refused."
            "limit" -> "Too many sign-in requests. Try again later."
            else -> "The gallery refused sign-in (${r.code})."
        })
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
            http.execute(request("POST", "/v1/sessions/refresh", body))
        } catch (e: IOException) {
            // offline: keep what we have, and keep using it only while it is still valid
            return s.takeIf { it.expiresAtMs > nowMs() }
        }
        // Only a refusal of the token itself ends the identity. A rate limit (429), a timeout or a server error
        // says "later", and a person who cannot log back in must not lose the ability to delete what they shared.
        if (r.code == 401 && errorCode(r.body) == "unauthorized") { store.clear(); return null }
        if (r.code !in 200..299) return s.takeIf { it.expiresAtMs > nowMs() }
        val fresh = parseSession(r.body)?.takeIf { it.userId == s.userId }
            ?: return s.takeIf { it.expiresAtMs > nowMs() }
        store.save(fresh)
        return fresh
    }

    /** True while an identity is kept on this phone, even if it cannot be renewed right now. */
    fun isSignedIn(): Boolean = config.isConfigured && store.load() != null

    /** Forgets the login on this phone; a kept owner code can still recover its shares. */
    @Synchronized
    fun signOut() {
        val s = store.load()
        store.clear()
        if (config.isConfigured && s != null) try {
            http.execute(request("DELETE", "/v1/session", null, bearer = s.accessToken))
        } catch (_: IOException) { /* Local sign-out works offline. */ }
    }

    private fun request(method: String, path: String, body: String?, bearer: String? = null) = HttpRequest(
        method, config.baseUrl + path,
        buildMap {
            if (body != null) put("Content-Type", "application/json")
            if (bearer != null) put("Authorization", "Bearer $bearer")
        },
        body,
    )

    private fun parseSession(text: String): CommunitySession? {
        val o = parseObject(text) ?: return null
        val access = o.string("access_token") ?: return null
        val refresh = o.string("refresh_token") ?: return null
        val user = (o["user"] as? JsonObject)?.string("id")?.takeIf(UUID::matches) ?: return null
        val expires = (o["expires_in"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 } ?: return null
        return CommunitySession(access, refresh, nowMs() + expires.coerceAtMost(7 * 24 * 3600L) * 1000, user)
    }

    private fun JsonObject.string(key: String) =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content

    private fun parseObject(text: String) = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: IllegalArgumentException) { null }

    private fun errorCode(body: String) = parseObject(body)?.string("code")

    companion object {
        const val EXPIRY_MARGIN_MS = 60_000L
        val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}
