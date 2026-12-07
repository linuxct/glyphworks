package space.linuxct.glyphworks.community

import org.junit.Assert.*
import org.junit.Test

class CommunityAuthTest {
    private var now = 1_000_000L
    private val http = FakeHttp()
    private val store = MemorySessionStore()
    private val auth = CommunityAuth(CONFIG, http, store) { now }

    @Test fun anAnonymousIdentityIsMadeWithTheTurnstileAnswer() {
        http.on("/v1/sessions", 201, sessionReply())
        val r = auth.signInAnonymously(TOKEN)
        assertEquals(CommunitySession("acc", "ref", now + 3_600_000, USER), (r as SignIn.Done).session)
        assertEquals(r.session, store.session)
        val req = http.requests.single()
        assertEquals("POST", req.method); assertEquals("${CONFIG.baseUrl}/v1/sessions", req.url)
        assertEquals(mapOf("Content-Type" to "application/json"), req.headers)
        assertEquals("""{"captcha_token":"$TOKEN"}""", req.body)
    }

    @Test fun aProjectWithoutTurnstileSendsNoToken() {
        http.on("/v1/sessions", 201, sessionReply())
        assertTrue(auth.signInAnonymously(null) is SignIn.Done)
        assertFalse(http.requests.single().body!!.contains("captcha"))
    }

    @Test fun aRefusedCheckGivesTheServersReasonAndKeepsNothing() {
        http.on("/v1/sessions", 403, """{"code":"captcha"}""")
        val r = auth.signInAnonymously(TOKEN)
        assertEquals(SignIn.Failed("The verification check was refused."), r); assertNull(store.session)
    }

    @Test fun aGalleryRequiringVerificationDoesNotBlameTheUserForAnUnconfiguredBuild() {
        http.on("/v1/sessions", 403, """{"code":"captcha"}""")
        val noWidget = CommunityAuth(CommunityConfig(CONFIG.baseUrl), http, store)
        val result = noWidget.signInAnonymously(null) as SignIn.Failed
        assertTrue(result.message.contains("this build didn't send a challenge answer"))
        assertNull(store.session)
    }

    @Test fun garbageRepliesAndOutagesDoNotMakeAnIdentity() {
        for ((code, body) in listOf(500 to "oops", 200 to "not json", 200 to """{"access_token":"a"}""", 200 to sessionReply(user = "not-a-uuid"), 200 to """{"access_token":"","refresh_token":"r","user":{"id":"$USER"}}""")) {
            val h = FakeHttp().also { it.on("/v1/sessions", code, body) }
            val s = MemorySessionStore(); val a = CommunityAuth(CONFIG, h, s) { now }
            assertTrue("$code $body", a.signInAnonymously(TOKEN) is SignIn.Failed); assertNull(s.session)
        }
        http.offline = true
        assertEquals(SignIn.Failed("No connection."), auth.signInAnonymously(TOKEN))
    }

    @Test fun aFreshSessionIsReturnedWithoutTouchingTheNetwork() {
        store.session = CommunitySession("a", "r", now + 10 * 60_000, USER)
        assertEquals("a", auth.session()!!.accessToken); assertTrue(http.requests.isEmpty())
        assertNull(CommunityAuth(CONFIG, http, MemorySessionStore()) { now }.session())
    }

    @Test fun anExpiringSessionIsRefreshedOnceAndTheNewTokenIsKept() {
        store.session = CommunitySession("old", "r1", now + 30_000, USER)
        http.on("/v1/sessions/refresh", 200, sessionReply(access = "new", refresh = "r2"))
        assertEquals("new", auth.session()!!.accessToken); assertEquals("new", auth.session()!!.accessToken)
        assertEquals(1, http.requests.size)
        assertTrue(http.requests[0].body!!.contains("\"refresh_token\":\"r1\""))
        assertFalse(http.requests[0].headers.containsKey("Authorization"))
        assertEquals("r2", store.session!!.refreshToken)
    }

    @Test fun aRefusedRefreshMeansTheIdentityIsGone() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        http.on("/v1/sessions/refresh", 401, """{"code":"unauthorized"}""")
        assertNull(auth.session()); assertNull(store.session)
    }

    @Test fun aRateLimitedRefreshKeepsTheIdentityAndNeverReplacesIt() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        for (code in listOf(404, 429, 408, 500, 502, 503, 504)) {
            http.on("/v1/sessions/refresh", code)
            assertNull("expired and not renewable: no session to use ($code)", auth.session())
            assertNotNull("but the identity is kept ($code)", store.session); assertEquals("r1", store.session!!.refreshToken)
            assertTrue(auth.isSignedIn())
        }
        http.on("/v1/sessions/refresh", 200, sessionReply(access = "later", refresh = "r2"))
        assertEquals("later", auth.session()!!.accessToken); assertEquals("r2", store.session!!.refreshToken)
    }

    @Test fun refreshCannotSwitchTheStoredAccount() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        http.on("/v1/sessions/refresh", 200, sessionReply(user = OTHER))
        assertNull(auth.session()); assertEquals(USER, store.session?.userId)
    }

    @Test fun aStoredIdentityIsNeverOverwrittenByASecondSignIn() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        http.on("/v1/sessions", 201, sessionReply(user = OTHER))
        assertTrue(auth.signInAnonymously(TOKEN) is SignIn.Failed)
        assertEquals(USER, store.session!!.userId); assertTrue(http.requests.isEmpty())
    }

    @Test fun beingOfflineKeepsAValidSessionAndNeverInventsOne() {
        http.offline = true
        store.session = CommunitySession("a", "r", now + 30_000, USER)
        assertEquals("a", auth.session()!!.accessToken); assertNotNull(store.session)
        store.session = CommunitySession("a", "r", now - 5, USER)
        assertNull(auth.session()); assertNotNull("an expired token is kept for when the network is back", store.session)
        http.offline = false; http.on("/v1/sessions/refresh", 200, sessionReply(access = "back"))
        assertEquals("back", auth.session()!!.accessToken)
    }

    @Test fun aServerErrorOnRefreshIsNotTheEndOfTheIdentity() {
        store.session = CommunitySession("a", "r", now + 1_000, USER)
        http.on("/v1/sessions/refresh", 503, "down")
        assertEquals("a", auth.session()!!.accessToken); assertNotNull(store.session)
    }

    @Test fun signingOutForgetsTheIdentityEvenIfTheServerCannotBeReached() {
        store.session = CommunitySession("a", "r", now + 600_000, USER)
        http.offline = true
        auth.signOut()
        assertNull(store.session); assertFalse(auth.isSignedIn())
        assertEquals("Bearer a", http.requests.single().headers["Authorization"])
        assertEquals("DELETE", http.requests.single().method)
        assertEquals("${CONFIG.baseUrl}/v1/session", http.requests.single().url)
    }

    @Test fun turnstileIsUsedOnlyWhenTheBuildHasASiteKey() {
        assertTrue(CONFIG.usesTurnstile)
        assertFalse(CommunityConfig(CONFIG.baseUrl).usesTurnstile)
        assertFalse(CommunityConfig(CONFIG.baseUrl, "bad key!").usesTurnstile)
        assertFalse(CommunityConfig(CONFIG.baseUrl, "short").usesTurnstile)
    }

    @Test fun configIsOnlyUsableOverHttps() {
        assertFalse(CommunityConfig("http://insecure.example").isConfigured)
        assertTrue(CommunityConfig("https://gallery.example").isConfigured)
        assertFalse(CommunityConfig("https://x .co").isConfigured)
        assertFalse(CommunityConfig("").isConfigured)
        for (invalid in listOf("https://", "https:///project", "https://user@x.example", "https://x.example:90000", "https://x.example?q=1", "https://x.example/#section")) {
            assertFalse(invalid, CommunityConfig(invalid).isConfigured)
        }
        assertTrue(CONFIG.isConfigured)
    }

    @Test fun anInvalidEndpointCannotSignUpRefreshUseABearerOrLogOutRemotely() {
        val bad = CommunityAuth(CONFIG.copy(baseUrl = "https://"), http, store) { now }
        assertTrue(bad.signInAnonymously(TOKEN) is SignIn.Failed)
        for (expires in listOf(now - 1, now + 600_000)) {
            store.session = CommunitySession("secret-access", "secret-refresh", expires, USER)
            assertFalse(bad.isSignedIn())
            assertNull(bad.session())
            bad.signOut()
        }
        assertTrue(http.requests.isEmpty())
    }
}
