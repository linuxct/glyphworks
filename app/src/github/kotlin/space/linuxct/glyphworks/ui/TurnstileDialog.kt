package space.linuxct.glyphworks.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.community.CommunityConfig
import space.linuxct.glyphworks.community.TurnstileBridge
import space.linuxct.glyphworks.community.TurnstilePage

/**
 * The one-time "are you a person" check. Cloudflare Turnstile runs in a WebView with file and
 * content access disabled. [onResult] gets the answer, or null if the person cancels.
 */
@Composable
internal fun TurnstileDialog(siteKey: String, baseUrl: String, onResult: (String?) -> Unit) {
    val validKey = remember(siteKey) { CommunityConfig.SITE_KEY.matches(siteKey) }
    var problem by remember(siteKey, baseUrl) { mutableStateOf<String?>(if (validKey) null else "error") }
    val result by rememberUpdatedState(onResult)
    CommunityAlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(stringResource(R.string.community_verify_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_verify_body), style = MaterialTheme.typography.bodyMedium)
                val error = problem
                if (error != null) {
                    val message = when (error) {
                        "error" -> stringResource(R.string.community_verify_failed)
                        "expired" -> stringResource(R.string.community_verify_expired)
                        else -> stringResource(R.string.community_verify_failed_code, error)
                    }
                    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("turnstile-problem"))
                } else BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Cloudflare's normal frame is 300 × 65 CSS pixels; compact is 150 × 140.
                    val compact = maxWidth < 301.dp
                    key(siteKey, baseUrl, compact) {
                        val bridge = remember { TurnstileBridge(deliver = { result(it) }, fail = { problem = it }) }
                        ChallengeView(siteKey, baseUrl, compact, bridge)
                    }
                }
            }
        },
        confirmButton = {
            if (problem != null && validKey) {
                TextButton(onClick = { problem = null }) { Text(stringResource(R.string.community_retry)) }
            }
        },
        dismissButton = { TextButton(onClick = { onResult(null) }) { Text(stringResource(R.string.community_cancel)) } },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChallengeView(siteKey: String, baseUrl: String, compact: Boolean, bridge: TurnstileBridge) {
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(if (compact) 144.dp else 70.dp).testTag("turnstile"),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                addJavascriptInterface(bridge, "Android")
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        !TurnstilePage.allowsNavigation(request.isForMainFrame, request.url)

                    // Android skips shouldOverrideUrlLoading for POST navigations.
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        if (request.isForMainFrame && request.method == "POST")
                            WebResourceResponse("text/plain", "UTF-8", 204, "No Content", null, null)
                        else null

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) bridge.onError(null)
                    }
                }
                loadDataWithBaseURL(baseUrl, requireNotNull(TurnstilePage.html(siteKey, compact)), "text/html", "UTF-8", null)
            }
        },
        onRelease = { bridge.close(); it.removeJavascriptInterface("Android"); it.destroy() },
    )
}
