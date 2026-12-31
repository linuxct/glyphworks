package space.linuxct.glyphworks.toyengine.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.ToySources
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import kotlin.math.roundToInt

class PhoneReadingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val start = selectedKey(intent)?.let { "$PAGE#$it" } ?: PAGE
        setContent {
            GlyphWorksTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = ::finish) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.onb_back))
                            }
                            Text(stringResource(R.string.phone_readings_page_title), style = MaterialTheme.typography.titleLarge)
                        }
                        val page by produceState<String?>(null) {
                            value = withContext(Dispatchers.IO) {
                                assets.open(ASSET).bufferedReader().use { it.readText() }
                            }
                        }
                        page?.let { html ->
                            AndroidView(
                                factory = { referenceView(start, html) },
                                modifier = Modifier.fillMaxSize(),
                                onRelease = WebView::destroy,
                            )
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun referenceView(start: String, html: String) = WebView(this).apply {
        settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            textZoom = (resources.configuration.fontScale * 100).roundToInt()
            builtInZoomControls = true
            displayZoomControls = false
            // Only the bundled page's search and selection script runs. No JavaScript bridge.
            javaScriptEnabled = true
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame || request.isRedirect || request.method != "GET") return true
                val url = request.url.toString()
                if (url.startsWith("$PAGE#")) return false
                if (!request.hasGesture()) return true
                if (url.startsWith(USE)) {
                    val key = url.removePrefix(USE)
                    if (key in ToySources.keys) {
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_KEY, key))
                        finish()
                    }
                } else if (url.startsWith("https://developer.android.com/reference/") ||
                    url == "https://open-meteo.com/en/docs" || url == "https://creativecommons.org/licenses/by/4.0/"
                ) {
                    openDocumentation(request.url)
                }
                return true
            }
        }
        // The HTTPS origin resolves relative links only. It is never loaded over the network.
        loadDataWithBaseURL(start, html, "text/html", "UTF-8", start)
    }

    private fun openDocumentation(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.system_source_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val ASSET = "phone-readings.html"
        private const val PAGE = "https://appassets.androidplatform.net/$ASSET"
        private const val USE = "$PAGE?use="
        private const val EXTRA_KEY = "reading_key"

        internal fun intent(context: Context, key: String?): Intent =
            Intent(context, PhoneReadingsActivity::class.java).putExtra(EXTRA_KEY, key)

        internal fun selectedKey(data: Intent?): String? =
            data?.getStringExtra(EXTRA_KEY)?.takeIf { it in ToySources.keys }
    }
}
