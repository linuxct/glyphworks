package space.linuxct.glyphworks.community

import android.app.Application
import android.net.Uri
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TurnstileTest {
    @Test fun thePageCarriesTheSiteKeyAndReportsBackThroughTheBridge() {
        val html = TurnstilePage.html(SITE_KEY, compact = false)!!
        assertTrue(html.contains("sitekey:'$SITE_KEY'"))
        for (hook in listOf("Android.onToken", "Android.onError", "Android.onExpired")) assertTrue(hook, html.contains(hook))
        assertTrue(html.contains("https://challenges.cloudflare.com/turnstile/v0/api.js"))
        assertFalse("nothing but Cloudflare's script is loaded", Regex("src=\"(?!https://challenges.cloudflare.com/)").containsMatchIn(html))
    }

    @Test fun aSiteKeyThatCouldBreakOutOfThePageIsRefused() {
        for (bad in listOf("", "short", "0x4AAA'});alert(1);//", "key with spaces 123456", "<script>alert(1)</script>", "a".repeat(65), SITE_KEY + "\n"))
            assertNull(bad, TurnstilePage.html(bad, compact = true))
    }

    @Test fun challengeFramesCanNavigateButCannotReplaceTheTopLevelPage() {
        for (frame in listOf("https://challenges.cloudflare.com/cdn-cgi/challenge-platform/widget", "https://challenges.cloudflare.com:443/", "about:blank", "about:srcdoc")) {
            val url = Uri.parse(frame)
            assertTrue(frame, TurnstilePage.allowsNavigation(false, url))
            assertFalse(frame, TurnstilePage.allowsNavigation(true, url))
        }
        for (other in listOf("https://challenges.cloudflare.com.example/", "https://challenges.cloudflare.com@example.org/",
            "https://challenges.cloudflare.com:8443/", "http://challenges.cloudflare.com/", "about:config", "file:///tmp/x", "content://local/x", "data:text/html,test")) {
            assertFalse(other, TurnstilePage.allowsNavigation(false, Uri.parse(other)))
        }
    }

    @Test fun opaqueTokensAreDeliveredUnchangedOnMainAndOnlyOnce() {
        val tokens = mutableListOf<String>()
        val opaque = "+/= ?'".padEnd(2048, 'x')
        val bridge = TurnstileBridge({
            assertSame(Looper.getMainLooper().thread, Thread.currentThread())
            tokens.add(it)
        }, { fail("Already completed") })
        Thread { bridge.onToken(opaque); bridge.onExpired() }.apply { start(); join() }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(opaque), tokens)
    }

    @Test fun failuresKeepOnlyProviderCodesAndNeverEchoTokenData() {
        val failures = mutableListOf<String>()
        fun attempt() = TurnstileBridge({ fail("Unexpected success") }, failures::add)
        attempt().onExpired()
        for (code in listOf("300030", null, TOKEN)) attempt().onError(code)
        for (token in listOf(null, "", "x".repeat(2049))) attempt().onToken(token)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("expired", "300030", "error", "error", "error", "error", "error"), failures)
    }

    @Test fun closingTheDialogDiscardsAnAlreadyQueuedToken() {
        val bridge = TurnstileBridge({ fail("Closed dialog delivered a token") }, { fail("Unexpected error") })
        Thread { bridge.onToken(TOKEN) }.apply { start(); join() }
        bridge.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
