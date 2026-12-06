package space.linuxct.glyphworks.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.toyengine.*

class ToyGalleryClientTest {
    private val http = FakeHttp()
    private val store = MemorySessionStore()
    private val auth = CommunityAuth(CONFIG, http, store) { 1_000L }
    private val client = ToyGalleryClient(CONFIG, http, auth)
    private fun signIn() = signedIn(store)
    private fun failed(o: Outcome<*>) = (o as Outcome.Failed).kind
    private fun page(o: Outcome<GalleryPage>) = (o as Outcome.Ok).value
    private val A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
    private fun item(id: String = A, user: String = OTHER) = GalleryToy(id, user, "Dino", "me", "", "$user/$id.json")

    // ---- browsing ----------------------------------------------------------------------------------

    @Test fun browsingNeedsNoIdentityAndSendsOnlyThePublishableKey() {
        http.on("/rest/v1/toys", 200, "[" + rowJson() + "]")
        val p = page(client.list(null, 0))
        assertEquals(1, p.toys.size); assertEquals("Dino", p.toys[0].title); assertNull(p.toys[0].toy)
        assertEquals("$OTHER/$A.json", p.toys[0].path)
        val r = http.requests.single()
        assertEquals("GET", r.method); assertEquals("anon-key", r.headers["apikey"])
        assertFalse(r.headers.containsKey("Authorization"))
        assertTrue(r.url.contains("select=id,user_id,title,author,created_at,path")); assertTrue(r.url.contains("order=created_at.desc,id.desc")); assertTrue(r.url.contains("limit=21&offset=0"))
    }

    @Test fun withAnIdentityTheUsersTokenIsUsedToo() {
        signIn(); http.on("/rest/v1/toys", 200, "[]")
        client.list(null, 0)
        assertEquals("Bearer jwt", http.requests.single().headers["Authorization"])
    }

    @Test fun searchIsSanitisedAndEncoded() {
        http.on("/rest/v1/toys", 200, "[]")
        client.list("  50%_off *x* \\ \n", 40)
        val u = http.requests.single().url
        assertTrue(u, u.contains("title=ilike.*50%5C_off%20x*")); assertTrue(u.contains("offset=40")); assertFalse(u.contains("%25")); assertFalse(u.contains("\n"))
        assertEquals("a\\_b", client.sanitizeQuery(" a_b ")); assertNull(client.sanitizeQuery("  **%% ")); assertNull(client.sanitizeQuery(null))
        assertEquals(40, client.sanitizeQuery("x".repeat(100))!!.length)
    }

    @Test fun pagesAreCountedInServerRowsSoABadRowNeverDuplicatesTheNextPage() {
        val rows = (0..20).map { i -> if (i == 3) """{"id":"${idOf(i)}","title":"broken"}""" else rowJson(id = idOf(i), title = "t$i") }
        http.on("/rest/v1/toys", 200, rows.joinToString(",", "[", "]"))
        val p = page(client.list(null, 0, limit = 20))
        assertTrue(p.hasMore); assertEquals(19, p.toys.size); assertEquals(1, p.skipped)
        assertFalse("the look-ahead row belongs to the next page", p.toys.any { it.id == idOf(20) })
        assertEquals((0..19).filter { it != 3 }.map { idOf(it) }, p.toys.map { it.id })
    }

    @Test fun lastPageHasNoMore() {
        http.on("/rest/v1/toys", 200, (0 until 20).joinToString(",", "[", "]") { rowJson(id = idOf(it)) })
        assertFalse(page(client.list(null, 0)).hasMore)
    }

    @Test fun noListingTheServerSendsIsTrusted() {
        val bad = listOf(
            rowJson(id = idOf(1), path = "$OTHER/${idOf(2)}.json"),                  // a path that is not this toy's
            rowJson(id = idOf(2), path = "../../etc/passwd"),
            rowJson(id = idOf(3), path = "$USER/${idOf(3)}.json"),                    // someone else's folder
            rowJson(id = idOf(4), path = "$OTHER/${idOf(4)}.json?x=1"),
            rowJson(id = idOf(5), path = "$OTHER/${idOf(5)}.json/../../x"),
            rowJson(id = "../../etc", title = "bad id"),
            rowJson(id = idOf(6), user = "nope"),
            rowJson(id = idOf(7), title = ""),
            rowJson(id = idOf(8), title = "t".repeat(49)),
            """{"id":5,"user_id":"x","title":1,"path":2}""", "null", "42", "\"str\"", "[]",
        )
        http.on("/rest/v1/toys", 200, (bad + rowJson(id = idOf(9), title = "good")).joinToString(",", "[", "]"))
        val p = page(client.list(null, 0))
        assertEquals(listOf("good"), p.toys.map { it.title }); assertEquals(bad.size, p.skipped)
    }

    @Test fun unreadableRepliesAreAServerProblemNotACrash() {
        for (body in listOf("", "<html>", "{}", "null", "\"x\"")) {
            val h = FakeHttp().also { it.on("/rest/v1/toys", 200, body) }
            val c = ToyGalleryClient(CONFIG, h, CommunityAuth(CONFIG, h, MemorySessionStore()))
            assertEquals(body, Failure.SERVER, failed(c.list(null, 0)))
        }
    }

    // ---- toys and animations -----------------------------------------------------------------------------

    @Test fun listingsSayWhetherTheyAreToysOrAnimations() {
        http.on("/rest/v1/toys", 200, "[" + rowJson(id = idOf(1), kind = "toy") + "," + rowJson(id = idOf(2), kind = "animation") + "]")
        val p = page(client.list(null, 0))
        assertEquals(listOf(CommunityKind.TOY, CommunityKind.ANIMATION), p.toys.map { it.kind })
        assertTrue(http.requests.single().url.contains("select=id,user_id,title,author,created_at,path,kind"))
    }

    @Test fun aServerFromBeforeKindsExistedMeansToysAndAnUnknownKindIsNotShown() {
        http.on("/rest/v1/toys", 200, "[" + rowJson(id = idOf(1), kind = null) + "," + rowJson(id = idOf(2), kind = "virus") + "," + rowJson(id = idOf(3), kind = "") + "]")
        val p = page(client.list(null, 0))
        assertEquals(listOf(idOf(1)), p.toys.map { it.id }); assertEquals(CommunityKind.TOY, p.toys[0].kind); assertEquals(2, p.skipped)
    }

    @Test fun theFilterIsSentToTheServerAndCombinesWithSearch() {
        http.on("/rest/v1/toys", 200, "[]")
        client.list(null, 0, kind = CommunityKind.ANIMATION)
        assertTrue(http.requests.last().url.endsWith("&kind=eq.animation"))
        client.list("din", 0, kind = CommunityKind.TOY)
        assertTrue(http.requests.last().url.contains("title=ilike.*din*&kind=eq.toy"))
        client.list(null, 0)
        assertFalse(http.requests.last().url.contains("kind=eq"))
    }

    @Test fun sharingAnAnimationSendsItsKind() {
        signedIn(store); http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { r ->
            val b = Json.parseToJsonElement(r.body!!) as JsonObject; fun s(k: String) = (b[k] as JsonPrimitive).content
            HttpResponse(201, "[" + rowJson(id = s("id"), user = USER, title = s("title"), path = s("path"), kind = s("kind")) + "]")
        }
        val up = client.upload("Sunrise", SAMPLE_TOY, CommunityKind.ANIMATION) as Outcome.Ok
        assertEquals(CommunityKind.ANIMATION, up.value.kind)
        val body = Json.parseToJsonElement(http.requests.last().body!!) as JsonObject
        assertEquals(setOf("id", "title", "author", "path", "kind"), body.keys); assertEquals("animation", (body["kind"] as JsonPrimitive).content)
        client.upload("Dino", SAMPLE_TOY)
        assertEquals("toy", ((Json.parseToJsonElement(http.requests.last().body!!) as JsonObject)["kind"] as JsonPrimitive).content)
    }

    // ---- usernames ---------------------------------------------------------------------------------------

    @Test fun theGalleryReadsTheLiveNameFromTheFeedView() {
        http.on("/rest/v1/toys_feed", 200, "[" + rowJson(title = "Dino") + "]")
        client.list(null, 0)
        assertTrue(http.requests.single().url.contains("/rest/v1/toys_feed?select="))
    }

    @Test fun beforeTheServerHasUsernamesBrowsingFallsBackToTheToysThemselves() {
        http.on("/rest/v1/toys_feed", 404, """{"code":"PGRST205","message":"Could not find the table 'public.toys_feed' in the schema cache"}""")
        http.on({ it.url.contains("/rest/v1/toys?") }) { HttpResponse(200, "[" + rowJson(title = "Dino") + "]") }
        assertEquals("Dino", page(client.list(null, 0)).toys.single().title)
        client.list(null, 0)
        assertEquals("once it knows, it does not ask the missing view again", 1, http.requests.count { it.url.contains("toys_feed") })
    }

    @Test fun choosingAUsernameSendsItToTheServerAndReturnsWhatItStored() {
        signedIn(store)
        http.on("/rest/v1/rpc/set_username", 200, """{"user_id":"$USER","username":"Hari_7"}""")
        assertEquals("Hari_7", (client.setUsername("  Hari_7 ") as Outcome.Ok).value)
        val r = http.requests.single()
        assertEquals("""{"p_name":"Hari_7"}""", r.body); assertEquals("Bearer jwt", r.headers["Authorization"])
    }

    @Test fun aNameSomeoneHasIsSaidApartFromOtherProblems() {
        signedIn(store)
        http.on("/rest/v1/rpc/set_username", 409, """{"code":"23505","message":"duplicate key value violates unique constraint \"profiles_username_unique\""}""")
        assertEquals(Failure.NAME_TAKEN, failed(client.setUsername("Taken_1")))
        http.on("/rest/v1/rpc/set_username", 400, """{"code":"23514","message":"violates check constraint"}""")
        assertEquals(Failure.REJECTED, failed(client.setUsername("Fine_name")))
    }

    @Test fun badNamesNeverLeaveThePhone() {
        signedIn(store)
        for (bad in listOf("", "ab", "x".repeat(21), "has space", "emoji\uD83D\uDE00", "a/b", "GlyphWorks", "glyph_works1", "Admin", "official_me", "<script>")) {
            assertEquals(bad, Failure.REJECTED, failed(client.setUsername(bad)))
        }
        assertTrue(http.requests.isEmpty())
        for (good in listOf("abc", "Hari_7", "a.b-c", "x".repeat(20), "MoonLight")) assertNull(good, ToyGalleryClient.usernameProblem(good))
    }

    @Test fun choosingANeedsAnIdentity() { assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.setUsername("Hari_7"))) }

    @Test fun yourNameIsReadBackOrIsNullWhenNoneWasChosen() {
        signedIn(store)
        http.on("/rest/v1/profiles", 200, """[{"username":"Hari_7"}]""")
        assertEquals("Hari_7", (client.myUsername() as Outcome.Ok).value)
        http.on("/rest/v1/profiles", 200, "[]")
        assertNull((client.myUsername() as Outcome.Ok).value)
        assertTrue(http.requests.all { it.url.contains("user_id=eq.$USER") })
    }

    @Test fun aServerWithoutTheFunctionIsNotSetUp() {
        signedIn(store)
        http.on("/rest/v1/rpc/set_username", 404, """{"code":"PGRST202","message":"Could not find the function public.set_username(p_name) in the schema cache"}""")
        assertEquals(Failure.NOT_SET_UP, failed(client.setUsername("Hari_7")))
    }

    // ---- replacing your own ---------------------------------------------------------------------------------

    @Test fun updatingYourOwnReplacesTheFileInPlaceAndRetitlesTheListing() {
        signedIn(store)
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on("/rest/v1/rpc/update_toy", 200, "[" + rowJson(id = A, user = USER, title = "Dino 2", path = "$USER/$A.json") + "]")
        val mine = item(user = USER)
        val up = client.update(mine, " Dino 2 ", SAMPLE_TOY) as Outcome.Ok
        assertEquals("Dino 2", up.value.title)
        val put = http.requests.first()
        assertTrue(put.url.endsWith("/storage/v1/object/community-files/$USER/$A.json")); assertEquals("true", put.headers["x-upsert"])
        val body = Json.parseToJsonElement(http.requests.last().body!!) as JsonObject
        assertEquals(setOf("p_id", "p_title", "p_author"), body.keys); assertEquals("Dino 2", (body["p_title"] as JsonPrimitive).content)
    }

    @Test fun updatingSomeoneElsesIsRefusedBeforeAnythingIsSent() {
        signedIn(store)
        assertEquals(Failure.REJECTED, failed(client.update(item(user = OTHER), "Mine now", SAMPLE_TOY)))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun updatingNeedsAnIdentityAndAValidListing() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.update(item(user = USER), "x", SAMPLE_TOY)))
        signedIn(store)
        assertEquals(Failure.NOT_FOUND, failed(client.update(item(user = USER).copy(path = "$USER/../x.json"), "x", SAMPLE_TOY)))
        assertEquals(Failure.REJECTED, failed(client.update(item(user = USER), "   ", SAMPLE_TOY)))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun ifTheServerSaysItIsNotYoursNothingIsReportedAsUpdated() {
        signedIn(store)
        http.on({ it.url.contains("/storage/") }) { HttpResponse(200, "{}") }
        http.on("/rest/v1/rpc/update_toy", 200, "[]")
        assertEquals(Failure.NOT_FOUND, failed(client.update(item(user = USER), "x", SAMPLE_TOY)))
    }

    // ---- "that toy no longer exists" was the wrong thing to say about a server with no tables --------------

    private val noTable = """{"code":"PGRST205","details":null,"hint":null,"message":"Could not find the table 'public.toys' in the schema cache"}"""

    @Test fun aServerWithoutTheTablesIsNotSetUpNotMissingAToy() {
        http.on("/rest/v1/toys", 404, noTable)
        assertEquals("browsing", Failure.NOT_SET_UP, failed(client.list(null, 0)))
        signIn(); assertEquals(Failure.NOT_SET_UP, failed(client.mine()))
    }

    @Test fun sharingToAServerWithoutTheTablesSaysSoAndTakesTheFileBackOut() {
        signIn()
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { HttpResponse(404, noTable) }
        http.on({ it.method == "DELETE" }) { HttpResponse(200, "{}") }
        assertEquals(Failure.NOT_SET_UP, failed(client.upload("Rain", SAMPLE_TOY)))
        assertEquals("the file was removed again", "DELETE", http.requests.last().method)
    }

    @Test fun aMissingBucketIsNotSetUpToo() {
        signIn()
        http.on("/storage/", 404, """{"statusCode":"404","error":"Bucket not found","message":"Bucket not found"}""")
        assertEquals(Failure.NOT_SET_UP, failed(client.upload("x", SAMPLE_TOY)))
    }

    @Test fun aToyThatReallyIsGoneIsStillNotFound() {
        http.on("/storage/", 404, """{"statusCode":"404","error":"not_found","message":"Object not found"}""")
        assertEquals(Failure.NOT_FOUND, failed(client.fetchToy(item())))
        signIn(); http.on({ it.method == "DELETE" && it.url.contains("/rest/v1/") }) { HttpResponse(200, "[]") }
        assertEquals(Failure.NOT_FOUND, failed(client.delete(item(user = OTHER))))
    }

    // ---- the toy's file ------------------------------------------------------------------------------------

    @Test fun aToysFileIsFetchedFromItsFolderAndDecodedLikeAnyUntrustedInput() {
        http.on("/storage/v1/object/authenticated/", 200, ToyJson.encode(SAMPLE_TOY))
        val r = client.fetchToy(item())
        assertEquals(SAMPLE_TOY, (r as Outcome.Ok).value)
        val req = http.requests.single()
        assertEquals("https://proj.supabase.co" + fileFor(A), req.url); assertEquals("anon-key", req.headers["apikey"]); assertFalse(req.headers.containsKey("Authorization"))
    }

    @Test fun aFileThatIsNotAValidToyIsRefused() {
        for (body in listOf("not json", """{"v":2}""", """{"v":1,"code":"def foo(): pass"}""", """{"v":1,"framedata":{"a":{"pixels":[999]}}}""",
            ToyJson.encode(SAMPLE_TOY).dropLast(1) + ",\"code\":\"" + "x".repeat(6000) + "\"}", "")) {
            val h = FakeHttp().also { it.on("/storage/v1/", 200, body) }
            assertEquals(body.take(30), Failure.REJECTED, failed(ToyGalleryClient(CONFIG, h, auth).fetchToy(item())))
        }
    }

    @Test fun aMissingFileIsNotFoundAndABadPathIsNeverRequested() {
        http.on("/storage/v1/", 404, """{"statusCode":"404","error":"not_found","message":"Object not found"}""")
        assertEquals(Failure.NOT_FOUND, failed(client.fetchToy(item())))
        http.requests.clear()
        assertEquals(Failure.NOT_FOUND, failed(client.fetchToy(item().copy(path = "../x.json"))))
        assertEquals(Failure.NOT_FOUND, failed(client.fetchToy(item().copy(path = "$USER/$A.json"))))
        assertTrue(http.requests.isEmpty())
    }

    // ---- sharing: the file, then the listing -------------------------------------------------------------------

    private fun uploadRules(rowCode: Int = 201, fileCode: Int = 200) {
        http.on({ it.url.contains("/storage/v1/object/community-files/") && it.method == "POST" }) { HttpResponse(fileCode, if (fileCode == 200) """{"Key":"x"}""" else """{"statusCode":"$fileCode","error":"x","message":"new row violates row-level security policy"}""") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { r ->
            val b = Json.parseToJsonElement(r.body!!) as JsonObject
            fun s(k: String) = (b[k] as JsonPrimitive).content
            if (rowCode == 201) HttpResponse(201, "[" + rowJson(id = s("id"), user = USER, title = s("title"), author = s("author"), path = s("path")) + "]")
            else HttpResponse(rowCode, """{"code":"P0001","message":"upload limit reached: 5 toys per 24 hours"}""")
        }
        http.on({ it.method == "DELETE" }) { HttpResponse(200, "{}") }
    }

    @Test fun sharingPutsTheFileInYourFolderThenAddsTheListing() {
        signIn(); uploadRules()
        val up = client.upload("  Mine  ", SAMPLE_TOY)
        val g = (up as Outcome.Ok).value
        assertEquals("Mine", g.title); assertEquals(SAMPLE_TOY, g.toy); assertEquals(USER, g.userId)
        assertEquals("$USER/${g.id}.json", g.path)
        assertEquals(2, http.requests.size)
        val file = http.requests[0]
        assertEquals("https://proj.supabase.co/storage/v1/object/community-files/${g.path}", file.url)
        assertEquals(ToyJson.encode(SAMPLE_TOY), file.body)
        assertEquals("Bearer jwt", file.headers["Authorization"]); assertEquals("application/json", file.headers["Content-Type"]); assertEquals("false", file.headers["x-upsert"])
        val row = http.requests[1]
        val body = Json.parseToJsonElement(row.body!!) as JsonObject
        assertEquals(setOf("id", "title", "author", "path", "kind"), body.keys)
        assertFalse("user_id is the server's to set", row.body!!.contains("user_id"))
        assertEquals("return=representation", row.headers["Prefer"])
    }

    @Test fun aListingThatIsRefusedTakesItsFileBackOut() {
        signIn(); uploadRules(rowCode = 400)
        assertEquals(Failure.LIMIT_REACHED, failed(client.upload("x", SAMPLE_TOY)))
        val del = http.requests.last()
        assertEquals("DELETE", del.method); assertTrue(del.url.startsWith("https://proj.supabase.co/storage/v1/object/community-files/$USER/"))
        assertEquals("the one file that was put there", http.requests[0].url, del.url)
    }

    @Test fun aFileThatIsRefusedNeverGetsAListing() {
        signIn(); uploadRules(fileCode = 403)
        assertEquals(Failure.LIMIT_REACHED, failed(client.upload("x", SAMPLE_TOY)))
        assertEquals(1, http.requests.size)
    }

    @Test fun uploadChecksLocallyBeforeAskingTheServer() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.upload("x", SAMPLE_TOY)))
        signIn()
        assertEquals(Failure.REJECTED, failed(client.upload("   ", SAMPLE_TOY)))
        assertEquals(Failure.REJECTED, failed(client.upload("big", SAMPLE_TOY.copy(code = "def on_start():\n s=\"" + "x".repeat(6000) + "\""))))
        assertTrue(http.requests.isEmpty())
    }

    @Test fun serverErrorsMapToThingsPeopleCanActOn() {
        signIn()
        fun upload(rule: (FakeHttp) -> Unit): Failure { val h = FakeHttp().also(rule); return failed(ToyGalleryClient(CONFIG, h, auth).upload("t", SAMPLE_TOY)) }
        fun storage(code: Int, body: String) = { h: FakeHttp -> h.on("/storage/v1/", code, body) }
        assertEquals(Failure.LIMIT_REACHED, upload(storage(403, """{"statusCode":"403","error":"Unauthorized","message":"new row violates row-level security policy"}""")))
        assertEquals(Failure.REJECTED, upload(storage(413, """{"statusCode":"413","error":"Payload too large","message":"The object exceeded the maximum allowed size"}""")))
        assertEquals(Failure.SIGN_IN_REQUIRED, upload(storage(400, """{"statusCode":"400","error":"InvalidJWT","message":"\"exp\" claim timestamp check failed JWT"}""")))
        assertEquals(Failure.SIGN_IN_REQUIRED, upload(storage(401, "")))
        assertEquals(Failure.SERVER, upload(storage(500, "boom")))
        val row = { code: Int, body: String -> { h: FakeHttp -> h.on("/storage/v1/", 200, "{}"); h.on("/rest/v1/toys", code, body); h.on({ it.method == "DELETE" }) { HttpResponse(200, "{}") } } }
        assertEquals(Failure.LIMIT_REACHED, upload(row(400, """{"code":"P0001","message":"upload limit reached: 5 toys per 24 hours"}""")))
        assertEquals(Failure.REJECTED, upload(row(403, """{"code":"42501","message":"new row violates row-level security policy"}""")))
        assertEquals(Failure.REJECTED, upload(row(400, """{"code":"23514","message":"check constraint"}""")))
        assertEquals(Failure.SIGN_IN_REQUIRED, upload(row(401, """{"code":"PGRST301","message":"JWT expired"}""")))
    }

    @Test fun networkFailuresAreReportedAsSuch() {
        http.offline = true
        assertEquals(Failure.NETWORK, failed(client.list(null, 0)))
        assertEquals(Failure.NETWORK, failed(client.fetchToy(item())))
        signIn(); assertEquals(Failure.NETWORK, failed(client.report(uuid(1), "broken")))
    }

    // ---- deleting and reporting -------------------------------------------------------------------------------------

    @Test fun deletingTakesDownTheListingThenTheFile() {
        signIn()
        http.on({ it.url.contains("/rest/v1/toys") && it.method == "DELETE" }) { HttpResponse(200, "[" + rowJson(id = A, user = USER) + "]") }
        http.on({ it.url.contains("/storage/v1/") && it.method == "DELETE" }) { HttpResponse(200, "{}") }
        assertTrue(client.delete(item(user = USER)) is Outcome.Ok)
        assertEquals(listOf("https://proj.supabase.co/rest/v1/toys?id=eq.$A", "https://proj.supabase.co/storage/v1/object/community-files/$USER/$A.json"), http.requests.map { it.url })
        assertTrue(http.requests.all { it.method == "DELETE" && it.headers["Authorization"] == "Bearer jwt" })
    }

    @Test fun somebodyElsesToyIsNotFoundAndItsFileIsLeftAlone() {
        signIn()
        http.on({ it.method == "DELETE" && it.url.contains("/rest/v1/") }) { HttpResponse(200, "[]") }
        assertEquals(Failure.NOT_FOUND, failed(client.delete(item(user = OTHER))))
        assertEquals("the server hid the row, so no file request was made", 1, http.requests.size)
        assertEquals(Failure.NOT_FOUND, failed(client.delete(item(id = "1 or 1=1"))))
    }

    @Test fun deletingNeedsAnIdentity() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.delete(item()))); assertTrue(http.requests.isEmpty())
    }

    @Test fun reportingSendsOnlyTheToyAndTheReason() {
        signIn(); http.on("/rest/v1/toy_reports", 201, "")
        assertTrue(client.report(uuid(1), " broken ") is Outcome.Ok)
        val r = http.requests.single()
        assertTrue(r.body!!.contains("\"toy_id\":\"${uuid(1)}\"") && r.body!!.contains("\"reason\":\"broken\""))
        assertFalse(r.body!!.contains("reporter")); assertEquals("Bearer jwt", r.headers["Authorization"])
    }

    @Test fun reportingTwiceAndReportingAGoneToyAreDistinguished() {
        signIn()
        http.on("/rest/v1/toy_reports", 409, """{"code":"23505","message":"duplicate key"}""")
        assertEquals(Failure.ALREADY_REPORTED, failed(client.report(uuid(1), "spam")))
        val h = FakeHttp().also { it.on("/rest/v1/toy_reports", 409, """{"code":"23503","message":"fk"}""") }
        assertEquals(Failure.NOT_FOUND, failed(ToyGalleryClient(CONFIG, h, auth).report(uuid(1), "spam")))
        assertEquals(Failure.REJECTED, failed(client.report(uuid(1), "  ")))
        assertEquals(Failure.NOT_FOUND, failed(client.report("x'; drop table toys;--", "spam")))
    }

    @Test fun reportingNeedsAnIdentity() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.report(uuid(1), "spam"))); assertTrue(http.requests.isEmpty())
    }

    @Test fun mineAsksForTheIdentitysToysOnly() {
        assertEquals(Failure.SIGN_IN_REQUIRED, failed(client.mine()))
        signIn(); http.on("/rest/v1/toys", 200, "[" + rowJson(user = USER) + "]")
        assertEquals(1, (client.mine() as Outcome.Ok).value.size)
        assertTrue(http.requests.single().url.contains("user_id=eq.$USER"))
    }

    @Test fun anUnconfiguredGalleryNeverTouchesTheNetwork() {
        val none = CommunityConfig("", "")
        val c = ToyGalleryClient(none, http, CommunityAuth(none, http, MemorySessionStore()))
        assertEquals(Failure.NOT_CONFIGURED, failed(c.list(null, 0))); assertEquals(Failure.NOT_CONFIGURED, failed(c.fetchToy(item())))
        assertTrue(http.requests.isEmpty())
    }
}
