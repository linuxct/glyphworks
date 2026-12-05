package space.linuxct.glyphworks.community

import org.junit.Assert.*
import org.junit.Test

class TurnstileTest {
    @Test fun thePageCarriesTheSiteKeyAndReportsBackThroughTheBridge() {
        val html = TurnstilePage.html(SITE_KEY)!!
        assertTrue(html.contains("sitekey:'$SITE_KEY'"))
        for (hook in listOf("Android.onToken", "Android.onError", "Android.onExpired")) assertTrue(hook, html.contains(hook))
        assertTrue(html.contains("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertFalse("nothing but Cloudflare's script is loaded", Regex("src=\"(?!https://challenges.cloudflare.com/)").containsMatchIn(html))
    }

    @Test fun aSiteKeyThatCouldBreakOutOfThePageIsRefused() {
        for (bad in listOf("", "short", "0x4AAA'});alert(1);//", "key with spaces 123456", "<script>alert(1)</script>", "a".repeat(65), "0x4AAAAAAGe_Fgt35KJJu-qr\n"))
            assertNull(bad, TurnstilePage.html(bad))
    }

    @Test fun onlyTokensThatLookLikeTokensAreAccepted() {
        assertTrue(TurnstilePage.looksLikeToken(TOKEN))
        for (bad in listOf("", "short", "has space in it 0123456789012345", "<script>0123456789012345678", "a".repeat(5000), "tok'en0123456789012345", "tok\nen012345678901234567"))
            assertFalse(bad, TurnstilePage.looksLikeToken(bad))
    }

    @Test fun theBridgePassesOnGoodTokensAndTreatsEverythingElseAsAFailure() {
        val tokens = ArrayList<String>(); val failures = ArrayList<String>()
        val b = TurnstileBridge({ tokens.add(it) }, { failures.add(it) })
        b.onToken(TOKEN); b.onToken(null); b.onToken("nope"); b.onToken("<b>0123456789012345678901</b>")
        assertEquals(listOf(TOKEN), tokens); assertEquals(3, failures.size)
        failures.clear()
        b.onError("300030"); b.onError(null); b.onError("<img src=x onerror=1>"); b.onError("x".repeat(500)); b.onExpired()
        assertEquals(listOf("300030", "error", "imgsrcxonerror1", "x".repeat(32), "expired"), failures)
    }
}
