package space.linuxct.glyphworks.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.*

class ToyGalleryClientTest {
    private val http = FakeHttp()
    private val store = MemorySessionStore()
    private val auth = CommunityAuth(CONFIG, http, store) { 1_000L }
    private val client = testGalleryClient(CONFIG, http, auth)
    private fun signIn() = signedIn(store)
    private fun failed(o: Outcome<*>) = (o as Outcome.Failed).kind
    private fun page(o: Outcome<GalleryPage>) = (o as Outcome.Ok).value
    private val A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
    private fun item(id: String = A, user: String = OTHER) = GalleryToy(id, user, "Dino", "me", "")

    private fun assertSamePublication(first: HttpRequest, retry: HttpRequest) {
        assertEquals("POST", retry.method)
        assertEquals(first.url, retry.url)
        assertEquals(first.headers, retry.headers)
        assertEquals(first.body, retry.body)
    }

    @Test fun pagesAreCountedInServerRowsSoABadRowNeverDuplicatesTheNextPage() {
        val rows = (0..20).map { i -> if (i == 3) """{"id":"${idOf(i)}","title":"broken"}""" else rowJson(id = idOf(i), title = "t$i") }
        http.on("/v1/toys?", 200, rows.joinToString(",", "[", "]"))
        val p = page(client.list(null, 0, limit = 20))
        assertTrue(p.hasMore); assertEquals(19, p.toys.size); assertEquals(1, p.skipped)
        assertFalse("the look-ahead row belongs to the next page", p.toys.any { it.id == idOf(20) })
        assertEquals((0..19).filter { it != 3 }.map { idOf(it) }, p.toys.map { it.id })
    }

    @Test fun lastPageHasNoMore() {
        http.on("/v1/toys?", 200, (0 until 20).joinToString(",", "[", "]") { rowJson(id = idOf(it)) })
        assertFalse(page(client.list(null, 0)).hasMore)
    }

    @Test fun noListingTheServerSendsIsTrusted() {
        val bad = listOf(
            rowJson(id = "../../etc", title = "bad id"),
            rowJson(id = idOf(6), user = "nope"),
            rowJson(author = "pretend publisher\n"),
            rowJson(id = idOf(7), title = ""),
            rowJson(id = idOf(8), title = "t".repeat(49)),
            """{"id":5,"user_id":"x","title":1}""", "null", "42", "\"str\"", "[]",
        )
        http.on("/v1/toys?", 200, (bad + rowJson(id = idOf(9), title = "good")).joinToString(",", "[", "]"))
        val p = page(client.list(null, 0))
        assertEquals(listOf("good"), p.toys.map { it.title }); assertEquals(bad.size, p.skipped)
    }

    @Test fun unreadableRepliesAreAServerProblemNotACrash() {
        for (body in listOf("", "<html>", "{}", "null", "\"x\"")) {
            val h = FakeHttp().also { it.on("/v1/toys?", 200, body) }
            val c = testGalleryClient(CONFIG, h, CommunityAuth(CONFIG, h, MemorySessionStore()))
            assertEquals(body, Failure.SERVER, failed(c.list(null, 0)))
        }
    }

    @Test fun badNamesNeverLeaveThePhone() {
        signedIn(store)
        for (bad in listOf("", "ab", "x".repeat(21), "has space", "emoji\uD83D\uDE00", "a/b", "GlyphWorks", "glyph_works1", "Admin", "official_me", "<script>")) {
            assertEquals(bad, Failure.REJECTED, failed(client.setUsername(bad)))
        }
        assertTrue(http.requests.isEmpty())
        for (good in listOf("abc", "Hari_7", "a.b-c", "x".repeat(20), "MoonLight")) assertNull(good, ToyGalleryClient.usernameProblem(good))
    }

    @Test fun aFileThatIsNotAValidToyIsRefused() {
        for (body in listOf("not json", """{"v":2}""", """{"v":1,"code":"def foo(): pass"}""", """{"v":1,"framedata":{"a":{"pixels":[999]}}}""",
            ToyJson.encode(SAMPLE_TOY).dropLast(1) + ",\"code\":\"" + "x".repeat(6000) + "\"}", "")) {
            val h = FakeHttp().also { it.on("/v1/toys/", 200, body) }
            assertEquals(body.take(30), Failure.REJECTED, failed(testGalleryClient(CONFIG, h, auth).fetchToy(item())))
        }
    }

    @Test fun uploadChecksLocallyBeforeAskingTheServer() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.upload("x", SAMPLE_TOY, LOCAL_ID)))
        signIn()
        assertEquals(Failure.REJECTED, failed(client.upload("   ", SAMPLE_TOY, LOCAL_ID)))
        assertEquals(Failure.REJECTED, failed(client.upload("big", SAMPLE_TOY.copy(code = "def on_start():\n s=\"" + "x".repeat(6000) + "\""), LOCAL_ID)))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun networkFailuresAreReportedAsSuch() {
        http.offline = true
        assertEquals(Failure.NETWORK, failed(client.list(null, 0)))
        assertEquals(Failure.NETWORK, failed(client.fetchToy(item())))
        signIn(); assertEquals(Failure.NETWORK, failed(client.report(uuid(1), "broken")))
    }

    @Test fun anUnconfiguredGalleryNeverTouchesTheNetwork() {
        val none = CommunityConfig("")
        val c = testGalleryClient(none, http, CommunityAuth(none, http, MemorySessionStore()))
        assertEquals(Failure.NOT_CONFIGURED, failed(c.list(null, 0))); assertEquals(Failure.NOT_CONFIGURED, failed(c.fetchToy(item())))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun publicBrowsingUsesLiteralSearchAndKindWithoutSendingCredentials() {
        signIn()
        http.on("/v1/toys?", 200, "[${rowJson(kind = "animation")},${rowJson(kind = null)},${rowJson(kind = "unknown")}]")
        val page = page(client.list(" 50%_ &+ ", 40, kind = CommunityKind.ANIMATION))
        assertEquals(CommunityKind.ANIMATION, page.toys.single().kind); assertEquals(2, page.skipped)
        val req = http.requests.single()
        assertEquals("${CONFIG.baseUrl}/v1/toys?limit=21&offset=40&q=50%25_+%26%2B&kind=animation", req.url)
        assertFalse(req.headers.containsKey("Authorization"))
    }

    @Test fun fileReadsArePublicAndOnlyValidatedIdsEnterTheUrl() {
        http.on(fileFor(A), 200, ToyJson.encode(SAMPLE_TOY))
        assertEquals(SAMPLE_TOY, (client.fetchToy(item()) as Outcome.Ok).value)
        assertEquals(CONFIG.baseUrl + fileFor(A), http.requests.single().url)
        assertEquals(Failure.NOT_FOUND, failed(client.fetchToy(item("../profile"))))
        assertEquals(1, http.requests.size)
        http.on(fileFor(A), 404, """{"code":"not_found"}""")
        assertEquals(Failure.NOT_FOUND, failed(client.fetchToy(item())))
    }

    @Test fun atomicCreationSendsTheDocumentNotAPublisherAndKeepsTheRegisteredByline() {
        signIn(); http.allowUpload(author = "Bluebird")
        val uploaded = (client.upload("  Rain ", SAMPLE_TOY, LOCAL_ID, CommunityKind.ANIMATION) as Outcome.Ok).value
        val r = http.requests.single()
        assertEquals("Bearer jwt", r.headers["Authorization"])
        val b = r.jsonBody()
        assertEquals(setOf("id", "kind", "toy", "title", "source_id"), b.keys)
        assertEquals(LOCAL_ID, uploaded.sourceId)
        assertEquals(Json.parseToJsonElement(ToyJson.encode(SAMPLE_TOY)), b["toy"])
        assertEquals(b.getValue("id").jsonPrimitive.content, uploaded.id)
        assertEquals("Rain", uploaded.title); assertEquals(CommunityKind.ANIMATION, uploaded.kind)
        assertEquals("Bluebird", uploaded.author); assertEquals(ModerationStatus.PENDING, uploaded.moderationStatus); assertNull(uploaded.toy)
    }

    @Test fun lostCreationReplyIsReconciledByReplayingOnlyTheSameOwnerAndDocument() {
        signIn()
        http.on({ it.url.endsWith("/v1/toys") }) { req ->
            if (http.requests.size == 1) throw java.io.IOException("committed but response lost")
            assertSamePublication(http.requests.first(), req)
            HttpResponse(200, rowJson(req.jsonBody().getValue("id").jsonPrimitive.content, USER, "Rain", "Bluebird", status = "approved", sourceId = LOCAL_ID))
        }
        val shared = (client.upload("Rain", SAMPLE_TOY, LOCAL_ID) as Outcome.Ok).value
        assertEquals("Bluebird", shared.author); assertEquals(2, http.requests.size)
        assertEquals(ModerationStatus.APPROVED, shared.moderationStatus)
    }

    @Test fun uncertainOrMismatchedRepliesNeverReportPublicationOrDeleteAnything() {
        signIn()
        for (reply in listOf(HttpResponse(503, ""), HttpResponse(201, rowJson(user = OTHER)), HttpResponse(200, "not json"))) {
            http.requests.clear(); http.on({ true }) { reply }
            assertEquals(Failure.SHARE_UNCONFIRMED, failed(client.upload("Rain", SAMPLE_TOY, LOCAL_ID)))
            assertEquals(2, http.requests.size)
            assertSamePublication(http.requests.first(), http.requests.last())
        }
    }

    @Test fun rejectedCreationDoesNotRetryOrAttemptCleanup() {
        signIn()
        for ((code, failure) in mapOf("limit" to Failure.LIMIT_REACHED, "forbidden" to Failure.NOT_OWNER, "unauthorized" to Failure.SIGN_IN_REQUIRED,
            "already_shared" to Failure.ALREADY_SHARED, "conflict" to Failure.REJECTED, "invalid" to Failure.REJECTED)) {
            http.requests.clear(); http.on("/v1/toys", 400, """{"code":"$code"}""")
            assertEquals(code, failure, failed(client.upload("Rain", SAMPLE_TOY, LOCAL_ID))); assertEquals(1, http.requests.size)
        }
    }

    @Test fun updatesAtomicallyReplaceTitleAndDocumentWithoutChangingTheListingIdentity() {
        signIn(); http.on(fileFor(A), 200, rowJson(A, USER, "New", "Bluebird", "animation", status = "pending", sourceId = LOCAL_ID, instanceId = LOCAL_ID))
        val own = item(user = USER).copy(kind = CommunityKind.ANIMATION, instanceId = LOCAL_ID)
        val updated = (client.update(own, " New ", SAMPLE_TOY, LOCAL_ID) as Outcome.Ok).value
        val req = http.requests.single(); assertEquals("PUT", req.method)
        val b = req.jsonBody(); assertEquals(setOf("title", "kind", "toy", "source_id"), b.keys)
        assertEquals(LOCAL_ID, req.headers["X-GlyphWorks-Instance"])
        assertEquals("New", b.getValue("title").jsonPrimitive.content); assertEquals("animation", b.getValue("kind").jsonPrimitive.content)
        assertEquals(Json.parseToJsonElement(ToyJson.encode(SAMPLE_TOY)), b["toy"])
        assertEquals("Bluebird", updated.author); assertEquals(A, updated.id); assertEquals(ModerationStatus.PENDING, updated.moderationStatus)
        http.on(fileFor(A), 200, rowJson(A, OTHER, "New", kind = "animation", status = "pending"))
        assertEquals(Failure.SERVER, failed(client.update(own, "New", SAMPLE_TOY, LOCAL_ID)))
    }

    @Test fun mutationsRejectAnotherOwnerAndInvalidIdsBeforeSending() {
        signIn()
        assertEquals(Failure.NOT_OWNER, failed(client.delete(item())))
        assertEquals(Failure.NOT_OWNER, failed(client.update(item(), "X", SAMPLE_TOY, LOCAL_ID)))
        assertEquals(Failure.NOT_FOUND, failed(client.delete(item("?", USER))))
        assertEquals(Failure.NOT_FOUND, failed(client.update(item("../profile", USER), "X", SAMPLE_TOY, LOCAL_ID)))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun deleteIsConfirmedOnlyByAnAcknowledgedAtomicDelete() {
        signIn(); val own = item(user = USER)
        for ((response, failure) in listOf(HttpResponse(403, """{"code":"forbidden"}""") to Failure.NOT_OWNER,
            HttpResponse(404, "not found") to Failure.NOT_SET_UP, HttpResponse(500, "") to Failure.SERVER, HttpResponse(202, "") to Failure.SERVER)) {
            http.on(fileFor(A), response.code, response.body)
            assertEquals(failure, failed(client.delete(own)))
        }
        http.offline = true; assertEquals(Failure.NETWORK, failed(client.delete(own))); http.offline = false
        http.on(fileFor(A), 204, ""); assertTrue(client.delete(own) is Outcome.Ok)
        assertTrue(http.requests.all { it.method == "DELETE" && it.url == CONFIG.baseUrl + fileFor(A) && it.headers["Authorization"] == "Bearer jwt" })
    }

    @Test fun reportsAddressTheToyAndDistinguishDuplicatesFromMissingToys() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.report(A, "spam"))); signIn()
        assertEquals(Failure.REJECTED, failed(client.report(A, " "))); assertEquals(Failure.NOT_FOUND, failed(client.report("..", "spam")))
        val path = "/v1/toys/$A/reports"
        http.on(path, 204, ""); assertTrue(client.report(A, " spam ") is Outcome.Ok)
        assertEquals("""{"reason":"spam"}""", http.requests.single().body)
        http.on(path, 409, """{"code":"already_reported"}"""); assertEquals(Failure.ALREADY_REPORTED, failed(client.report(A, "spam")))
        http.on(path, 404, """{"code":"not_found"}"""); assertEquals(Failure.NOT_FOUND, failed(client.report(A, "spam")))
    }

    @Test fun onlyAPublicListingCanOmitItsReviewStatus() {
        http.on("/v1/toys?", 200, "[${rowJson(title = "Visible")},${rowJson(status = "hidden")},${rowJson(status = "pending")}]")
        val public = page(client.list(null, 0)).toys.single()
        assertEquals("Visible", public.title)
        assertEquals(ModerationStatus.APPROVED, public.moderationStatus)
        signIn()
        for (status in listOf(null, "unrecognized")) {
            http.on(fileFor(A), 200, rowJson(A, USER, "New", status = status, sourceId = LOCAL_ID))
            assertEquals(Failure.SERVER, failed(client.update(item(user = USER), "New", SAMPLE_TOY, LOCAL_ID)))
            http.on("/v1/toys/mine", 200, "[${rowJson(user = USER, status = status)}]")
            assertEquals(Failure.SERVER, failed(client.mine()))
        }
    }

    @Test fun ownersCanReachSubmissionsBeyondTheFirstPage() {
        signIn()
        val first = (0 until 100).joinToString(",", "[", "]") { rowJson(idOf(it), USER, status = "approved") }
        http.on("offset=0", 200, first)
        http.on("offset=100", 200, "[${rowJson(idOf(100), USER, status = "hidden")}]")
        val rows = (client.mine() as Outcome.Ok).value
        assertEquals(idOf(100), rows.last().id)
        assertEquals(ModerationStatus.HIDDEN, rows.last().moderationStatus)
    }

    @Test fun privateListingsCannotIncludeAnotherOwner() {
        assertTrue((client.mine() as Outcome.Ok).value.isEmpty()); signIn()
        http.on("/v1/toys/mine", 200, "[${rowJson(user = USER, status = "hidden")},${rowJson(user = OTHER, status = "hidden")}]")
        assertEquals(USER, (client.mine() as Outcome.Ok).value.single().userId)
        assertEquals("Bearer jwt", http.requests.single().headers["Authorization"])
    }

    @Test fun profileUsesAnExplicitNullableUsernameAndRejectsUnreadableReplies() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.myUsername())); signIn()
        http.on("/v1/profile", 200, """{"username":null}"""); assertNull((client.myUsername() as Outcome.Ok).value)
        for (bad in listOf("{}", "[]", "not json", """{"username":42}""")) {
            http.on("/v1/profile", 200, bad); assertEquals(Failure.SERVER, failed(client.myUsername()))
        }
        http.on("/v1/profile", 200, """{"username":"Bluebird"}""")
        assertEquals("Bluebird", (client.myUsername() as Outcome.Ok).value)
        assertEquals("Bluebird", (client.setUsername(" Bluebird ") as Outcome.Ok).value)
        val req = http.requests.last(); assertEquals("PUT", req.method); assertEquals("""{"username":"Bluebird"}""", req.body)
        http.on("/v1/profile", 409, """{"code":"name_taken"}"""); assertEquals(Failure.NAME_TAKEN, failed(client.setUsername("Bluebird")))
    }
}
