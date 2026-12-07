package space.linuxct.glyphworks.community

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.ToyStore
import java.security.MessageDigest
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ProjectCredentialsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val http = FakeHttp()
    private val now = 1_000L
    private val session = CommunitySession("original-access", "original-refresh", now + 600_000L, USER)
    private val originalCode = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private val newCode = "Z".repeat(24)
    private fun sessions(cfg: CommunityConfig) = PrefsSessionStore(context, cfg)
    private fun owners(cfg: CommunityConfig) = PrefsOwnerStore(context, cfg)
    private fun auth(cfg: CommunityConfig) = CommunityAuth(cfg, http, sessions(cfg)) { now }
    private fun controller(cfg: CommunityConfig): CommunityController {
        val auth = auth(cfg)
        return CommunityController(
            testGalleryClient(cfg, http, auth, owners(cfg)), auth, ToyStore(tmp.root),
            CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, newCode = { newCode },
        )
    }

    @Test fun changingHostPortOrBasePathCannotSendThePreviousBearerOrRefreshToken() {
        val owner = OwnerRecord(originalCode, USER)
        sessions(CONFIG).save(session)
        owners(CONFIG).save(owner)
        http.on("/v1/toys?", 200, "[]")
        for (endpoint in listOf("https://other.example", CONFIG.baseUrl + ":8443", CONFIG.baseUrl + "/another-project")) {
            val next = CONFIG.copy(baseUrl = endpoint)
            for (expires in listOf(session.expiresAtMs, now - 1)) {
                sessions(CONFIG).save(session.copy(expiresAtMs = expires))
                http.requests.clear()
                val auth = auth(next)
                assertFalse(auth.isSignedIn())
                val client = testGalleryClient(next, http, auth, owners(next))
                assertNull(client.ownerId())
                assertNull(owners(next).load())
                assertTrue(client.list(null, 0) is Outcome.Ok)
                auth.signOut()
                val only = http.requests.single()
                assertTrue(only.url.startsWith("$endpoint/v1/toys?")); assertNull(only.headers["Authorization"])
            }
        }
        val rotatedKey = CONFIG.copy(turnstileSiteKey = "another-site-key")
        assertEquals(session.copy(expiresAtMs = now - 1), sessions(rotatedKey).load())
        assertEquals(owner, owners(rotatedKey).load())
        http.on("/v1/sessions/refresh", 200, sessionReply())
        assertEquals("acc", auth(rotatedKey).session()?.accessToken)
        val refresh = http.requests.last()
        assertEquals(CONFIG.baseUrl + "/v1/sessions/refresh", refresh.url); assertTrue(refresh.body!!.contains(session.refreshToken))
    }

    @Test fun theNewServiceCannotInheritCredentialsEvenAtTheSameUrl() {
        val hash = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(CONFIG.baseUrl.toByteArray(Charsets.UTF_8)),
        )
        for (suffix in listOf("", "_$hash")) {
            context.getSharedPreferences("community_session$suffix", Context.MODE_PRIVATE).edit()
                .putString("access", session.accessToken).putString("refresh", session.refreshToken)
                .putString("user", USER).putLong("expires", now - 1).commit()
            context.getSharedPreferences("community_owner$suffix", Context.MODE_PRIVATE).edit()
                .putString("secret", originalCode).putString("owner", USER).putString("account", USER).commit()
        }
        val c = controller(CONFIG)
        c.refreshAccount()
        assertNull(c.account); assertNull(c.ownerId); assertNull(c.recoveryCode)
        assertTrue(http.requests.isEmpty())
    }

    @Test fun anExpiredAccountCannotOrphanTheCodeOrRegisterItUnderTheNextAccount() {
        sessions(CONFIG).save(session.copy(expiresAtMs = now - 1))
        owners(CONFIG).save(OwnerRecord(originalCode, USER))
        http.on("/v1/sessions/refresh", 401, """{"code":"unauthorized"}""")
        http.on({ it.url == "${CONFIG.baseUrl}/v1/sessions" }) { HttpResponse(201, sessionReply(user = OTHER)) }
        val c = controller(CONFIG)
        c.refreshAccount()
        assertNull(c.account); assertNull(c.ownerId); assertEquals(originalCode, c.recoveryCode)
        c.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
        assertEquals(OTHER, c.account?.userId)
        assertEquals(R.string.community_owner_restore_required, c.message?.res)
        val reopened = controller(CONFIG)
        assertEquals(originalCode, reopened.recoveryCode); assertNull(reopened.ownerId)
        assertTrue(http.requests.none { it.body.orEmpty().contains(originalCode) || it.url.endsWith("/v1/toys") })
        http.on("/v1/owner/claim", 200, "\"$USER\"")
        reopened.restore(originalCode)
        assertEquals(USER, owners(CONFIG).load()?.ownerId)
    }
}
