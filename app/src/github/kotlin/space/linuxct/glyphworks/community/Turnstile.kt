package space.linuxct.glyphworks.community

import android.webkit.JavascriptInterface

/**
 * The page that shows Cloudflare Turnstile, and the bridge that hands its answer back to the app.
 * It is loaded with the project's own address as its base URL, which is the hostname Turnstile was
 * set up to allow. Nothing here is trusted: the site key is checked before it goes into the page,
 * and a token is checked for shape before it is used (the server does the real verification).
 */
object TurnstilePage {
    /** The page, or null if [siteKey] does not look like a site key (it is written into the page). */
    fun html(siteKey: String): String? {
        if (!CommunityConfig.SITE_KEY.matches(siteKey)) return null
        return """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:transparent}body{display:flex;align-items:center;justify-content:center}</style>
<script src="https://challenges.cloudflare.com/turnstile/v0/api.js?onload=ready" async defer></script>
</head><body><div id="w"></div><script>
function ready(){turnstile.render('#w',{sitekey:'$siteKey',theme:'auto',
callback:function(t){Android.onToken(t)},
'error-callback':function(c){Android.onError(String(c))},
'expired-callback':function(){Android.onExpired()},
'timeout-callback':function(){Android.onExpired()}});}
</script></body></html>"""
    }

    /** Turnstile tokens are long strings of letters, digits, dots, dashes and underscores. */
    fun looksLikeToken(t: String): Boolean = t.length in 20..4096 && t.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
}

/** Receives Turnstile's callbacks from the page. Every method can be called by the page's script, so each checks its input. */
class TurnstileBridge(
    // named apart from the methods below, which the page calls: a method and a callback with the
    // same name would call themselves
    private val deliver: (String) -> Unit,
    private val fail: (String) -> Unit,
) {
    @JavascriptInterface
    fun onToken(token: String?) {
        if (token != null && TurnstilePage.looksLikeToken(token)) deliver(token) else fail("bad token")
    }

    @JavascriptInterface
    fun onError(code: String?) { fail((code ?: "").filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(32).ifEmpty { "error" }) }

    @JavascriptInterface
    fun onExpired() { fail("expired") }
}
