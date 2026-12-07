package space.linuxct.glyphworks.community

import org.junit.Assert.*
import org.junit.Test

class CommunityAuthTest {
    private var now = 1_000_000L
    private val http = FakeHttp()
    private val store = MemorySessionStore()
    private val auth = CommunityAuth(CONFIG, http, store) { now }

    @Test fun anAnonymousIdentityIsMadeWithTheTurnstileAnswerAndOnlyThePublishableKey() {
        http.on("/auth/v1/signup", 200, sessionReply())
        val r = auth.signInAnonymously(TOKEN)
        assertEquals(CommunitySession("acc", "ref", now + 3_600_000, USER), (r as SignIn.Done).session)
        assertEquals(r.session, store.session)
        val req = http.requests.single()
        assertEquals("POST", req.method); assertEquals("https://proj.supabase.co/auth/v1/signup", req.url)
        assertEquals("anon-key", req.headers["apikey"])
        assertFalse("a publishable key is not a JWT, so it is never a bearer token", req.headers.containsKey("Authorization"))
        assertTrue(req.body!!.contains("\"gotrue_meta_security\":{\"captcha_token\":\"$TOKEN\"}"))
    }

    @Test fun aProjectWithoutTurnstileSendsNoToken() {
        http.on("/auth/v1/signup", 200, sessionReply())
        assertTrue(auth.signInAnonymously(null) is SignIn.Done)
        assertFalse(http.requests.single().body!!.contains("captcha"))
    }

    @Test fun aRefusedCheckGivesTheServersReasonAndKeepsNothing() {
        http.on("/auth/v1/signup", 400, """{"error_code":"captcha_failed","msg":"captcha verification process failed"}""")
        val r = auth.signInAnonymously(TOKEN)
        assertEquals(SignIn.Failed("captcha verification process failed"), r); assertNull(store.session)
    }

    @Test fun garbageRepliesAndOutagesDoNotMakeAnIdentity() {
        for ((code, body) in listOf(500 to "oops", 200 to "not json", 200 to """{"access_token":"a"}""", 200 to sessionReply(user = "not-a-uuid"), 200 to """{"access_token":"","refresh_token":"r","user":{"id":"$USER"}}""")) {
            val h = FakeHttp().also { it.on("/auth/v1/signup", code, body) }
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
        http.on("grant_type=refresh_token", 200, sessionReply(access = "new", refresh = "r2"))
        assertEquals("new", auth.session()!!.accessToken); assertEquals("new", auth.session()!!.accessToken)
        assertEquals(1, http.requests.size)
        assertTrue(http.requests[0].body!!.contains("\"refresh_token\":\"r1\""))
        assertFalse(http.requests[0].headers.containsKey("Authorization"))
        assertEquals("r2", store.session!!.refreshToken)
    }

    @Test fun aRefusedRefreshMeansTheIdentityIsGone() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        http.on("grant_type=refresh_token", 400, """{"error":"invalid_grant"}""")
        assertNull(auth.session()); assertNull(store.session)
    }

    @Test fun aRateLimitedRefreshKeepsTheIdentityAndNeverReplacesIt() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        for (code in listOf(429, 408, 500, 502, 503, 504)) {
            http.on("grant_type=refresh_token", code, """{"error_code":"over_request_rate_limit"}""")
            assertNull("expired and not renewable: no session to use ($code)", auth.session())
            assertNotNull("but the identity is kept ($code)", store.session); assertEquals("r1", store.session!!.refreshToken)
            assertTrue(auth.isSignedIn())
        }
        http.on("grant_type=refresh_token", 200, sessionReply(access = "later", refresh = "r2"))
        assertEquals("later", auth.session()!!.accessToken); assertEquals("r2", store.session!!.refreshToken)
    }

    @Test fun onlyARefusedTokenEndsTheIdentity() {
        for (code in listOf(400, 401, 403, 404, 422)) {
            store.session = CommunitySession("old", "r1", now - 1, USER)
            http.on("grant_type=refresh_token", code, """{"error_code":"refresh_token_not_found"}""")
            assertNull(auth.session()); assertNull("$code ends it", store.session); assertFalse(auth.isSignedIn())
        }
    }

    @Test fun aStoredIdentityIsNeverOverwrittenByASecondSignIn() {
        store.session = CommunitySession("old", "r1", now - 1, USER)
        http.on("/auth/v1/signup", 200, sessionReply(user = OTHER))
        assertTrue(auth.signInAnonymously(TOKEN) is SignIn.Failed)
        assertEquals(USER, store.session!!.userId); assertTrue(http.requests.isEmpty())
    }

    @Test fun beingOfflineKeepsAValidSessionAndNeverInventsOne() {
        http.offline = true
        store.session = CommunitySession("a", "r", now + 30_000, USER)
        assertEquals("a", auth.session()!!.accessToken); assertNotNull(store.session)
        store.session = CommunitySession("a", "r", now - 5, USER)
        assertNull(auth.session()); assertNotNull("an expired token is kept for when the network is back", store.session)
        http.offline = false; http.on("grant_type=refresh_token", 200, sessionReply(access = "back"))
        assertEquals("back", auth.session()!!.accessToken)
    }

    @Test fun aServerErrorOnRefreshIsNotTheEndOfTheIdentity() {
        store.session = CommunitySession("a", "r", now + 1_000, USER)
        http.on("grant_type=refresh_token", 503, "down")
        assertEquals("a", auth.session()!!.accessToken); assertNotNull(store.session)
    }

    @Test fun signingOutForgetsTheIdentityEvenIfTheServerCannotBeReached() {
        store.session = CommunitySession("a", "r", now + 600_000, USER)
        http.offline = true
        auth.signOut()
        assertNull(store.session); assertFalse(auth.isSignedIn())
        assertEquals("Bearer a", http.requests.single().headers["Authorization"])
    }

    @Test fun turnstileIsUsedOnlyWhenTheBuildHasASiteKey() {
        assertTrue(CONFIG.usesTurnstile)
        assertFalse(CommunityConfig("https://x.supabase.co", "k", "").usesTurnstile)
        assertFalse("a key that is not a key is not used", CommunityConfig("https://x.supabase.co", "k", "bad key!").usesTurnstile)
        assertFalse(CommunityConfig("https://x.supabase.co", "k", "short").usesTurnstile)
    }

    @Test fun configIsOnlyUsableOverHttps() {
        assertFalse(CommunityConfig("http://insecure.example", "k").isConfigured)
        assertFalse(CommunityConfig("https://x.supabase.co", " ").isConfigured)
        assertFalse(CommunityConfig("https://x .co", "k").isConfigured)
        assertFalse(CommunityConfig("", "").isConfigured)
        for (invalid in listOf("https://", "https:///project", "https://user@x.example", "https://x.example:90000", "https://x.example?q=1", "https://x.example/#section")) {
            assertFalse(invalid, CommunityConfig(invalid, "k").isConfigured)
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
