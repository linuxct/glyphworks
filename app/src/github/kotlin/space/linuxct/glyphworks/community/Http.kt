package space.linuxct.glyphworks.community

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

class HttpResponse(val code: Int, val body: String)

/** The one place the gallery touches the network, so tests can stand in for it. */
fun interface HttpTransport {
    @Throws(IOException::class)
    fun execute(request: HttpRequest): HttpResponse
}

/**
 * Plain `HttpURLConnection`: no library, no redirects followed, HTTPS only, and a ceiling on how
 * much of a response is read, because the other end is a server we do not control.
 */
class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
    private val maxResponseBytes: Int = MAX_RESPONSE_BYTES,
) : HttpTransport {

    override fun execute(request: HttpRequest): HttpResponse {
        if (!request.url.startsWith("https://")) throw IOException("refusing a non-HTTPS request")
        val conn = URL(request.url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = request.method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            for ((k, v) in request.headers) conn.setRequestProperty(k, v)
            request.body?.let {
                conn.doOutput = true
                conn.outputStream.use { out -> out.write(it.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            return HttpResponse(code, stream?.use { readCapped(it) }.orEmpty())
        } finally {
            conn.disconnect()
        }
    }

    private fun readCapped(input: java.io.InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > maxResponseBytes) throw IOException("response too large")
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object { const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024 }
}
