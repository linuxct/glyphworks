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
        http.on("/rest/v1/toys_feed", 200, "[]")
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
                assertTrue(only.url.startsWith("$endpoint/rest/v1/")); assertNull(only.headers["Authorization"])
            }
        }
        val rotatedKey = CONFIG.copy(anonKey = "new-publishable-key")
        assertEquals(session.copy(expiresAtMs = now - 1), sessions(rotatedKey).load())
        assertEquals(owner, owners(rotatedKey).load())
        http.on("grant_type=refresh_token", 200, sessionReply())
        assertEquals("acc", auth(rotatedKey).session()?.accessToken)
        val refresh = http.requests.last()
        assertTrue(refresh.url.startsWith(CONFIG.baseUrl + "/auth/")); assertTrue(refresh.body!!.contains(session.refreshToken))
    }

    @Test fun aLegacyCodeRemainsAvailableForExplicitRecoveryButIsNotAnActiveCredential() {
        context.getSharedPreferences("community_session", Context.MODE_PRIVATE).edit()
            .putString("access", "old-access").putString("refresh", "old-refresh").putString("user", USER)
            .putLong("expires", now - 1).commit()
        context.getSharedPreferences("community_owner", Context.MODE_PRIVATE).edit()
            .putString("secret", originalCode).putString("owner", USER).commit()
        val c = controller(CONFIG)
        c.refreshAccount()
        assertNull(c.account); assertNull(c.ownerId); assertNull(c.recoveryCode)
        assertEquals(originalCode, c.legacyRecoveryCode)
        assertTrue(http.requests.isEmpty())

        http.on("/auth/v1/signup", 200, sessionReply(user = OTHER))
        http.on("/rpc/register_owner", 200, "\"$OTHER\"")
        c.shareToy("Rain", SAMPLE_TOY)
        assertEquals(OwnerRecord(newCode, OTHER), owners(CONFIG).load())
        assertEquals(originalCode, controller(CONFIG).legacyRecoveryCode)
        assertTrue(http.requests.none { r -> r.body.orEmpty().contains(originalCode) || r.body.orEmpty().contains("old-refresh") || r.headers["Authorization"] == "Bearer old-access" })

        http.requests.clear()
        http.on("/rpc/claim_owner", 200, "\"$USER\"")
        c.restore(originalCode)
        assertEquals(OwnerRecord(originalCode, USER), owners(CONFIG).load())
        assertEquals(listOf(CONFIG.baseUrl + "/rest/v1/rpc/claim_owner"), http.requests.filter { it.body.orEmpty().contains(originalCode) }.map { it.url })
    }

    @Test fun anExpiredAccountCannotOrphanTheCodeOrRegisterItUnderTheNextAccount() {
        sessions(CONFIG).save(session.copy(expiresAtMs = now - 1))
        owners(CONFIG).save(OwnerRecord(originalCode, USER))
        http.on("grant_type=refresh_token", 400, """{"error":"invalid_grant"}""")
        http.on("/auth/v1/signup", 200, sessionReply(user = OTHER))
        val c = controller(CONFIG)
        c.refreshAccount()
        assertNull(c.account); assertNull(c.ownerId); assertEquals(originalCode, c.recoveryCode)
        c.shareToy("Rain", SAMPLE_TOY)
        assertEquals(OTHER, c.account?.userId)
        assertEquals(R.string.community_owner_restore_required, c.message?.res)
        val reopened = controller(CONFIG)
        assertEquals(originalCode, reopened.recoveryCode); assertNull(reopened.ownerId)
        assertTrue(http.requests.none { it.body.orEmpty().contains(originalCode) || it.url.contains("/storage/") })
        http.on("/rpc/claim_owner", 200, "\"$USER\"")
        reopened.restore(originalCode)
        assertEquals(USER, owners(CONFIG).load()?.ownerId)
    }
}
