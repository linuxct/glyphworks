package space.linuxct.glyphworks.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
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
 * The one-time "are you a person" check. Cloudflare Turnstile runs in a locked-down WebView: it may
 * run script and nothing else, and it cannot leave the Turnstile page. The answer goes to
 * [onResult], or null if the person gave up or the check could not run.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TurnstileDialog(siteKey: String, baseUrl: String, onResult: (String?) -> Unit) {
    val page = remember(siteKey) { TurnstilePage.html(siteKey) }
    var problem by remember { mutableStateOf(page == null) }
    AlertDialog(
        onDismissRequest = { onResult(null) },
        title = { Text(stringResource(R.string.community_verify_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_verify_body), style = MaterialTheme.typography.bodyMedium)
                if (problem) Text(stringResource(R.string.community_verify_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("turnstile-problem"))
                else AndroidView(
                    modifier = Modifier.fillMaxWidth().height(96.dp).testTag("turnstile"),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(Color.TRANSPARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.setSupportMultipleWindows(false)
                            addJavascriptInterface(TurnstileBridge(deliver = { onResult(it) }, fail = { problem = true }), "Android")
                            webViewClient = object : WebViewClient() {
                                // The page never navigates: Turnstile works inside frames it creates itself.
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    if (request?.isForMainFrame == true) problem = true
                                }
                            }
                            // the project's own address as the base URL: the hostname Turnstile allows
                            loadDataWithBaseURL(baseUrl, page!!, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { it.removeJavascriptInterface("Android"); it.destroy() },
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { onResult(null) }) { Text(stringResource(R.string.community_cancel)) } },
    )
}
