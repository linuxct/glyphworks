package space.linuxct.glyphworks.toyengine.net

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import space.linuxct.glyphworks.toyengine.ToySources
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.nio.charset.CharacterCodingException
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.coroutines.resume

/** Only safe, displayable failure details cross into the editor. */
internal sealed interface JsonLoad {
    class Fields(val values: Map<String, Any>) : JsonLoad
    class HttpError(val code: Int) : JsonLoad
    enum class Failure : JsonLoad { URL, NETWORK, TIMEOUT, TOO_LARGE, FORMAT, EMPTY }
}

/** One anonymous GET. No toy-controlled headers. */
internal class ToyJsonClient(private val calls: Call.Factory = client) {
    suspend fun fetch(url: String, paths: Set<String>): Map<String, Any> {
        if (paths.isEmpty() || !paths.all(ToySources::validPath)) return emptyMap()
        return (load(url, paths) as? JsonLoad.Fields)?.values.orEmpty()
    }

    /** Only the editor's explicit load action requests discovery instead of declared paths. */
    suspend fun browse(url: String): JsonLoad = load(url, paths = null)

    private suspend fun load(url: String, paths: Set<String>?): JsonLoad {
        if (!ToySources.validUrl(url)) return JsonLoad.Failure.URL
        val target = url.toHttpUrlOrNull() ?: return JsonLoad.Failure.URL
        // OkHttp bypasses Dns for address literals, including abbreviated numeric IPv4 forms.
        if (!target.isHttps || target.port != 443 || target.username.isNotEmpty() || target.password.isNotEmpty() ||
            ':' in target.host || target.host.all { it in '0'..'9' || it == '.' }) return JsonLoad.Failure.URL
        val request = Request.Builder().url(target).header("Accept", "application/json").get().build()

        // Bound time in the dispatcher queue and a blocked system resolver as well as socket I/O.
        return withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine<JsonLoad> { result ->
                val call = calls.newCall(request)
                result.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) = result.resume(e.failure())

                    override fun onResponse(call: Call, response: Response) {
                        val values = try {
                            response.use {
                                if (!result.isActive) return
                                if (it.isSuccessful) it.values(paths) else JsonLoad.HttpError(it.code)
                            }
                        } catch (e: IOException) {
                            e.failure()
                        } catch (_: IllegalArgumentException) {
                            JsonLoad.Failure.FORMAT
                        }
                        result.resume(values)
                    }
                })
            }
        } ?: JsonLoad.Failure.TIMEOUT
    }

    private class HttpException(val code: Int) : IOException("HTTP $code")

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val MAX_BYTES = 64 * 1024L
        const val MAX_DEPTH = 32
        const val MAX_STRING = 128

        private fun IOException.failure(): JsonLoad = when (this) {
            is HttpException -> JsonLoad.HttpError(code)
            is InterruptedIOException -> JsonLoad.Failure.TIMEOUT
            is CharacterCodingException -> JsonLoad.Failure.FORMAT
            else -> JsonLoad.Failure.NETWORK
        }

        val client by lazy {
            OkHttpClient.Builder()
                .dns(PublicDns())
                .proxy(Proxy.NO_PROXY)
                .proxyAuthenticator(Authenticator.NONE)
                .authenticator(Authenticator.NONE)
                .cookieJar(CookieJar.NO_COOKIES)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .callTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    try {
                        chain.proceed(chain.request())
                    } catch (e: SecurityException) {
                        throw IOException("Network access denied", e)
                    } catch (e: IllegalArgumentException) {
                        throw IOException("Invalid network parameters", e)
                    }
                }
                .addNetworkInterceptor { chain ->
                    // Even with connection retries off, a 503 with Retry-After: 0 can trigger a second GET.
                    val response = chain.proceed(chain.request())
                    if (!response.isSuccessful) {
                        response.close()
                        throw HttpException(response.code)
                    }
                    response
                }
                .build()
        }

        private fun Response.values(paths: Set<String>?): JsonLoad {
            // BridgeInterceptor has already unwrapped gzip. Never trust a declared Content-Length.
            val source = body.source()
            if (source.request(MAX_BYTES + 1)) return JsonLoad.Failure.TOO_LARGE
            val text = source.buffer.readByteArray().decodeToString(throwOnInvalidSequence = true)
            if (text.isEmpty()) return JsonLoad.Failure.EMPTY
            if (!safeTokens(text)) return JsonLoad.Failure.FORMAT
            val root = Json.parseToJsonElement(text)
            return JsonLoad.Fields(buildMap {
                if (paths == null) collectFields(root, "")
                else for (path in paths) root.scalar(path)?.let { put(path, it) }
            })
        }

        private fun MutableMap<String, Any>.collectFields(node: JsonElement, path: String) {
            if (path.isNotEmpty() && !ToySources.validPath(path)) return
            if (node is JsonPrimitive) {
                if (path.isNotEmpty()) node.scalar()?.let { put(path, it) }
                return
            }
            val prefix = if (path.isEmpty()) "" else "$path."
            if (node is JsonObject) {
                for ((key, child) in node) {
                    // A dotted key is not a nested path. Never offer a different field by mistake.
                    if (key.isNotEmpty() && '.' !in key) collectFields(child, prefix + key)
                }
            } else if (node is JsonArray) {
                node.forEachIndexed { index, child -> collectFields(child, prefix + index) }
            }
        }

        private fun JsonElement.scalar(path: String): Any? {
            var value = this
            for (key in path.split('.')) {
                value = when (value) {
                    is JsonObject -> value[key]
                    is JsonArray -> value.getOrNull(key.toIntOrNull() ?: return null)
                    else -> null
                } ?: return null
            }
            return (value as? JsonPrimitive)?.scalar()
        }

        private fun JsonPrimitive.scalar(): Any? {
            if (this is JsonNull) return null
            if (isString) return content.takeIf { it.length <= MAX_STRING }
            return when (val token = content) {
                "true" -> true
                "false" -> false
                else -> token.toLongOrNull() ?: token.toDoubleOrNull()?.takeIf { it.isFinite() }
            }
        }

        // JsonElement accepts arbitrary bare tokens and recursively descends arrays. Check these
        // before parsing, leaving structure, separators and escape decoding to kotlinx.serialization.
        val literal: Pattern = Pattern.compile(
            """(?:true|false|null|-?(?:0|[1-9][0-9]*+)(?:\.[0-9]++)?(?:[eE][+-]?[0-9]++)?)(?=[ \t\r\n,}\]]|$)""",
        )

        private fun safeTokens(text: String): Boolean {
            val matcher = literal.matcher(text)
            var depth = 0
            var quoted = false
            var i = 0
            while (i < text.length) {
                val c = text[i++]
                if (quoted) {
                    when {
                        c == '\\' -> i++
                        c == '"' -> quoted = false
                        c < ' ' -> return false
                    }
                } else when (c) {
                    '"' -> quoted = true
                    '{', '[' -> if (++depth > MAX_DEPTH) return false
                    '}', ']' -> if (--depth < 0) return false
                    ' ', '\t', '\r', '\n', ',', ':' -> Unit
                    else -> {
                        if (!matcher.region(i - 1, text.length).lookingAt()) return false
                        i = matcher.end()
                    }
                }
            }
            return !quoted && depth == 0
        }
    }
}

/** Validate the very addresses OkHttp uses for its sockets; never resolve twice. */
internal class PublicDns(private val resolver: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = resolver.lookup(hostname)
        if (addresses.isEmpty() || addresses.any { !it.isPublic() }) throw UnknownHostException(hostname)
        return addresses
    }

    private fun InetAddress.isPublic(): Boolean {
        val bytes = address
        val a = bytes[0].toInt() and 255
        val b = bytes[1].toInt() and 255
        val c = bytes[2].toInt() and 255
        if (bytes.size == 16) {
            // Global unicast only. Exclude IETF assignments (including Teredo), 6to4 and documentation.
            val subnet = (c shl 8) or (bytes[3].toInt() and 255)
            return when (val prefix = (a shl 8) or b) {
                0x2001 -> subnet >= 0x0200 && subnet != 0x0db8
                0x2002 -> false
                0x3fff -> subnet >= 0x1000
                else -> prefix in 0x2000..0x3fff
            }
        }
        // Includes shared carrier space, benchmarking and documentation, not just RFC 1918.
        return when (a) {
            0, 10, 127, in 224..255 -> false
            100 -> b !in 64..127
            169 -> b != 254
            172 -> b !in 16..31
            192 -> b != 168 && !(b == 0 && (c == 0 || c == 2)) && !(b == 88 && c == 99)
            198 -> b !in 18..19 && !(b == 51 && c == 100)
            203 -> !(b == 0 && c == 113)
            else -> true
        }
    }
}
