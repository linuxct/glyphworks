package space.linuxct.glyphworks.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignKind
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.toyengine.ToyImport
import java.io.File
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

    @Test fun shareConvertedDesignsAgainstRunningService() {
        val endpoint = System.getenv("GLYPHWORKS_TEST_GALLERY_URL")
        assumeTrue("Set GLYPHWORKS_TEST_GALLERY_URL to run the service integration", !endpoint.isNullOrBlank())
        val phone = Phone(config, loopbackTransport(requireNotNull(endpoint)))
        phone.signIn()
        val code = RecoveryCode.generate()
        val owner = phone.gallery.registerOwner(code).success()
        phone.owners.save(OwnerRecord(code, owner))
        val username = phone.gallery.setUsername("artist_${owner.take(8)}").success()
        val timestamp = "2026-03-01T10:00:00Z"
        val frames = listOf(DesignFrame(120, "112".padEnd(169, '0')), DesignFrame(240, "0".repeat(168) + "2"))
        val animation = Design(
            id = "rain", name = "Rain", author = username, kind = DesignKind.DYNAMIC,
            createdAt = timestamp, modifiedAt = timestamp,
            variants = mapOf("bellsprout" to DesignVariant(frames)),
        )
        fun upload(d: Design): Outcome<GalleryToy> {
            val saved = (DesignCodec.decode(DesignCodec.encode(d)) as DesignCodec.Result.Ok).design
            val toy = (ToyImport.fromDesign(saved) as ToyImport.Result.Ok).toy
            return phone.gallery.upload(saved.name, toy, saved.id, CommunityKind.ANIMATION)
        }
        val ordinary = upload(animation).success()
        assertEquals(username, ordinary.author)
        assertEquals(ModerationStatus.PENDING, ordinary.moderationStatus)
        val shipped = (DesignCodec.decode(File("../docs/designs/dark-knight.json").readText()) as DesignCodec.Result.Ok).design
        val still = upload(shipped.copy(modifiedAt = "1969-12-31T23:59:59Z")).success()
        val title = "a".repeat(47) + "\uD83C\uDF27"
        assertEquals(Failure.ALREADY_SHARED, (upload(animation.copy(name = title + "rain")) as Outcome.Failed).kind)
        val named = upload(animation.copy(id = "another-design", name = title + "rain")).success()
        assertEquals(title, named.title)
        assertEquals(setOf(ordinary, still, named), phone.gallery.mine().success().toSet())
    }

    @Test fun shareAndRecoverAgainstRunningService() {
        val endpoint = System.getenv("GLYPHWORKS_TEST_GALLERY_URL")
        assumeTrue("Set GLYPHWORKS_TEST_GALLERY_URL to run the service integration", !endpoint.isNullOrBlank())
        val transport = loopbackTransport(requireNotNull(endpoint))
        val first = Phone(config, transport)
        val second = Phone(config, transport)
        fun get(path: String, token: String? = null): HttpResponse = transport.execute(HttpRequest(
            "GET", config.baseUrl + "/v1/$path", if (token == null) emptyMap() else mapOf("Authorization" to "Bearer $token"),
        ))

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
        val submitted = first.gallery.upload(title, SAMPLE_TOY, LOCAL_ID).success()
        assertEquals(ModerationStatus.PENDING, submitted.moderationStatus)
        val listing = first.gallery.mine().success().single()
        assertEquals(submitted, listing)
        assertEquals(title, listing.title)
        assertEquals(username, listing.author)
        assertEquals(ownerId, listing.userId)
        val privateRow = Json.parseToJsonElement(get("toys/mine", renewed.accessToken).body).jsonArray.single().jsonObject
        assertFalse("mine is metadata only", "toy" in privateRow || "code" in privateRow || "framedata" in privateRow)

        fun assertNotPublic() {
            // Use raw responses: client-side status filtering must not mask a backend disclosure.
            val search = get("toys?q=$unique")
            assertEquals(200, search.code)
            assertFalse(Json.parseToJsonElement(search.body).jsonArray.any { it.jsonObject.getValue("id").jsonPrimitive.content == listing.id })
            for (token in listOf(null, renewed.accessToken)) {
                val file = get("toys/${listing.id}", token)
                assertEquals(404, file.code)
                assertEquals("not_found", Json.parseToJsonElement(file.body).jsonObject.getValue("code").jsonPrimitive.content)
            }
        }
        assertNotPublic()
        val otherSession = second.signIn()
        assertNotEquals(session.userId, otherSession.userId)
        val others = get("toys/mine", otherSession.accessToken)
        assertEquals(200, others.code)
        assertTrue(Json.parseToJsonElement(others.body).jsonArray.isEmpty())
        assertEquals(Failure.NOT_FOUND, (second.gallery.report(listing.id, "broken") as Outcome.Failed).kind)

        assertEquals(ownerId, second.gallery.claimOwner(code).success())
        second.owners.save(OwnerRecord(code, ownerId))
        assertEquals(username, second.gallery.myUsername().success())
        assertEquals(listing, second.gallery.mine().success().single())
        assertTrue(first.gallery.mine().success().isEmpty())

        val replacement = SAMPLE_TOY.copy(author = "A different artist", modified = SAMPLE_TOY.modified + 1)
        val newTitle = "Sun $unique"
        assertEquals(Failure.ALREADY_SHARED, (second.gallery.upload(newTitle, replacement, LOCAL_ID) as Outcome.Failed).kind)
        val updated = second.gallery.update(listing, newTitle, replacement, LOCAL_ID).success()
        assertEquals(listing.id, updated.id)
        assertEquals(newTitle, updated.title)
        assertEquals(ModerationStatus.PENDING, updated.moderationStatus)
        assertNotPublic()

        // The first phone still has its original credentials and cached ownership. The service
        // must reject its attempted write, without altering the replacement or the listing.
        val denied = first.gallery.update(updated, title, SAMPLE_TOY, LOCAL_ID) as Outcome.Failed
        assertTrue("Unexpected refusal: ${denied.kind}", denied.kind in setOf(Failure.NOT_OWNER, Failure.SIGN_IN_REQUIRED))
        assertEquals(updated, second.gallery.mine().success().single())
        second.gallery.delete(updated).success()
        assertTrue(second.gallery.mine().success().isEmpty())
        assertNotPublic()
        val resubmitted = second.gallery.upload(newTitle, replacement, LOCAL_ID).success()
        assertNotEquals(listing.id, resubmitted.id)
        assertEquals(ModerationStatus.PENDING, resubmitted.moderationStatus)
        assertEquals(listOf(resubmitted), second.gallery.mine(LOCAL_ID, CommunityKind.TOY).success())
    }
}
