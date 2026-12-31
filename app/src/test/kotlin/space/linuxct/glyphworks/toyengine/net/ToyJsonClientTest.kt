package space.linuxct.glyphworks.toyengine.net

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.GzipSink
import okio.GzipSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.toyengine.ToySources.RATE_URL
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ToyJsonClientTest {
    // Use real requests and cancellation, but never hand a call to a dispatcher or open a socket.
    private val http = OkHttpClient()

    private fun scripted(reply: (Call, Callback) -> Unit) = ToyJsonClient { request ->
        object : Call by http.newCall(request) {
            override fun enqueue(responseCallback: Callback) = reply(this, responseCallback)
        }
    }

    private fun responding(body: ResponseBody, status: Int = 200) = scripted { call, callback ->
        val response = Response.Builder().request(call.request()).protocol(Protocol.HTTP_1_1)
            .code(status).message("Test").body(body).build()
        callback.onResponse(call, response)
    }

    @Test fun `browsing returns only paths that round trip through runtime reads`() = runTest {
        val json = """[{"rows":[{"n":-1,"ok":true,"text":"007"},false],"value-in_c":0.5},["",null],{"0":"true"}]"""
        val fields = (responding(json.toResponseBody()).browse(RATE_URL) as JsonLoad.Fields).values
        assertEquals(
            mapOf(
                "0.rows.0.n" to -1L, "0.rows.0.ok" to true, "0.rows.0.text" to "007", "0.rows.1" to false,
                "0.value-in_c" to 0.5, "1.0" to "", "2.0" to "true",
            ),
            fields,
        )
        assertEquals(fields, responding(json.toResponseBody()).fetch(RATE_URL, fields.keys))
    }

    @Test fun `browsing skips ambiguous keys and unsupported subtrees without losing siblings`() = runTest {
        val tooDeep = "[".repeat(12) + "0" + "]".repeat(12)
        val json = """{
            "a":{"b":1},"a.b":2,"":{"lost":3},"bad key":[4],"${"b".repeat(129)}":5,
            "nested":$tooDeep,"large":"${"s".repeat(129)}","null":null,"infinite":1e9999,"list":[]
        }"""
        val fields = responding(json.toResponseBody()).browse(RATE_URL) as JsonLoad.Fields
        assertEquals(mapOf("a.b" to 1L), fields.values)
        for (unsupported in listOf("{}", "[null]", "42", "true", "\"text\"")) {
            val result = responding(unsupported.toResponseBody()).browse(RATE_URL) as JsonLoad.Fields
            assertTrue(result.values.isEmpty())
        }
    }

    @Test fun `browsing distinguishes empty malformed oversized and unreachable responses`() = runTest {
        assertEquals(JsonLoad.Failure.EMPTY, responding("".toResponseBody(), 204).browse(RATE_URL))
        for (body in listOf("""{"x":1,"bad":NaN}""", "[1,]", "<html>")) {
            assertEquals(JsonLoad.Failure.FORMAT, responding(body.toResponseBody()).browse(RATE_URL))
        }
        assertEquals(JsonLoad.Failure.FORMAT, responding(byteArrayOf(-1).toResponseBody()).browse(RATE_URL))
        assertEquals(JsonLoad.Failure.TOO_LARGE, responding("[]".padEnd(65_537).toResponseBody()).browse(RATE_URL))
        val offline = scripted { call, callback -> callback.onFailure(call, UnknownHostException()) }
        assertEquals(JsonLoad.Failure.NETWORK, offline.browse(RATE_URL))
        val stalled = scripted { call, callback -> callback.onFailure(call, SocketTimeoutException()) }
        assertEquals(JsonLoad.Failure.TIMEOUT, stalled.browse(RATE_URL))
        for (code in listOf(302, 401, 503)) {
            val result = responding("""{"x":1}""".toResponseBody(), code).browse(RATE_URL)
            assertEquals(code, (result as JsonLoad.HttpError).code)
        }
    }

    @Test fun `cancelling a browse propagates cancellation and its own deadline reports timeout`() = runTest {
        lateinit var pending: Call
        val client = scripted { call, _ -> pending = call }
        val task = launch(start = CoroutineStart.UNDISPATCHED) {
            client.browse(RATE_URL)
            throw AssertionError("A cancelled browse returned a result")
        }
        task.cancelAndJoin()
        assertTrue(pending.isCanceled())
        assertEquals(JsonLoad.Failure.TIMEOUT, client.browse(RATE_URL))
        assertTrue(pending.isCanceled())
    }

    @Test fun `only declared scalar values survive without converting quoted numbers or booleans`() = runTest {
        val json = """{"rates":{"EUR":0.948},"rows":[{"n":-9223372036854775808,"ok":false},"true","007"],"extra":42}"""
        val paths = setOf("rates.EUR", "rows.0.n", "rows.0.ok", "rows.1", "rows.2", "rows.3", "rows.1.n", "rates")
        assertEquals(
            mapOf("rates.EUR" to 0.948, "rows.0.n" to Long.MIN_VALUE, "rows.0.ok" to false, "rows.1" to "true", "rows.2" to "007"),
            responding(json.toResponseBody()).fetch(RATE_URL, paths),
        )
    }

    @Test fun `absent null structured oversized and nonfinite fields are unavailable individually`() = runTest {
        val json = """{"n":null,"a":[],"big":"${"x".repeat(129)}","infinite":1e9999,"ok":1e-2}"""
        val paths = setOf("n", "a", "big", "infinite", "missing", "ok")
        assertEquals(mapOf("ok" to 0.01), responding(json.toResponseBody()).fetch(RATE_URL, paths))
    }

    @Test fun `malformed and excessively nested documents cannot return even a valid prefix`() = runTest {
        val nested = "[".repeat(4000) + "0" + "]".repeat(4000)
        for (bad in listOf(nested, "invalid", "NaN", "01", "truefalse", "1.", "\"raw\nline\"", "[1,]", "{")) {
            val body = """{"x":1,"bad":$bad}""".toResponseBody()
            assertTrue(responding(body).fetch(RATE_URL, setOf("x")).isEmpty())
        }
        val invalidUtf8 = "{\"x\":1,\"bad\":\"".toByteArray() + 0xff.toByte() + "\"}".toByteArray()
        assertTrue(responding(invalidUtf8.toResponseBody()).fetch(RATE_URL, setOf("x")).isEmpty())
        val quoted = """{"x":1,"text":"\"${"[".repeat(80)}\\"}"""
        assertEquals(mapOf("x" to 1L), responding(quoted.toResponseBody()).fetch(RATE_URL, setOf("x")))
    }

    @Test fun `limit applies to decoded bytes even for gzip with unknown length`() = runTest {
        fun compressed(size: Int): ToyJsonClient {
            val compressed = Buffer()
            GzipSink(compressed).buffer().use { it.writeUtf8("""{"x":1}""".padEnd(size)) }
            // Supply the decompressed source just as OkHttp's transparent gzip interceptor does.
            return responding(GzipSource(compressed).buffer().asResponseBody())
        }
        assertEquals(mapOf("x" to 1L), compressed(65_536).fetch(RATE_URL, setOf("x")))
        assertTrue(compressed(65_537).fetch(RATE_URL, setOf("x")).isEmpty())
    }

    @Test fun `unsafe urls and invalid paths cause no requests`() = runTest {
        val client = ToyJsonClient { throw AssertionError("Unexpected request") }
        for (url in listOf(
            "http://example.org", "https://example.org:8443", "https://user:pass@example.org",
            "https://127.0.0.1", "https://127.1", "https://2130706433", "https://[::1]",
        )) {
            assertTrue(client.fetch(url, setOf("x")).isEmpty())
            assertEquals(JsonLoad.Failure.URL, client.browse(url))
        }
        for (paths in listOf(emptySet(), setOf("x..y"), setOf("x.".repeat(100) + "y"))) {
            assertTrue(client.fetch(RATE_URL, paths).isEmpty())
        }
    }

    @Test fun `http errors redirects disconnects and offline failures return no values`() = runTest {
        for (status in listOf(302, 401, 503)) {
            val client = responding("""{"x":1}""".toResponseBody(), status)
            assertTrue(client.fetch(RATE_URL, setOf("x")).isEmpty())
        }
        val truncated = GzipSource(Buffer().writeUtf8("short")).buffer().asResponseBody()
        assertTrue(responding(truncated).fetch(RATE_URL, setOf("x")).isEmpty())
        val offline = scripted { call, callback -> callback.onFailure(call, UnknownHostException()) }
        assertTrue(offline.fetch(RATE_URL, setOf("x")).isEmpty())
    }

    @Test fun `deadline and session cancellation each cancel the pending call`() = runTest {
        lateinit var pending: Call
        val client = scripted { call, _ -> pending = call }
        val task = launch(start = CoroutineStart.UNDISPATCHED) { client.fetch(RATE_URL, setOf("x")) }
        task.cancelAndJoin()
        assertTrue(pending.isCanceled())
        assertTrue(client.fetch(RATE_URL, setOf("x")).isEmpty()) // virtual time
        assertTrue(pending.isCanceled())
    }

    @Test fun `only globally routable DNS answers may reach the socket`() {
        for (ip in listOf(
            "0.1.2.3", "10.1.2.3", "100.64.0.1", "100.127.255.255", "127.0.0.2", "169.254.169.254",
            "172.16.0.1", "172.31.0.1", "192.0.0.1", "192.0.2.1", "192.88.99.1", "192.168.1.1",
            "198.18.0.1", "198.19.0.1", "198.51.100.1", "203.0.113.1", "224.0.0.1", "255.255.255.255",
            "::", "::1", "::ffff:127.0.0.1", "64:ff9b::a00:1", "fc00::1", "fd00::1", "fe80::1", "ff02::1",
            "2001::1", "2001:2::1", "2001:db8::1", "2002:7f00:1::1", "3fff:123::1",
        )) {
            val answer = InetAddress.getByName(ip) // numeric literals only
            val dns = PublicDns(Dns { listOf(answer) })
            assertThrows(ip, UnknownHostException::class.java) { dns.lookup("example.org") }
        }
    }

    @Test fun `each route lookup checks the full answer including later mixed answers`() {
        val public = listOf(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("2606:4700:4700::1111"))
        var answer = public
        val dns = PublicDns(Dns { answer })
        assertEquals(public, dns.lookup("example.org"))
        answer = public + InetAddress.getByName("127.0.0.1")
        assertThrows(UnknownHostException::class.java) { dns.lookup("example.org") }
    }
}
