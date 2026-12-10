package space.linuxct.glyphworks.community

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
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
    private val prefs = FakePrefs()
    private val captcha = CaptchaProvider { asked++; answer }
    private fun toys() = ToyStore(File(tmp.root, "toys"))
    private fun controller(store: ToyStore = toys(), io: CoroutineDispatcher = Dispatchers.Unconfined, configured: Boolean = true, needsCaptcha: Boolean = true) =
        CommunityController(client, auth, store, CoroutineScope(Dispatchers.Unconfined), io, configured, captcha, needsCaptcha, nowSec = { 1_700_000_123L }, saveDesign = { savedDesigns.add(it); true }, creatorPrefs = prefs)
    private fun rows(vararg ids: Int) = ids.joinToString(",", "[", "]") { rowJson(id = idOf(it), title = "toy$it") }
    private fun files(body: String = ToyJson.encode(SAMPLE_TOY)) = http.on({ it.url.contains("/v1/toys/") }) { HttpResponse(200, body) }
    private fun listing(vararg ids: Int) = http.on("/v1/toys?", 200, rows(*ids))
    private fun signup() = http.allowSignup()

    @Test fun theListShowsAtOnceAndTheToysFilesFillIn() {
        listing(1, 2, 3); files()
        val c = controller(); c.reload()
        assertEquals(listOf("toy1", "toy2", "toy3"), c.items.map { it.title })
        assertTrue("every file arrived", c.items.all { it.toy == SAMPLE_TOY })
        assertFalse(c.loading); assertNull(c.error); assertFalse(c.hasMore)
        assertEquals(3, http.requests.count { it.url.contains("/v1/toys/") })
    }

    @Test fun aBadFileDropsOutOfTheListAndAnUnreachableOneWaits() {
        listing(1, 2)
        http.on({ it.url.contains(idOf(1)) && it.url.contains("/v1/toys/") }) { HttpResponse(200, "not a toy") }
        http.on({ it.url.contains(idOf(2)) && it.url.contains("/v1/toys/") }) { HttpResponse(500, "") }
        val c = controller(); c.reload()
        assertEquals(listOf("toy2"), c.items.map { it.title }); assertEquals(1, c.skipped)
        assertNull(c.items[0].toy)
        http.on({ it.url.contains("/v1/toys/") }) { HttpResponse(200, ToyJson.encode(SAMPLE_TOY)) }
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
        assertEquals(2, http.requests.count { it.url.contains("/v1/toys?") })
    }

    @Test fun aSlowOldSearchCannotOverwriteANewerOne() {
        http.on({ it.url.contains("q=old") }) { HttpResponse(200, rows(1)) }
        http.on({ it.url.contains("q=new") }) { HttpResponse(200, rows(2)) }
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
        assertTrue("installing needs no identity", http.requests.none { it.url.endsWith("/v1/sessions") }); assertEquals(0, asked)
    }

    @Test fun installingFetchesTheFileIfItHasNotArrivedYet() {
        listing(1)
        http.on({ it.url.contains("/v1/toys/") }) { HttpResponse(500, "") }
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
        http.on({ it.url.contains("/v1/toys/") }) { HttpResponse(404, """{"code":"not_found"}""") }
        val d = controller(); d.install(GalleryToy(idOf(9), OTHER, "x", "", ""))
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
        http.on("/v1/toys?", 200, "[" + rowJson(id = idOf(1), title = "Sunrise", author = "ann", kind = "animation") + "]")
        files(ToyJson.encode(animationFile()))
        val store = toys(); val c = controller(store); c.reload()
        c.install(c.items[0])
        assertTrue("nothing went into the Toy builder", store.list().isEmpty())
        val d = savedDesigns.single()
        assertEquals("Sunrise", d.name); assertEquals("ann", d.author); assertEquals(2, d.variantFor(space.linuxct.glyphworks.core.design.PokemonCodename.BELLSPROUT)!!.frames.size)
        assertTrue(space.linuxct.glyphworks.core.design.DesignCodec.validate(d) is space.linuxct.glyphworks.core.design.DesignCodec.Result.Ok)
        assertEquals(R.string.community_msg_installed, c.message!!.res); assertEquals(setOf(idOf(1)), c.installed)
    }

    @Test fun installingAToyStillGoesToTheToyBuilder() {
        http.on("/v1/toys?", 200, "[" + rowJson(id = idOf(1), title = "Dino", kind = "toy") + "]"); files()
        val store = toys(); val c = controller(store); c.reload(); c.install(c.items[0])
        assertEquals(1, store.list().size); assertTrue(savedDesigns.isEmpty()); assertEquals(R.string.community_msg_installed, c.message!!.res)
    }

    @Test fun ifTheDesignCannotBeSavedTheInstallSaysSo() {
        http.on("/v1/toys?", 200, "[" + rowJson(id = idOf(1), kind = "animation") + "]"); files(ToyJson.encode(animationFile()))
        val c = CommunityController(client, auth, toys(), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, true, captcha, true, saveDesign = { false })
        c.reload(); c.install(c.items[0])
        assertEquals(R.string.community_msg_install_failed, c.message!!.res); assertTrue(c.installed.isEmpty())
    }

    @Test fun theFilterRefetchesFromTheTopWithThatKind() {
        listing(1); files()
        val c = controller(); c.reload()
        c.showOnly(CommunityKind.ANIMATION)
        assertEquals(CommunityKind.ANIMATION, c.filter); assertTrue(http.requests.last { it.url.contains("/v1/toys?") }.url.contains("kind=animation"))
        c.loadMore()
        c.showOnly(null); assertFalse(http.requests.last { it.url.contains("/v1/toys?") }.url.contains("kind="))
        val before = http.requests.size; c.showOnly(null); assertEquals("choosing the same filter does nothing", before, http.requests.size)
    }

    @Test fun sharingAnAnimationCarriesItsKindAndChecksYouFirst() {
        signup(); val store = toys()
        http.on({ it.url.endsWith("/v1/toys") && it.method == "POST" }) { HttpResponse(404, "not found") }
        val c = controller(store); var done = false
        c.shareToy("Sunrise", animationFile(), LOCAL_ID, CommunityKind.ANIMATION) { done = true }
        assertEquals(1, asked); assertFalse(done)
        assertEquals("not 'that toy is gone'", R.string.community_err_not_set_up, c.message!!.res)
        assertTrue(http.requests.first { it.url.endsWith("/v1/toys") && it.method == "POST" }.body!!.contains("\"kind\":\"animation\""))
    }

    @Test fun aServerWithoutTheGalleryRouteIsNotAnEmptyGallery() {
        http.on("/v1/toys?", 404, "not found")
        val c = controller(); c.reload()
        assertEquals(R.string.community_err_not_set_up, c.error!!.res)
    }

    // ---- the identity: asked for once, only when it is needed ------------------------------------------------

    @Test fun reportingAsksForTheCheckOnceAndThenNeverAgain() {
        listing(1, 2); files(); signup(); http.on("/reports", 204, "")
        val c = controller(); c.reload()
        c.report(c.items[0], "spam")
        assertEquals(1, asked); assertEquals(R.string.community_msg_reported, c.message!!.res); assertEquals(USER, c.account!!.userId)
        assertTrue(http.requests.first { it.url.endsWith("/v1/sessions") }.body!!.contains(TOKEN))
        c.report(c.items[1], "spam")
        assertEquals("the second action reuses the identity", 1, asked)
        assertEquals(1, http.requests.count { it.url.endsWith("/v1/sessions") })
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
        assertTrue(http.requests.none { it.url.endsWith("/v1/sessions") || it.url.contains("/reports") })
    }

    @Test fun aRefusedCheckIsExplained() {
        listing(1); files()
        http.on("/v1/sessions", 400, """{"code":"captcha"}""")
        val c = controller(); c.reload(); c.report(c.items[0], "spam")
        assertEquals(R.string.community_msg_sign_in_failed, c.message!!.res); assertEquals(listOf<Any>("The verification check was refused."), c.message!!.args)
        assertFalse(c.busy)
    }

    @Test fun aProjectWithoutTurnstileSignsInWithoutAsking() {
        listing(1); files(); signup(); http.on("/reports", 204, "")
        val c = controller(needsCaptcha = false); c.reload(); c.report(c.items[0], "spam")
        assertEquals(0, asked); assertEquals(R.string.community_msg_reported, c.message!!.res)
        assertFalse(http.requests.first { it.url.endsWith("/v1/sessions") }.body!!.contains("captcha"))
    }

    @Test fun reportingTwiceStillClosesTheDialog() {
        listing(1); files(); signedIn(sessions)
        http.on("/reports", 204, "")
        val c = controller(); c.reload()
        var done = 0
        c.report(c.items[0], "spam") { done++ }
        http.on("/reports", 409, """{"code":"already_reported"}""")
        c.report(c.items[0], "spam") { done++ }
        assertEquals(R.string.community_err_already_reported, c.message!!.res); assertEquals(2, done)
        http.on("/reports", 404, """{"code":"not_found"}""")
        c.report(c.items[0], "spam") { done++ }
        assertEquals(R.string.community_err_not_found, c.message!!.res); assertEquals(2, done)
    }

    @Test fun sharingUploadsUnderTheLocalNameAndRefreshesTheList() {
        signedIn(sessions)
        val store = toys(); val id = ToyStore.newId(); store.save(id, "My Dino", SAMPLE_TOY)
        http.allowUpload()
        http.on({ it.url.contains("/v1/toys?") && it.method == "GET" }) { HttpResponse(200, "[]") }
        val c = controller(store); var done = false
        c.share(store.load(id)!!) { done = true }
        assertTrue(done); assertEquals(R.string.community_status_pending, c.message!!.res)
        assertTrue(http.requests.first { it.url.endsWith("/v1/toys") }.body!!.contains("\"title\":\"My Dino\""))
        assertEquals(id, http.requests.first { it.url.endsWith("/v1/toys") }.jsonBody().getValue("source_id").jsonPrimitive.content)
        assertEquals(0, asked)
    }

    @Test fun sharingWithoutAnIdentityAsksForTheCheckFirst() {
        val store = toys(); val id = ToyStore.newId(); store.save(id, "x", SAMPLE_TOY)
        signup()
        http.on({ it.url.endsWith("/v1/toys") && it.method == "POST" }) { HttpResponse(429, """{"code":"limit"}""") }
        val c = controller(store)
        c.share(store.load(id)!!)
        assertEquals(1, asked); assertEquals(R.string.community_err_limit, c.message!!.res); assertFalse(c.busy)
    }

    // ---- usernames ---------------------------------------------------------------------------------------

    @Test fun choosingAUsernameSignsInIfNeededAndShowsTheNameBack() {
        listing(); signup(); http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        val c = controller(); var done = 0; c.reload()
        c.setUsername("Hari_7") { done++ }
        assertEquals("Hari_7", c.username); assertEquals(1, done); assertEquals(R.string.community_msg_username_set, c.message!!.res)
        assertEquals("Hari_7", prefs.getString(PrefKeys.CREATOR_NAME, ""))
        assertEquals("signed in once, for the check", 1, asked)
        assertTrue("the list is read again, so everything shows the new name", http.requests.count { it.url.contains("/v1/toys?") } >= 2)
    }

    @Test fun changingAUsernameOnlyFillsABlankCreatorName() {
        listing(); signedIn(sessions)
        val c = controller()
        prefs.putString(PrefKeys.CREATOR_NAME, " \t")
        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        c.setUsername("hari_7")
        assertEquals("Hari_7", prefs.getString(PrefKeys.CREATOR_NAME, ""))

        prefs.putString(PrefKeys.CREATOR_NAME, "Local Artist")
        http.on("/v1/profile", 200, """{"username":"Bluebird"}""")
        c.setUsername("Bluebird")
        assertEquals("Bluebird", c.username)
        assertEquals("Local Artist", prefs.getString(PrefKeys.CREATOR_NAME, ""))
    }

    @Test fun aTakenNameKeepsTheDialogOpenAndSaysSo() {
        listing(); signedIn(sessions); http.on("/v1/profile", 409, """{"code":"name_taken"}""")
        val c = controller(); var done = 0
        c.setUsername("Taken_1") { done++ }
        assertEquals(0, done); assertNull(c.username); assertEquals(R.string.community_err_name_taken, c.message!!.res)
        assertFalse(prefs.contains(PrefKeys.CREATOR_NAME))
    }

    @Test fun anUnacceptableNameIsExplainedNotBlamedOnTheServer() {
        signedIn(sessions); val c = controller()
        c.setUsername("GlyphWorks")
        assertEquals(R.string.community_err_username_rules, c.message!!.res); assertTrue(http.requests.isEmpty())
    }

    @Test fun yourNameIsLoadedWhenTheTabOpensAndSharesCarryIt() {
        listing(); signedIn(sessions)
        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        http.on({ it.method == "PUT" && it.url.endsWith(fileFor(idOf(1))) }) { HttpResponse(200, rowJson(idOf(1), USER, "Rain", status = "pending", sourceId = LOCAL_ID)) }
        val c = controller(); c.refreshAccount()
        assertEquals("Hari_7", c.username)
        assertEquals("Hari_7", prefs.getString(PrefKeys.CREATOR_NAME, ""))
        c.updateMine(GalleryToy(idOf(1), USER, "Rain", "", ""), "Rain", SAMPLE_TOY.copy(author = "someone else"), LOCAL_ID)
        val file = http.requests.single { it.method == "PUT" }.jsonBody().getValue("toy").toString()
        assertTrue("the file says who made it: $file", file.contains("Hari_7") && !file.contains("someone else"))
    }

    @Test fun anExistingProfileBackfillsOnceAndLeavesLaterClearsAlone() {
        listing(); signedIn(sessions)
        http.on("/v1/profile", 503, "")
        controller().refreshAccount()
        assertFalse(prefs.contains(PrefKeys.CREATOR_NAME))
        http.on("/v1/profile", 200, """{"username":null}""")
        controller().refreshAccount()
        assertFalse(prefs.contains(PrefKeys.CREATOR_NAME))

        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        prefs.putString(PrefKeys.CREATOR_NAME, "")
        controller().refreshAccount()
        assertEquals("Hari_7", prefs.getString(PrefKeys.CREATOR_NAME, ""))
        prefs.putString(PrefKeys.CREATOR_NAME, "")
        controller().refreshAccount()
        assertEquals("", prefs.getString(PrefKeys.CREATOR_NAME, "missing"))
    }

    @Test fun anExistingProfileDoesNotReplaceACreatorName() {
        listing(); signedIn(sessions)
        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        prefs.putString(PrefKeys.CREATOR_NAME, "Local Artist")
        controller().refreshAccount()
        assertEquals("Local Artist", prefs.getString(PrefKeys.CREATOR_NAME, ""))
    }

    @Test fun withoutAnIdentityThereIsNoNameToLoad() {
        listing(); val c = controller(); c.refreshAccount()
        assertNull(c.username); assertTrue(http.requests.none { it.url.contains("/v1/profile") })
    }

    @Test fun anIdentityThatCannotBeRenewedJustNowIsNotReplacedAndSharingSaysTryAgain() {
        sessions.session = CommunitySession("old", "r1", 0, USER)               // long expired
        http.on("/v1/sessions/refresh", 429, """{"code":"limit"}""")
        signup()
        val c = controller(); c.shareToy("Rain", SAMPLE_TOY, LOCAL_ID)
        assertEquals(R.string.community_msg_identity_later, c.message!!.res)
        assertEquals("no check was shown and no new identity made", 0, asked); assertTrue(http.requests.none { it.url.endsWith("/v1/sessions") })
        assertEquals("r1", sessions.session!!.refreshToken)
        assertTrue("and nothing was uploaded", http.requests.none { it.method == "POST" && it.url.endsWith("/v1/toys") })
    }

    @Test fun onlyConfirmedRemovalClosesTheDialogAndRemovesTheItem() {
        signedIn(sessions)
        val mine = rowJson(idOf(1), USER, "toy1")
        http.on("/v1/toys?", 200, "[$mine,${rowJson(idOf(2), title = "toy2")}]")
        files()
        http.on({ it.method == "DELETE" }) { HttpResponse(503, "") }
        val c = controller(); c.reload()
        var closed = 0
        c.deleteMine(c.items.first()) { closed++ }
        assertEquals(0, closed); assertEquals(2, c.items.size); assertEquals(R.string.community_err_server, c.message!!.res)
        http.on({ it.method == "DELETE" }) { HttpResponse(204, "") }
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
