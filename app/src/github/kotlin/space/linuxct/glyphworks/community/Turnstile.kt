package space.linuxct.glyphworks.community

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

/**
 * The page that shows Cloudflare Turnstile, and the bridge that hands its answer back to the app.
 * It is loaded with the project's own address as its base URL, which is the hostname Turnstile was
 * set up to allow. The site key is checked before it goes into the page; the server verifies the
 * opaque token with Cloudflare.
 */
object TurnstilePage {
    /** The page, or null if [siteKey] does not look like a site key (it is written into the page). */
    fun html(siteKey: String, compact: Boolean): String? {
        if (!CommunityConfig.SITE_KEY.matches(siteKey)) return null
        val size = if (compact) "compact" else "normal"
        val width = if (compact) 150 else 300
        return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;background:transparent}#w{width:${width}px;margin:0 auto}iframe{display:block}</style>
</head><body><div id="w"></div><script>
function ready(){turnstile.render('#w',{sitekey:'$siteKey',size:'$size',theme:'auto',retry:'never',
callback:function(t){Android.onToken(t)},
'error-callback':function(c){Android.onError(String(c));return true},
'expired-callback':function(){Android.onExpired()},
'timeout-callback':function(){Android.onExpired()}});}
</script>
<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&amp;onload=ready" async onerror="Android.onError(null)"></script>
</body></html>"""
    }

    /** Only Turnstile's HTTPS frame and its local child documents may navigate, never the main page. */
    internal fun allowsNavigation(mainFrame: Boolean, url: Uri): Boolean {
        if (mainFrame) return false
        return when (url.scheme) {
            "https" -> url.encodedAuthority.equals("challenges.cloudflare.com", ignoreCase = true) ||
                url.encodedAuthority.equals("challenges.cloudflare.com:443", ignoreCase = true)
            "about" -> url.encodedSchemeSpecificPart == "blank" || url.encodedSchemeSpecificPart == "srcdoc"
            else -> false
        }
    }
}

/** WebView calls these methods on its private bridge thread. Deliver one outcome per attempt, on the UI thread. */
class TurnstileBridge(
    private val deliver: (String) -> Unit,
    private val fail: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var active = true // only read or changed on the main thread

    fun close() { active = false }

    private fun finish(result: () -> Unit) {
        main.post {
            if (active) {
                close()
                result()
            }
        }
    }

    @JavascriptInterface
    fun onToken(token: String?) = finish {
        if (token != null && token.length in 1..2048) deliver(token) else fail("error")
    }

    @JavascriptInterface
    fun onError(code: String?) = finish {
        // Never echo arbitrary page data (including tokens) in an error message.
        fail(if (code != null && code.length == 6 && code.all { it in '0'..'9' }) code else "error")
    }

    @JavascriptInterface
    fun onExpired() = finish { fail("expired") }
}
