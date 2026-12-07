package space.linuxct.glyphworks.community

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.*
import java.io.File
import kotlin.coroutines.CoroutineContext

/** Runs work only when told to, so a test can finish two requests in the wrong order. */
class ManualDispatcher : CoroutineDispatcher() {
    val queue = ArrayDeque<Runnable>()
    override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
    fun runNext() = queue.removeFirst().run()
    fun runAll() { while (queue.isNotEmpty()) runNext() }
}

class CommunityControllerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val http = FakeHttp()
    private val sessions = MemorySessionStore()
    private val auth = CommunityAuth(CONFIG, http, sessions) { 1_000L }
    private val client = testGalleryClient(CONFIG, http, auth)
    private var asked = 0
    private var answer: String? = TOKEN
    private val savedDesigns = ArrayList<space.linuxct.glyphworks.core.design.Design>()
    private val captcha = CaptchaProvider { asked++; answer }
    private fun toys() = ToyStore(File(tmp.root, "toys"))
    private fun controller(store: ToyStore = toys(), io: CoroutineDispatcher = Dispatchers.Unconfined, configured: Boolean = true, needsCaptcha: Boolean = true) =
        CommunityController(client, auth, store, CoroutineScope(Dispatchers.Unconfined), io, configured, captcha, needsCaptcha, nowSec = { 1_700_000_123L }, saveDesign = { savedDesigns.add(it); true })
    private fun rows(vararg ids: Int) = ids.joinToString(",", "[", "]") { rowJson(id = idOf(it), title = "toy$it") }
    private fun files(body: String = ToyJson.encode(SAMPLE_TOY)) = http.on({ it.url.contains("/storage/v1/object/authenticated/") }) { HttpResponse(200, body) }
    private fun listing(vararg ids: Int) = http.on("/rest/v1/toys", 200, rows(*ids))
    private fun signup() = http.on("/auth/v1/signup", 200, sessionReply())

    @Test fun theListShowsAtOnceAndTheToysFilesFillIn() {
        listing(1, 2, 3); files()
        val c = controller(); c.reload()
        assertEquals(listOf("toy1", "toy2", "toy3"), c.items.map { it.title })
        assertTrue("every file arrived", c.items.all { it.toy == SAMPLE_TOY })
        assertFalse(c.loading); assertNull(c.error); assertFalse(c.hasMore)
        assertEquals(3, http.requests.count { it.url.contains("/storage/") })
    }

    @Test fun aBadFileDropsOutOfTheListAndAnUnreachableOneWaits() {
        listing(1, 2)
        http.on({ it.url.contains(idOf(1)) && it.url.contains("/storage/") }) { HttpResponse(200, "not a toy") }
        http.on({ it.url.contains(idOf(2)) && it.url.contains("/storage/") }) { HttpResponse(500, "") }
        val c = controller(); c.reload()
        assertEquals(listOf("toy2"), c.items.map { it.title }); assertEquals(1, c.skipped)
        assertNull(c.items[0].toy)
        http.on({ it.url.contains("/storage/") }) { HttpResponse(200, ToyJson.encode(SAMPLE_TOY)) }
        c.load(c.items[0])
        assertEquals(SAMPLE_TOY, c.items[0].toy)
    }

    @Test fun anErrorClearsTheListAndSaysWhy() {
        listing(1); files()
        val c = controller(); c.reload(); assertEquals(1, c.items.size)
        http.offline = true; c.reload()
        assertTrue(c.items.isEmpty()); assertEquals(R.string.community_err_network, c.error!!.res)
    }

    @Test fun anUnconfiguredControllerDoesNothing() {
        val c = controller(configured = false); c.reload(); c.loadMore()
        assertTrue(http.requests.isEmpty())
    }

    @Test fun loadMoreAppendsTheNextPageWithoutDuplicates() {
        http.on("offset=0", 200, (1..21).joinToString(",", "[", "]") { rowJson(id = idOf(it), title = "t$it") })
        http.on("offset=20", 200, (20..30).joinToString(",", "[", "]") { rowJson(id = idOf(it), title = "t$it") })
        files()
        val c = controller(); c.reload()
        assertEquals(20, c.items.size); assertTrue(c.hasMore)
        c.loadMore()
        assertEquals((1..30).map { idOf(it) }, c.items.map { it.id }); assertFalse(c.hasMore)
        assertTrue(c.items.all { it.toy != null })
        c.loadMore()
        assertEquals(2, http.requests.count { it.url.contains("/rest/v1/toys") })
    }

    @Test fun aSlowOldSearchCannotOverwriteANewerOne() {
        http.on({ it.url.contains("title=ilike.*old*") }) { HttpResponse(200, rows(1)) }
        http.on({ it.url.contains("title=ilike.*new*") }) { HttpResponse(200, rows(2)) }
        files()
        val io = ManualDispatcher(); val c = controller(io = io)
        c.search("old"); c.search("new")
        val first = io.queue.removeFirst(); val second = io.queue.removeFirst()
        second.run(); io.runAll(); first.run(); io.runAll()
        assertEquals(listOf("toy2"), c.items.map { it.title })
    }

    @Test fun installingSavesAnEditableCopyUnderTheTitle() {
        listing(1); files()
        val store = toys(); val c = controller(store); c.reload()
        c.install(c.items[0])
        val saved = store.list().single()
        assertEquals("toy1", saved.name); assertEquals(SAMPLE_TOY.copy(modified = 1_700_000_123L), saved.toy)
        assertTrue(ToyStore.isSafeId(saved.id)); assertEquals(setOf(idOf(1)), c.installed)
        assertEquals(R.string.community_msg_installed, c.message!!.res)
        assertTrue("installing needs no identity", http.requests.none { it.url.contains("/auth/") }); assertEquals(0, asked)
    }

    @Test fun installingFetchesTheFileIfItHasNotArrivedYet() {
        listing(1)
        http.on({ it.url.contains("/storage/") }) { HttpResponse(500, "") }
        val store = toys(); val c = controller(store); c.reload()
        assertNull(c.items[0].toy)
        files(); c.install(c.items[0])
        assertEquals(1, store.list().size)
    }

    @Test fun installFailuresAreReportedNotThrown() {
        listing(1); files()
        File(tmp.root, "toys").writeText("a file where the folder should be")
        val c = controller(); c.reload(); c.install(c.items[0])
        assertEquals(R.string.community_msg_install_failed, c.message!!.res); assertTrue(c.installed.isEmpty())
        http.on({ it.url.contains("/storage/") }) { HttpResponse(404, """{"statusCode":"404","message":"Object not found"}""") }
        val d = controller(); d.install(GalleryToy(idOf(9), OTHER, "x", "", "", "$OTHER/${idOf(9)}.json"))
        assertEquals(R.string.community_err_not_found, d.message!!.res)
    }

    // ---- toys and animations ----------------------------------------------------------------------------------

    private fun animationFile() = ToyImport.fromDesign(
        space.linuxct.glyphworks.core.design.Design(
            id = "0123456789abcdef0123456789abcdef", name = "Sunrise", createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-01-01T00:00:00Z",
            kind = space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC, loop = true,
            variants = mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(listOf(
                space.linuxct.glyphworks.core.design.DesignFrame(120, "2" + "0".repeat(168)), space.linuxct.glyphworks.core.design.DesignFrame(120, "0".repeat(84) + "2" + "0".repeat(84)),
            ))),
        ),
    ).let { (it as ToyImport.Result.Ok).toy }

    @Test fun installingAnAnimationMakesADesignInCreateAndNotAToy() {
        http.on("/rest/v1/toys", 200, "[" + rowJson(id = idOf(1), title = "Sunrise", author = "ann", kind = "animation") + "]")
        files(ToyJson.encode(animationFile()))
        val store = toys(); val c = controller(store); c.reload()
        c.install(c.items[0])
        assertTrue("nothing went into the Toy builder", store.list().isEmpty())
        val d = savedDesigns.single()
        assertEquals("Sunrise", d.name); assertEquals("ann", d.author); assertEquals(2, d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames.size)
        assertTrue(space.linuxct.glyphworks.core.design.DesignCodec.validate(d) is space.linuxct.glyphworks.core.design.DesignCodec.Result.Ok)
        assertEquals(R.string.community_msg_installed_animation, c.message!!.res); assertEquals(setOf(idOf(1)), c.installed)
    }

    @Test fun installingAToyStillGoesToTheToyBuilder() {
        http.on("/rest/v1/toys", 200, "[" + rowJson(id = idOf(1), title = "Dino", kind = "toy") + "]"); files()
        val store = toys(); val c = controller(store); c.reload(); c.install(c.items[0])
        assertEquals(1, store.list().size); assertTrue(savedDesigns.isEmpty()); assertEquals(R.string.community_msg_installed, c.message!!.res)
    }

    @Test fun ifTheDesignCannotBeSavedTheInstallSaysSo() {
        http.on("/rest/v1/toys", 200, "[" + rowJson(id = idOf(1), kind = "animation") + "]"); files(ToyJson.encode(animationFile()))
        val c = CommunityController(client, auth, toys(), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, true, captcha, true, saveDesign = { false })
        c.reload(); c.install(c.items[0])
        assertEquals(R.string.community_msg_install_failed, c.message!!.res); assertTrue(c.installed.isEmpty())
    }

    @Test fun theFilterRefetchesFromTheTopWithThatKind() {
        listing(1); files()
        val c = controller(); c.reload()
        c.showOnly(CommunityKind.ANIMATION)
        assertEquals(CommunityKind.ANIMATION, c.filter); assertTrue(http.requests.last { it.url.contains("/rest/v1/toys") }.url.contains("kind=eq.animation"))
        c.loadMore()
        c.showOnly(null); assertFalse(http.requests.last { it.url.contains("/rest/v1/toys") }.url.contains("kind=eq"))
        val before = http.requests.size; c.showOnly(null); assertEquals("choosing the same filter does nothing", before, http.requests.size)
    }

    @Test fun sharingAnAnimationCarriesItsKindAndChecksYouFirst() {
        signup(); val store = toys()
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { HttpResponse(404, """{"code":"PGRST205","message":"Could not find the table 'public.toys' in the schema cache"}""") }
        http.on({ it.method == "DELETE" }) { HttpResponse(200, "{}") }
        val c = controller(store); var done = false
        c.shareToy("Sunrise", animationFile(), CommunityKind.ANIMATION) { done = true }
        assertEquals(1, asked); assertFalse(done)
        assertEquals("not 'that toy is gone'", R.string.community_err_not_set_up, c.message!!.res)
        assertTrue(http.requests.first { it.url.endsWith("/rest/v1/toys") && it.method == "POST" }.body!!.contains("\"kind\":\"animation\""))
    }

    @Test fun aServerWithNoTablesGetsAnErrorThatSaysWhatIsWrong() {
        http.on("/rest/v1/toys", 404, """{"code":"PGRST205","message":"Could not find the table 'public.toys' in the schema cache"}""")
        val c = controller(); c.reload()
        assertEquals(R.string.community_err_not_set_up, c.error!!.res)
    }

    // ---- the identity: asked for once, only when it is needed ------------------------------------------------

    @Test fun reportingAsksForTheCheckOnceAndThenNeverAgain() {
        listing(1, 2); files(); signup(); http.on("/rest/v1/toy_reports", 201, "")
        val c = controller(); c.reload()
        c.report(c.items[0], "spam")
        assertEquals(1, asked); assertEquals(R.string.community_msg_reported, c.message!!.res); assertEquals(USER, c.account!!.userId)
        assertTrue(http.requests.first { it.url.contains("/auth/v1/signup") }.body!!.contains(TOKEN))
        c.report(c.items[1], "spam")
        assertEquals("the second action reuses the identity", 1, asked)
        assertEquals(1, http.requests.count { it.url.contains("/auth/v1/signup") })
    }

    @Test fun browsingAndInstallingNeverShowTheCheck() {
        listing(1); files()
        val c = controller(); c.reload(); c.install(c.items[0]); c.refreshAccount()
        assertEquals(0, asked); assertNull(c.account)
    }

    @Test fun backingOutOfTheCheckSendsNothing() {
        listing(1); files(); signup()
        answer = null
        val c = controller(); c.reload()
        var done = 0
        c.report(c.items[0], "spam") { done++ }
        assertEquals(R.string.community_msg_verify_cancelled, c.message!!.res)
        assertEquals(0, done); assertNull(c.account); assertFalse(c.busy)
        assertTrue(http.requests.none { it.url.contains("/auth/v1/signup") || it.url.contains("toy_reports") })
    }

    @Test fun aRefusedCheckIsExplained() {
        listing(1); files()
        http.on("/auth/v1/signup", 400, """{"msg":"captcha verification process failed"}""")
        val c = controller(); c.reload(); c.report(c.items[0], "spam")
        assertEquals(R.string.community_msg_sign_in_failed, c.message!!.res); assertEquals(listOf<Any>("captcha verification process failed"), c.message!!.args)
        assertFalse(c.busy)
    }

    @Test fun aProjectWithoutTurnstileSignsInWithoutAsking() {
        listing(1); files(); signup(); http.on("/rest/v1/toy_reports", 201, "")
        val c = controller(needsCaptcha = false); c.reload(); c.report(c.items[0], "spam")
        assertEquals(0, asked); assertEquals(R.string.community_msg_reported, c.message!!.res)
        assertFalse(http.requests.first { it.url.contains("/signup") }.body!!.contains("captcha"))
    }

    @Test fun reportingTwiceStillClosesTheDialog() {
        listing(1); files(); signedIn(sessions)
        http.on("/rest/v1/toy_reports", 201, "")
        val c = controller(); c.reload()
        var done = 0
        c.report(c.items[0], "spam") { done++ }
        http.on("/rest/v1/toy_reports", 409, """{"code":"23505","message":"dup"}""")
        c.report(c.items[0], "spam") { done++ }
        assertEquals(R.string.community_err_already_reported, c.message!!.res); assertEquals(2, done)
        http.on("/rest/v1/toy_reports", 409, """{"code":"23503","message":"fk"}""")
        c.report(c.items[0], "spam") { done++ }
        assertEquals(R.string.community_err_not_found, c.message!!.res); assertEquals(2, done)
    }

    @Test fun sharingUploadsUnderTheLocalNameAndRefreshesTheList() {
        signedIn(sessions)
        val store = toys(); val id = ToyStore.newId(); store.save(id, "My Dino", SAMPLE_TOY)
        http.on({ it.url.contains("/storage/v1/object/community-files/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { r ->
            val path = Regex("\"path\":\"([^\"]+)\"").find(r.body!!)!!.groupValues[1]; val gid = path.substringAfter('/').removeSuffix(".json")
            HttpResponse(201, "[" + rowJson(id = gid, user = USER, title = "My Dino", path = path) + "]")
        }
        http.on({ it.url.contains("/rest/v1/toys_feed?") && it.method == "GET" }) { HttpResponse(200, "[]") }
        val c = controller(store); var done = false
        c.share(store.load(id)!!) { done = true }
        assertTrue(done); assertEquals(R.string.community_msg_shared, c.message!!.res)
        assertTrue(http.requests.first { it.url.endsWith("/rest/v1/toys") }.body!!.contains("\"title\":\"My Dino\""))
        assertEquals(0, asked)
    }

    @Test fun sharingWithoutAnIdentityAsksForTheCheckFirst() {
        val store = toys(); val id = ToyStore.newId(); store.save(id, "x", SAMPLE_TOY)
        signup()
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(403, """{"statusCode":"403","message":"new row violates row-level security policy"}""") }
        val c = controller(store)
        c.share(store.load(id)!!)
        assertEquals(1, asked); assertEquals(R.string.community_err_limit, c.message!!.res); assertFalse(c.busy)
    }

    // ---- usernames ---------------------------------------------------------------------------------------

    @Test fun choosingAUsernameSignsInIfNeededAndShowsTheNameBack() {
        listing(); signup(); http.on("/rest/v1/rpc/set_username", 200, """{"user_id":"$USER","username":"Hari_7"}""")
        val c = controller(); var done = 0; c.reload()
        c.setUsername("Hari_7") { done++ }
        assertEquals("Hari_7", c.username); assertEquals(1, done); assertEquals(R.string.community_msg_username_set, c.message!!.res)
        assertEquals("signed in once, for the check", 1, asked)
        assertTrue("the list is read again, so everything shows the new name", http.requests.count { it.url.contains("/rest/v1/toys_feed") } >= 2)
    }

    @Test fun aTakenNameKeepsTheDialogOpenAndSaysSo() {
        listing(); signedIn(sessions); http.on("/rest/v1/rpc/set_username", 409, """{"code":"23505","message":"duplicate"}""")
        val c = controller(); var done = 0
        c.setUsername("Taken_1") { done++ }
        assertEquals(0, done); assertNull(c.username); assertEquals(R.string.community_err_name_taken, c.message!!.res)
    }

    @Test fun anUnacceptableNameIsExplainedNotBlamedOnTheServer() {
        signedIn(sessions); val c = controller()
        c.setUsername("GlyphWorks")
        assertEquals(R.string.community_err_username_rules, c.message!!.res); assertTrue(http.requests.isEmpty())
    }

    @Test fun yourNameIsLoadedWhenTheTabOpensAndSharesCarryIt() {
        listing(); signedIn(sessions)
        http.on("/rest/v1/profiles", 200, """[{"username":"Hari_7"}]""")
        http.on("/rest/v1/rpc/update_toy", 200, "[" + rowJson(id = idOf(1), user = USER, title = "Rain", path = "$USER/${idOf(1)}.json") + "]")
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        val c = controller(); c.refreshAccount()
        assertEquals("Hari_7", c.username)
        c.updateMine(GalleryToy(idOf(1), USER, "Rain", "", "", "$USER/${idOf(1)}.json"), "Rain", SAMPLE_TOY.copy(author = "someone else"))
        val file = http.requests.first { it.url.contains("/storage/") && it.method == "POST" }.body!!
        assertTrue("the file says who made it: $file", file.contains("Hari_7") && !file.contains("someone else"))
    }

    @Test fun withoutAnIdentityThereIsNoNameToLoad() {
        listing(); val c = controller(); c.refreshAccount()
        assertNull(c.username); assertTrue(http.requests.none { it.url.contains("/profiles") })
    }

    @Test fun anIdentityThatCannotBeRenewedJustNowIsNotReplacedAndSharingSaysTryAgain() {
        sessions.session = CommunitySession("old", "r1", 0, USER)               // long expired
        http.on("grant_type=refresh_token", 429, """{"error_code":"over_request_rate_limit"}""")
        signup()
        val c = controller(); c.shareToy("Rain", SAMPLE_TOY)
        assertEquals(R.string.community_msg_identity_later, c.message!!.res)
        assertEquals("no check was shown and no new identity made", 0, asked); assertTrue(http.requests.none { it.url.contains("/auth/v1/signup") })
        assertEquals("r1", sessions.session!!.refreshToken)
        assertTrue("and nothing was uploaded", http.requests.none { it.method == "POST" && it.url.contains("/storage/") })
    }

    @Test fun onlyConfirmedRemovalClosesTheDialogAndRemovesTheItem() {
        signedIn(sessions)
        val mine = rowJson(idOf(1), USER, "toy1")
        http.on("/rest/v1/toys_feed", 200, "[$mine,${rowJson(idOf(2), title = "toy2")}]")
        files()
        http.on("/rest/v1/rpc/my_owner", 200, "\"$USER\"")
        http.on("/rest/v1/toys?id=eq.", 204, "")
        http.on("toys_feed?select=id&id=eq.", 200, "[]")
        http.on({ it.url.contains("/storage/") && it.method == "DELETE" }) { HttpResponse(200, """{"message":"Successfully deleted"}""") }
        http.on("/object/info/authenticated/", 200, """{"name":"$USER/${idOf(1)}.json"}""")
        val c = controller(); c.reload()
        var closed = 0
        c.deleteMine(c.items.first()) { closed++ }
        assertEquals(0, closed); assertEquals(2, c.items.size); assertEquals(R.string.community_err_delete_pending, c.message!!.res)
        http.on("/object/info/authenticated/", 400, """{"statusCode":"404","code":"NoSuchKey"}""")
        c.deleteMine(c.items.first()) { closed++ }
        assertEquals(1, closed); assertEquals(listOf("toy2"), c.items.map { it.title }); assertEquals(R.string.community_msg_deleted, c.message!!.res)
        c.deleteMine(c.items.single()) { closed++ }
        assertEquals(1, closed); assertEquals(R.string.community_err_not_owner, c.message!!.res)
    }

    @Test fun theAccountFollowsTheSession() {
        val c = controller(); c.refreshAccount(); assertNull(c.account)
        signedIn(sessions); c.refreshAccount(); assertEquals(USER, c.account!!.userId)
    }

    @Test fun theGateHandsTheScreenARequestAndTheAnswerBack() {
        val gate = CaptchaGate()
        assertNull(gate.pending)
        val result = java.util.concurrent.atomic.AtomicReference<String?>("unset")
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { result.set(gate.token()) }
        assertNotNull("the screen sees a request", gate.pending)
        gate.answer("tok")
        assertEquals("tok", result.get()); assertNull(gate.pending)
        scope.launch { result.set(gate.token()) }; gate.answer(null)
        assertNull(result.get()); assertNull(gate.pending)
    }

}
