package space.linuxct.glyphworks.community

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI

/** Opt in with GLYPHWORKS_TEST_GALLERY_URL pointing to a disposable, Turnstile-free local service. */
class GalleryServiceIntegrationTest {
    private val config = CommunityConfig("https://gallery.example")

    /** Keep the production HTTPS policy intact. Only the test can substitute a loopback origin. */
    private fun loopbackTransport(endpoint: String): HttpTransport {
        val origin = URI(endpoint)
        require(origin.scheme == "http" && origin.host in setOf("127.0.0.1", "[::1]"))
        require(origin.rawUserInfo == null && origin.rawQuery == null && origin.rawFragment == null)
        require(origin.rawPath.isEmpty() || origin.rawPath == "/")
        return HttpTransport { req ->
            require(req.url.startsWith("${config.baseUrl}/v1/"))
            val url = URI(endpoint.trimEnd('/') + req.url.removePrefix(config.baseUrl)).toURL()
            val conn = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
            try {
                conn.requestMethod = req.method
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 5_000
                conn.readTimeout = 5_000
                for ((name, value) in req.headers) conn.setRequestProperty(name, value)
                req.body?.let {
                    conn.doOutput = true
                    conn.outputStream.use { stream -> stream.write(it.toByteArray(Charsets.UTF_8)) }
                }
                val status = conn.responseCode
                val stream = if (status >= 400) conn.errorStream else conn.inputStream
                HttpResponse(status, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
            } finally {
                conn.disconnect()
            }
        }
    }

    private class Phone(config: CommunityConfig, transport: HttpTransport) {
        val sessions = MemorySessionStore()
        val owners = MemoryOwnerStore()
        val auth = CommunityAuth(config, transport, sessions)
        val gallery = testGalleryClient(config, transport, auth, owners)

        fun signIn(): CommunitySession = when (val result = auth.signInAnonymously(null)) {
            is SignIn.Done -> result.session
            is SignIn.Failed -> throw AssertionError(result.message)
        }
    }

    private fun <T> Outcome<T>.success(): T = when (this) {
        is Outcome.Ok -> value
        is Outcome.Failed -> throw AssertionError("Expected success: $kind $detail")
    }

    @Test fun shareAndRecoverAgainstRunningService() {
        val endpoint = System.getenv("GLYPHWORKS_TEST_GALLERY_URL")
        assumeTrue("Set GLYPHWORKS_TEST_GALLERY_URL to run the service integration", !endpoint.isNullOrBlank())
        val transport = loopbackTransport(requireNotNull(endpoint))
        val first = Phone(config, transport)
        val second = Phone(config, transport)
        val browser = Phone(config, transport).gallery

        val session = first.signIn()
        first.sessions.save(session.copy(expiresAtMs = 0))
        val renewed = requireNotNull(first.auth.session())
        assertEquals(session.userId, renewed.userId)
        assertNotEquals(session.refreshToken, renewed.refreshToken)
        val code = RecoveryCode.generate()
        val ownerId = first.gallery.registerOwner(code).success()
        first.owners.save(OwnerRecord(code, ownerId))
        assertEquals(ownerId, first.gallery.myOwner().success())
        val unique = ownerId.take(8)
        val username = "artist_$unique"
        assertEquals(username, first.gallery.setUsername(username).success())
        val title = "Rain $unique"
        val published = first.gallery.upload(title, SAMPLE_TOY).success()
        fun browse(client: ToyGalleryClient) = client.list(unique, 0).success().toys
        val listing = browse(browser).single { it.id == published.id }
        assertEquals(title, listing.title)
        assertEquals(username, listing.author)
        assertEquals(ownerId, listing.userId)
        assertEquals(SAMPLE_TOY, browser.fetchToy(listing).success())

        val replacement = SAMPLE_TOY.copy(author = "A different artist", modified = SAMPLE_TOY.modified + 1)
        val newTitle = "Sun $unique"
        val updated = first.gallery.update(listing, newTitle, replacement).success()
        assertEquals(listing.id, updated.id)
        assertEquals(newTitle, browse(browser).single { it.id == updated.id }.title)
        assertEquals(replacement, browser.fetchToy(updated).success())

        assertNotEquals(session.userId, second.signIn().userId)
        second.gallery.report(updated.id, "broken").success()
        assertEquals(Failure.ALREADY_REPORTED, (second.gallery.report(updated.id, "broken") as Outcome.Failed).kind)
        assertEquals(ownerId, second.gallery.claimOwner(code).success())
        second.owners.save(OwnerRecord(code, ownerId))
        assertEquals(username, second.gallery.myUsername().success())
        assertEquals(updated.id, second.gallery.mine().success().single().id)

        // The first phone still has its original credentials and cached ownership. The service
        // must reject its attempted write, without altering the replacement or the listing.
        val denied = first.gallery.update(updated, title, SAMPLE_TOY) as Outcome.Failed
        assertTrue("Unexpected refusal: ${denied.kind}", denied.kind in setOf(Failure.NOT_OWNER, Failure.SIGN_IN_REQUIRED))
        assertEquals(replacement, browser.fetchToy(updated).success())
        second.gallery.delete(updated).success()
        val reopened = Phone(config, transport).gallery
        assertFalse(browse(reopened).any { it.id == updated.id })
        assertEquals(Failure.NOT_FOUND, (reopened.fetchToy(updated) as Outcome.Failed).kind)
    }
}
