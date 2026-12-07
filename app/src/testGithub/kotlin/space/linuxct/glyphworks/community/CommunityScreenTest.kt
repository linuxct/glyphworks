package space.linuxct.glyphworks.community

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.ui.CommunityScreen
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CommunityScreenTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    /** Waits for [cond], letting work that finishes on background threads reach the screen (waitUntil alone does not). */
    private fun until(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            // frames only tick on virtual time here, so move both clocks on, then let the work land
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(20)
            compose.waitForIdle()
            if (System.currentTimeMillis() > end) fail("the condition was not met within $timeoutMs ms")
            Thread.sleep(10)
        }
    }

    private var activity: org.robolectric.android.controller.ActivityController<ComponentActivity>? = null
    @After fun tearDown() { activity?.pause()?.stop()?.destroy() }

    private val http = FakeHttp()
    private val sessions = MemorySessionStore()
    private val auth = CommunityAuth(CONFIG, http, sessions) { 1_000L }
    private var client = testGalleryClient(CONFIG, http, auth)
    private val store get() = ToyStore(File(tmp.root, "toys"))
    private val gate = CaptchaGate()
    private var checksShown = 0

    private val savedDesigns = ArrayList<space.linuxct.glyphworks.core.design.Design>()

    private fun design(name: String, frames: Int = 2, withArt: Boolean = true) = space.linuxct.glyphworks.core.design.Design(
        id = space.linuxct.glyphworks.core.design.newDesignId(), name = name, createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-01-01T00:00:00Z",
        kind = space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC, loop = true,
        variants = if (!withArt) mapOf("arbok" to space.linuxct.glyphworks.core.design.DesignVariant(listOf(space.linuxct.glyphworks.core.design.DesignFrame(120, "0".repeat(625)))))
        else mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(List(frames) { space.linuxct.glyphworks.core.design.DesignFrame(120, "0".repeat(it) + "2" + "0".repeat(168 - it)) })),
    )

    private fun show(configured: Boolean = true, active: androidx.compose.runtime.MutableState<Boolean> = androidx.compose.runtime.mutableStateOf(true), onInstalled: (Boolean) -> Unit = {}, designs: List<space.linuxct.glyphworks.core.design.Design> = emptyList()): CommunityController {
        val c = CommunityController(client, auth, store, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, configured, gate, needsCaptcha = true, saveDesign = { savedDesigns.add(it); true })
        val a = Robolectric.buildActivity(ComponentActivity::class.java)
        a.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        a.setup()
        a.get().setContent {
            MaterialTheme {
                CommunityScreen(c, store, onInstalled, gate = gate, config = CONFIG, designs = { designs }, active = active.value, captchaDialog = { _, _, onResult ->
                    checksShown++
                    AlertDialog(
                        onDismissRequest = { onResult(null) }, title = { Text("check") }, text = {},
                        confirmButton = { TextButton(onClick = { onResult(TOKEN) }, modifier = Modifier.testTag("check-pass")) { Text("pass") } },
                        dismissButton = { TextButton(onClick = { onResult(null) }, modifier = Modifier.testTag("check-cancel")) { Text("cancel") } },
                    )
                })
            }
        }
        activity = a
        return c
    }

    private fun rows(vararg ids: Int) = ids.joinToString(",", "[", "]") { rowJson(id = idOf(it), title = "Toy $it", user = if (it == 1) USER else OTHER) }
    private fun listing(vararg ids: Int) { http.on("/rest/v1/toys", 200, rows(*ids)); http.on({ it.url.contains("/storage/v1/object/authenticated/") }) { HttpResponse(200, ToyJson.encode(SAMPLE_TOY)) } }

    @Test fun showsGalleryToysAndInstallsInOneTap() {
        listing(2, 3)
        var installed = 0
        show(onInstalled = { installed++ })
        compose.onNodeWithText("Toy 2").assertIsDisplayed(); compose.onNodeWithText("Toy 3").assertIsDisplayed()
        compose.onNodeWithTag("install-${idOf(2)}").performClick(); compose.waitForIdle()
        assertEquals("Toy 2", store.list().single().name)
        compose.onNodeWithTag("install-${idOf(2)}").assertIsNotEnabled()
        assertEquals(1, installed)
        assertEquals("browsing and installing never show the check", 0, checksShown)
    }

    @Test fun anEmptyGalleryAndErrorsAreExplained() {
        http.on("/rest/v1/toys", 200, "[]")
        show(); compose.onNodeWithText("Nothing here yet.").assertIsDisplayed()
    }

    @Test fun anOfflineGalleryOffersARetry() {
        http.offline = true
        show(); compose.onNodeWithTag("community-error").assertIsDisplayed()
        http.offline = false; listing(2)
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Toy 2").assertIsDisplayed()
    }

    @Test fun unconfiguredBuildsSayTheGalleryIsNotSetUp() {
        show(configured = false)
        compose.onNodeWithTag("community-unconfigured").assertIsDisplayed()
        assertTrue(http.requests.isEmpty())
    }

    @Test fun anUnconfiguredBuildStillLetsYouReadThePreviousCodeWithoutSendingIt() {
        val code = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val context: android.content.Context = org.robolectric.RuntimeEnvironment.getApplication()
        context.getSharedPreferences("community_owner", android.content.Context.MODE_PRIVATE)
            .edit().putString("secret", code).commit()
        client = testGalleryClient(CONFIG, http, auth, PrefsOwnerStore(context, CONFIG))
        show(configured = false)
        compose.onNodeWithTag("community-recovery").performClick()
        compose.onNodeWithText(RecoveryCode.display(code)).assertIsDisplayed()
        compose.onNodeWithTag("legacy-recovery-copy").assertIsDisplayed()
        compose.onNodeWithTag("recovery-restore").assertDoesNotExist()
        assertTrue(http.requests.isEmpty())
    }

    @Test fun tappingAToyShowsAStillAndOnlyPreviewRunsIt() {
        listing(2); show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick()
        compose.onNodeWithTag("community-still").assertIsDisplayed()
        compose.onAllNodes(hasTestTag("community-preview")).assertCountEquals(0)          // nothing runs just because a card opened
        compose.onNodeWithTag("detail-preview").performClick()
        compose.onNodeWithTag("community-preview").assertIsDisplayed(); compose.onNodeWithTag("detail-install").assertIsDisplayed()
        compose.onNodeWithTag("detail-report").assertIsDisplayed(); compose.onNodeWithTag("detail-delete").assertDoesNotExist()
    }

    @Test fun aToyWhoseFileHasNotArrivedShowsLoadingAndThenThePreview() {
        http.on("/rest/v1/toys", 200, rows(2))
        http.on({ it.url.contains("/storage/") }) { HttpResponse(500, "") }
        show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick()
        compose.onNodeWithTag("community-loading").assertIsDisplayed()
        http.on({ it.url.contains("/storage/") }) { HttpResponse(200, ToyJson.encode(SAMPLE_TOY)) }
        compose.onNodeWithTag("detail-install").performClick(); compose.waitForIdle()
        assertEquals(1, store.list().size)
    }

    @Test fun reportingWithoutAnIdentityShowsTheCheckAndThenSendsTheReport() {
        listing(2); http.on("/auth/v1/signup", 200, sessionReply()); http.on("/rest/v1/toy_reports", 201, "")
        show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick()
        compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithTag("reason-broken").performClick()
        compose.onNodeWithTag("report-submit").performClick()
        until { compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(http.requests.none { it.url.contains("toy_reports") })      // nothing sent before the check
        compose.onNodeWithTag("check-pass").performClick(); compose.waitForIdle()
        assertTrue(http.requests.first { it.url.contains("/auth/v1/signup") }.body!!.contains(TOKEN))
        assertTrue(http.requests.single { it.url.contains("toy_reports") }.body!!.contains("\"reason\":\"broken\""))
        compose.onNodeWithTag("check-pass").assertDoesNotExist()
    }

    @Test fun backingOutOfTheCheckSendsNothing() {
        listing(2); http.on("/auth/v1/signup", 200, sessionReply())
        show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick(); compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithTag("reason-spam").performClick(); compose.onNodeWithTag("report-submit").performClick()
        until { compose.onAllNodes(hasTestTag("check-cancel")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("check-cancel").performClick(); compose.waitForIdle()
        assertTrue(http.requests.none { it.url.contains("/auth/v1/signup") || it.url.contains("toy_reports") })
    }

    @Test fun withAnIdentityTheCheckIsNeverShownAgain() {
        signedIn(sessions); listing(2); http.on("/rest/v1/toy_reports", 201, "")
        show(); compose.waitForIdle()
        compose.onNodeWithTag("community-verified").assertIsDisplayed()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick(); compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithTag("reason-broken").performClick(); compose.onNodeWithTag("report-submit").performClick(); compose.waitForIdle()
        assertEquals(0, checksShown); assertTrue(http.requests.any { it.url.contains("toy_reports") })
    }

    @Test fun yourOwnToyOffersDeleteNotReport() {
        signedIn(sessions); listing(1)
        show(); compose.waitForIdle()
        compose.onNodeWithTag("gallery-${idOf(1)}").performClick()
        compose.onNodeWithTag("detail-delete").assertIsDisplayed(); compose.onNodeWithTag("detail-report").assertDoesNotExist()
    }

    // ---- the community holds both interactive toys and plain animations ------------------------------------

    private fun mixed() {
        http.on("/rest/v1/toys", 200, "[" + rowJson(id = idOf(1), title = "Dino", kind = "toy") + "," + rowJson(id = idOf(2), title = "Sunrise", kind = "animation") + "]")
        http.on({ it.url.contains("/storage/v1/object/authenticated/") }) { HttpResponse(200, ToyJson.encode(SAMPLE_TOY)) }
    }

    @Test fun eachCardSaysWhetherItIsAToyOrAnAnimation() {
        mixed(); show()
        compose.onNodeWithTag("gallery-${idOf(1)}").assertTextContains("Interactive toy", substring = true)
        compose.onNodeWithTag("gallery-${idOf(2)}").assertTextContains("Animation", substring = true)
    }

    @Test fun theFilterShowsOnlyToysOrOnlyAnimations() {
        mixed(); show()
        compose.onNodeWithTag("filter-animations").performClick(); compose.waitForIdle()
        assertTrue(http.requests.last { it.url.contains("/rest/v1/toys") }.url.contains("kind=eq.animation"))
        compose.onNodeWithTag("filter-toys").performClick(); compose.waitForIdle()
        assertTrue(http.requests.last { it.url.contains("/rest/v1/toys") }.url.contains("kind=eq.toy"))
        compose.onNodeWithTag("filter-all").performClick(); compose.waitForIdle()
        assertFalse(http.requests.last { it.url.contains("/rest/v1/toys") }.url.contains("kind=eq"))
    }

    @Test fun installingAnAnimationPutsADesignInCreate() {
        mixed(); show()
        compose.onNodeWithTag("install-${idOf(2)}").performClick(); compose.waitForIdle()
        assertEquals(1, savedDesigns.size); assertEquals("Sunrise", savedDesigns[0].name); assertTrue(store.list().isEmpty())
        compose.onNodeWithTag("install-${idOf(1)}").performClick(); compose.waitForIdle()
        assertEquals("a toy goes to the Toy builder", 1, store.list().size); assertEquals(1, savedDesigns.size)
    }

    @Test fun anAnimationsPreviewHasNoButtonToPress() {
        mixed(); show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick()
        compose.onNodeWithTag("detail-preview").performClick()
        compose.onNodeWithTag("community-preview").assertIsDisplayed()
        compose.onAllNodes(hasText("Press")).assertCountEquals(0)
        compose.onNodeWithTag("detail-install").performClick(); compose.waitForIdle()
        assertEquals(1, savedDesigns.size)
    }

    @Test fun anUnsetUpServerSaysSoInsteadOfLookingEmpty() {
        http.on("/rest/v1/toys", 404, """{"code":"PGRST205","message":"Could not find the table 'public.toys' in the schema cache"}""")
        show()
        compose.onNodeWithTag("community-error").assertTextContains("isn\u2019t set up on the server yet", substring = true)
    }

    // ---- sharing: from here, for both ---------------------------------------------------------------------------

    private fun pick() {
        compose.onNodeWithTag("community-share").performClick()
        until { compose.onAllNodes(hasText("Share something")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theSharePickerListsYourToysAndYourAnimations() {
        val id = ToyStore.newId(); store.save(id, "Rain", SAMPLE_TOY)
        val sun = design("Sunrise")
        http.on("/rest/v1/toys", 200, "[]")
        show(designs = listOf(sun)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your toys").assertIsDisplayed(); compose.onNodeWithText("Your animations").assertIsDisplayed()
        compose.onNodeWithTag("share-$id").assertIsDisplayed(); compose.onNodeWithTag("share-design-${sun.id}").assertIsDisplayed()
    }

    @Test fun anEmptyPickerSaysWhereToMakeSomething() {
        http.on("/rest/v1/toys", 200, "[]")
        show(); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-none")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aTabBuiltAheadOfTimeNeverContactsTheServerUntilItIsOpened() {
        signedIn(sessions); listing(1); http.on("/rest/v1/profiles", 200, "[]")
        val active = androidx.compose.runtime.mutableStateOf(false)
        show(active = active); compose.waitForIdle()
        assertEquals("built and drawn, still silent", emptyList<String>(), http.requests.map { it.url })
        active.value = true
        until { http.requests.any { it.url.contains("/rest/v1/toys_feed") } }
        until { compose.onAllNodes(hasTestTag("gallery-${idOf(1)}")).fetchSemanticsNodes().isNotEmpty() }
        fun contentRequests() = http.requests.filter { "/rest/v1/toys" in it.url || "/storage/" in it.url }.map { it.url }
        val firstVisit = contentRequests()
        active.value = false; compose.waitForIdle()
        active.value = true; compose.waitForIdle()
        // Reopening may refresh ownership and retry pending deletions, but keeps the loaded page.
        compose.onNodeWithTag("gallery-${idOf(1)}").assertIsDisplayed()
        assertEquals(firstVisit, contentRequests())
    }

    @Test fun theTabShowsTheNameYouChoseOrInvitesYouToChooseOne() {
        listing(); http.on("/rest/v1/profiles", 200, "[]")
        show(); compose.waitForIdle()
        compose.onNodeWithTag("community-username").assertIsDisplayed()
        compose.onNodeWithText("Choose a username").assertIsDisplayed()          // no identity yet: nothing to look up
        assertTrue(http.requests.none { it.url.contains("/profiles") })
    }

    @Test fun onceYouHaveAnIdentityYourNameIsLookedUpAndShownOnTheButton() {
        signedIn(sessions); listing(); http.on("/rest/v1/profiles", 200, """[{"username":"Hari_7"}]""")
        val c = show(); until { c.username == "Hari_7" }
        until { compose.onAllNodes(hasText("Hari_7")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("community-username").assertIsDisplayed()
    }

    @Test fun sharingAToyUploadsItAsAToyAfterOneCheck() {
        val id = ToyStore.newId(); store.save(id, "Rain", SAMPLE_TOY)
        http.on("/rest/v1/toys", 200, "[]"); http.on("/auth/v1/signup", 200, sessionReply())
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { r ->
            val path = Regex("\"path\":\"([^\"]+)\"").find(r.body!!)!!.groupValues[1]
            HttpResponse(201, "[" + rowJson(id = path.substringAfter('/').removeSuffix(".json"), user = USER, title = "Rain", path = path) + "]")
        }
        show(designs = listOf(design("Sunrise"))); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-$id").performClick()
        compose.onNodeWithText("Share \u201cRain\u201d?").assertIsDisplayed()
        assertTrue("nothing is sent until you confirm", http.requests.none { it.method == "POST" })
        compose.onNodeWithTag("share-confirm").performClick()
        until { compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("exactly one check, not two stacked", 1, compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().size)
        compose.onNodeWithTag("check-pass").performClick(); compose.waitForIdle()
        assertTrue(http.requests.last { it.url.endsWith("/rest/v1/toys") && it.method == "POST" }.body!!.contains("\"kind\":\"toy\""))
    }

    @Test fun sharingAnAnimationUploadsItAsAnAnimation() {
        signedIn(sessions)
        val sun = design("Sunrise")
        http.on("/rest/v1/toys", 200, "[]")
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { r ->
            val path = Regex("\"path\":\"([^\"]+)\"").find(r.body!!)!!.groupValues[1]
            HttpResponse(201, "[" + rowJson(id = path.substringAfter('/').removeSuffix(".json"), user = USER, title = "Sunrise", path = path, kind = "animation") + "]")
        }
        show(designs = listOf(sun)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-design-${sun.id}")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-design-${sun.id}").performClick()
        compose.onNodeWithText("Share \u201cSunrise\u201d?").assertIsDisplayed()
        compose.onNodeWithText("Animation").assertIsDisplayed()
        compose.onNodeWithTag("share-confirm").performClick(); compose.waitForIdle()
        val rowBody = http.requests.last { it.url.endsWith("/rest/v1/toys") && it.method == "POST" }.body!!
        assertTrue(rowBody.contains("\"kind\":\"animation\"")); assertTrue(rowBody.contains("\"title\":\"Sunrise\""))
        val file = http.requests.last { it.url.contains("/storage/") && it.method == "POST" }.body!!
        assertTrue("the file is a toy file the community can run", ToyJson.decode(file) is ToyJson.Result.Ok)
    }

    @Test fun anAnimationWithNo13x13ArtworkIsNotOfferedAConfirmation() {
        val phone3Only = design("Big", withArt = false)
        http.on("/rest/v1/toys", 200, "[]")
        show(designs = listOf(phone3Only)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-design-${phone3Only.id}")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-design-${phone3Only.id}").performClick(); compose.waitForIdle()
        compose.onAllNodes(hasTestTag("share-confirm")).assertCountEquals(0)
    }

    @Test fun aLongAnimationSaysHowManyFramesHadToGo() {
        signedIn(sessions)
        val long = design("Long", frames = 120).let { d ->
            d.copy(levels = listOf(0, 1000, 4095), variants = mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(
                List(120) { i -> space.linuxct.glyphworks.core.design.DesignFrame(100, String(CharArray(169) { c -> if ((c + i) % 2 == 0) '2' else '1' })) })))
        }
        http.on("/rest/v1/toys", 200, "[]")
        show(designs = listOf(long)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-design-${long.id}")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-design-${long.id}").performClick()
        compose.onNodeWithTag("share-note").assertIsDisplayed()
    }

    @Test fun searchWaitsForAPauseInTyping() {
        listing(2)
        show(); compose.waitForIdle()
        val before = http.requests.size
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("community-search").performTextInput("din")
        compose.mainClock.advanceTimeBy(200); assertEquals(before, http.requests.size)
        compose.mainClock.advanceTimeBy(400)
        compose.mainClock.autoAdvance = true; compose.waitForIdle()
        assertTrue(http.requests.last { it.url.contains("/rest/v1/toys") }.url.contains("title=ilike.*din*"))
    }
}
