package space.linuxct.glyphworks.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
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
import space.linuxct.glyphworks.community.TurnstileBridge
import space.linuxct.glyphworks.community.TurnstilePage

/**
 * The one-time "are you a person" check. Cloudflare Turnstile runs in a WebView with file and
 * content access disabled. [onResult] gets the answer, or null if the person cancels.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TurnstileDialog(siteKey: String, baseUrl: String, onResult: (String?) -> Unit) {
    val page = remember(siteKey) { TurnstilePage.html(siteKey) }
    var problem by remember(siteKey, baseUrl) { mutableStateOf<String?>(if (page == null) "error" else null) }
    val result by rememberUpdatedState(onResult)
    AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(stringResource(R.string.community_verify_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_verify_body), style = MaterialTheme.typography.bodyMedium)
                val error = problem
                if (error != null) {
                    val message = when (error) {
                        "error" -> stringResource(R.string.community_verify_failed)
                        "expired" -> stringResource(R.string.community_verify_expired)
                        else -> stringResource(R.string.community_verify_failed_code, error)
                    }
                    Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("turnstile-problem"))
                } else if (page != null) key(siteKey, baseUrl) {
                    val bridge = remember { TurnstileBridge(deliver = { result(it) }, fail = { problem = it }) }
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().height(96.dp).testTag("turnstile"),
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
                                loadDataWithBaseURL(baseUrl, page, "text/html", "UTF-8", null)
                            }
                        },
                        onRelease = { bridge.close(); it.removeJavascriptInterface("Android"); it.destroy() },
                    )
                }
            }
        },
        confirmButton = {
            if (problem != null && page != null) {
                TextButton(onClick = { problem = null }) { Text(stringResource(R.string.community_retry)) }
            }
        },
        dismissButton = { TextButton(onClick = { onResult(null) }) { Text(stringResource(R.string.community_cancel)) } },
    )
}
