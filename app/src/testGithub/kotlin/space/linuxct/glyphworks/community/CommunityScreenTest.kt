package space.linuxct.glyphworks.community

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import space.linuxct.glyphworks.R
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.serialization.json.jsonPrimitive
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
import space.linuxct.glyphworks.ui.MainTabHeader
import space.linuxct.glyphworks.ui.theme.LocalLucent
import space.linuxct.glyphworks.ui.theme.lucentColorScheme
import space.linuxct.glyphworks.ui.CommunityTabState
import space.linuxct.glyphworks.ui.animationPreviewToy
import space.linuxct.glyphworks.ui.CREATE_TAB_INDEX
import space.linuxct.glyphworks.ui.FloatingNavBar
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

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
    private val client = testGalleryClient(CONFIG, http, auth)
    init { http.on("/v1/toys/mine", 200, "[]") }
    private val store get() = ToyStore(File(tmp.root, "toys"))
    private val gate = CaptchaGate()
    private lateinit var page: CommunityTabState
    private var checksShown = 0

    private val savedDesigns = ArrayList<space.linuxct.glyphworks.core.design.Design>()

    private fun design(name: String, frames: Int = 2, withArt: Boolean = true) = space.linuxct.glyphworks.core.design.Design(
        id = space.linuxct.glyphworks.core.design.newDesignId(), name = name, createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-01-01T00:00:00Z",
        kind = space.linuxct.glyphworks.core.design.DesignKind.DYNAMIC, loop = true,
        variants = if (!withArt) mapOf("arbok" to space.linuxct.glyphworks.core.design.DesignVariant(listOf(space.linuxct.glyphworks.core.design.DesignFrame(120, "0".repeat(625)))))
        else mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(List(frames) { space.linuxct.glyphworks.core.design.DesignFrame(120, "0".repeat(it) + "2" + "0".repeat(168 - it)) })),
    )

    @OptIn(ExperimentalMaterial3Api::class)
    private fun show(
        configured: Boolean = true,
        active: androidx.compose.runtime.MutableState<Boolean> = androidx.compose.runtime.mutableStateOf(true),
        onInstalled: () -> Unit = {},
        designs: List<space.linuxct.glyphworks.core.design.Design> = emptyList(),
        withFab: Boolean = false,
        withPager: Boolean = false,
        dark: Boolean = false,
        io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
        pageArtwork: Modifier = Modifier,
        lucentHeader: () -> Boolean = { false },
    ): CommunityController {
        val c = CommunityController(client, auth, store, CoroutineScope(Dispatchers.Unconfined), io, configured, gate, needsCaptcha = true, saveDesign = { savedDesigns.add(it); true })
        val a = Robolectric.buildActivity(ComponentActivity::class.java)
        a.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        a.setup()
        page = CommunityTabState(c, store, gate, CONFIG, { designs }, { id -> designs.find { it.id == id } }) { _, _, onResult ->
            checksShown++
            AlertDialog(
                onDismissRequest = { onResult(null) }, title = { Text("check") }, text = {},
                confirmButton = { TextButton(onClick = { onResult(TOKEN) }, modifier = Modifier.testTag("check-pass")) { Text("pass") } },
                dismissButton = { TextButton(onClick = { onResult(null) }, modifier = Modifier.testTag("check-cancel")) { Text("cancel") } },
            )
        }
        a.get().setContent {
            MaterialTheme(colorScheme = lucentColorScheme(dark)) {
                PageBackdrop(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
                    val listState = rememberLazyListState()
                    val pager = if (withPager) rememberPagerState(initialPage = 1) { 3 } else null
                    Column(pageArtwork.nestedScroll(bar.nestedScrollConnection)) {
                        CompositionLocalProvider(LocalLucent provides lucentHeader()) {
                            when (pager?.currentPage) {
                                0 -> MainTabHeader(R.string.create_title, bar)
                                2 -> MainTabHeader(R.string.settings, bar)
                                else -> MainTabHeader(R.string.community_title, bar) { page.ProfileAction() }
                            }
                        }
                        if (pager != null) {
                            HorizontalPager(pager, Modifier.weight(1f).fillMaxSize(), beyondViewportPageCount = 2) { index ->
                                if (index == 1) page.Content(active.value, onInstalled, Modifier.fillMaxSize(), listState)
                                else Text(if (index == 0) "Previous page" else "Next page", Modifier.fillMaxSize())
                            }
                        } else page.Content(active.value, onInstalled, Modifier.weight(1f), listState)
                    }
                    if (withFab) {
                        val community = CREATE_TAB_INDEX + 1
                        FloatingNavBar(selected = community, position = { community.toFloat() }, fabVisible = true,
                            onFabClick = { page.upload() }, onSelect = {}, onPillHeight = {}, modifier = Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        activity = a
        return c
    }

    @Test fun communityTitleMatchesOtherTabsWhenExpandedAndCollapsed() {
        listing(*(1..18).toList().toIntArray())
        val lucent = androidx.compose.runtime.mutableStateOf(false)
        show(withPager = true, lucentHeader = { lucent.value })
        val list = compose.onNodeWithTag("community-list")
        val title = compose.onNodeWithText("Community")
        val standardTitle = title.getUnclippedBoundsInRoot()
        val avatar = compose.onNodeWithTag("community-profile")
        val standardAvatar = avatar.getUnclippedBoundsInRoot()
        compose.runOnIdle { lucent.value = true }
        val expanded = title.getUnclippedBoundsInRoot()
        val expandedAvatar = avatar.getUnclippedBoundsInRoot()
        val titleRise = standardTitle.top - expanded.top
        assertTrue("Expanded Lucent title rose $titleRise", titleRise in 32.dp..36.dp)
        assertEquals(standardAvatar, expandedAvatar)
        assertTrue(expandedAvatar.bottom <= expanded.top)
        assertTrue(expandedAvatar.left > expanded.right)
        list.performTouchInput { swipeRight() }
        val otherExpanded = compose.onNodeWithText("Your toys and designs").getUnclippedBoundsInRoot()
        assertEquals(otherExpanded.left, expanded.left)
        assertEquals(otherExpanded.top, expanded.top)
        compose.onNodeWithText("Previous page").performTouchInput { swipeLeft() }
        list.performTouchInput { swipeUp() }
        val collapsed = title.getUnclippedBoundsInRoot()
        assertTrue(collapsed.top < expanded.top)
        val collapsedAvatar = avatar.getUnclippedBoundsInRoot()
        assertEquals(expandedAvatar, collapsedAvatar)
        assertTrue((collapsedAvatar.top + collapsedAvatar.bottom) / 2 in collapsed.top..collapsed.bottom)
        capture(compose.onRoot(), "collapsed-community")
        list.performTouchInput { swipeLeft() }
        val otherCollapsed = compose.onNodeWithText("Settings").getUnclippedBoundsInRoot()
        assertEquals(otherCollapsed.left, collapsed.left)
        assertEquals(otherCollapsed.top, collapsed.top)
    }

    private fun SemanticsNodeInteraction.dragVertically(distance: Dp) = performTouchInput {
        swipe(center, center + Offset(0f, distance.toPx()), durationMillis = 600)
    }

    @Test fun verticalDragsFromFiltersAndSearchMoveTheTitleAndGallery() {
        listing(*(1..18).toList().toIntArray())
        show(withPager = true)
        val filter = compose.onNodeWithTag("filter-toys")
        val toggle = compose.onNodeWithTag("community-search-toggle")
        val search = compose.onNodeWithTag("community-search")
        val title = compose.onNodeWithText("Community")
        val list = compose.onNodeWithTag("community-list")
        val card = compose.onNodeWithTag("gallery-${idOf(4)}")
        fun cardOffset() = card.getUnclippedBoundsInRoot().top - list.getUnclippedBoundsInRoot().top
        val expanded = title.getUnclippedBoundsInRoot().top
        val initialOffset = cardOffset()
        val requests = http.requests.count { "/v1/toys?" in it.url }

        filter.dragVertically((-120).dp)
        assertTrue(title.getUnclippedBoundsInRoot().top < expanded)
        val afterFilter = cardOffset()
        toggle.performClick()
        filter.assertDoesNotExist()
        search.dragVertically((-110).dp)
        assertTrue(cardOffset() < afterFilter)
        toggle.performClick()
        search.assertDoesNotExist()
        filter.dragVertically(420.dp)
        assertEquals(initialOffset, cardOffset())
        assertEquals(expanded, title.getUnclippedBoundsInRoot().top)
        assertEquals(requests, http.requests.count { "/v1/toys?" in it.url })
    }

    private fun rows(vararg ids: Int) = ids.joinToString(",", "[", "]") { rowJson(id = idOf(it), title = "Toy $it", user = if (it == 1) USER else OTHER) }
    private fun listing(vararg ids: Int) {
        http.on("/v1/toys?", 200, rows(*ids))
        ids.forEach { http.on(fileFor(idOf(it)), 200, ToyJson.encode(SAMPLE_TOY)) }
    }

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

    @Test fun anEmptyGalleryIsOnlyAnnouncedAfterTheCurrentRequestFinishes() {
        listing()
        val active = androidx.compose.runtime.mutableStateOf(false)
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val controller = show(active = active, io = io)
        val empty = compose.onNodeWithText("Nothing here yet.")
        val skeletons = compose.onAllNodesWithTag("community-skeleton")
        empty.assertDoesNotExist()
        assertTrue(http.requests.isEmpty())
        compose.runOnIdle { active.value = true }
        skeletons.assertCountEquals(4)
        empty.assertDoesNotExist()

        compose.runOnIdle { io.scheduler.runCurrent() }
        empty.assertIsDisplayed()
        skeletons.assertCountEquals(0)
        assertEmptyMessageCentered()
        capture(compose.onRoot(), "empty-gallery-light")

        compose.onNodeWithTag("filter-toys").performClick()
        skeletons.assertCountEquals(4)
        empty.assertDoesNotExist()
        compose.runOnIdle { io.scheduler.runCurrent() }
        empty.assertIsDisplayed()

        compose.runOnIdle { controller.refresh() }
        empty.assertDoesNotExist()
        compose.runOnIdle { io.scheduler.runCurrent() }
        empty.assertIsDisplayed()
    }

    @Test fun anEmptyDarkGalleryCentersItsMessage() {
        listing()
        show(dark = true)
        assertEmptyMessageCentered()
        capture(compose.onRoot(), "empty-gallery-dark")
    }

    private fun assertEmptyMessageCentered() {
        val text = compose.onNodeWithText("Nothing here yet.").assertIsDisplayed().getUnclippedBoundsInRoot()
        val window = compose.onRoot().getUnclippedBoundsInRoot()
        assertEquals((window.left + window.right).value, (text.left + text.right).value, 1f)
        assertEquals((window.top + window.bottom).value, (text.top + text.bottom).value, 1f)
    }

    @Test fun unreadableResultsAreNotAnEmptyGallery() {
        listing(2)
        http.on(fileFor(idOf(2)), 200, "not a toy")
        show()
        compose.onNodeWithText("couldn’t be read", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Nothing here yet.").assertDoesNotExist()
    }

    @Test fun anOfflineGalleryOffersARetry() {
        http.offline = true
        show(); compose.onNodeWithTag("community-error").assertIsDisplayed()
        compose.onNodeWithTag("filter-all").assertIsDisplayed()
        compose.onNodeWithTag("filter-toys").assertIsDisplayed()
        compose.onNodeWithTag("filter-animations").assertIsDisplayed()
        http.offline = false; listing(2)
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText("Toy 2").assertIsDisplayed()
    }

    @Test fun unconfiguredBuildsSayTheGalleryIsNotSetUp() {
        show(configured = false)
        compose.onNodeWithTag("community-unconfigured").assertIsDisplayed()
        compose.onNodeWithTag("filter-all").assertDoesNotExist()
        compose.onNodeWithTag("filter-toys").assertDoesNotExist()
        compose.onNodeWithTag("filter-animations").assertDoesNotExist()
        assertTrue(http.requests.isEmpty())
    }

    @Test fun openingAToyStartsItsInteractivePreviewOnlyWhileViewingIt() {
        listing(2)
        val active = androidx.compose.runtime.mutableStateOf(true)
        val id = idOf(2)
        val toy = SAMPLE_TOY.copy(code = "def on_press():\n x=1/0")
        http.on(fileFor(id), 200, ToyJson.encode(toy))
        show(active = active)
        compose.onNodeWithTag("community-preview").assertDoesNotExist()
        compose.onNodeWithTag("gallery-$id").performClick()
        compose.onNodeWithTag("community-preview").assertIsDisplayed()
        compose.onNodeWithText("Press").performClick()
        until { compose.onAllNodes(hasText("division by zero", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        activity!!.pause().resume()
        compose.onNodeWithText("Press").assertIsDisplayed()
        compose.onNodeWithText("division by zero", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Restart").assertIsDisplayed()
        compose.onNodeWithTag("detail-install").assertIsDisplayed()
        compose.onNodeWithTag("detail-report").assertIsDisplayed(); compose.onNodeWithTag("detail-delete").assertDoesNotExist()
        compose.runOnIdle { active.value = false }
        compose.onNodeWithTag("community-preview").assertDoesNotExist()
        compose.runOnIdle { active.value = true }
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithTag("community-preview").assertDoesNotExist()
        assertTrue(store.list().isEmpty())
    }

    @Test fun aLoadingToyKeepsTheDialogInPlaceWhenThePreviewStarts() = checkStableDetailDialog("toy")

    @Test fun aLoadingAnimationKeepsTheDialogInPlaceWhenThePreviewStarts() = checkStableDetailDialog("animation")

    private fun checkStableDetailDialog(kind: String) {
        val id = idOf(2)
        http.on("/v1/toys?", 200, "[${rowJson(id = id, title = "Delayed preview", kind = kind)}]")
        http.on({ it.url.contains("/v1/toys/") }) { HttpResponse(500, "") }
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        show(io = io)
        compose.runOnIdle { io.scheduler.runCurrent() }
        http.on(fileFor(id), 200, ToyJson.encode(SAMPLE_TOY))
        compose.onNodeWithTag("gallery-$id").performClick()
        val loading = compose.onNodeWithTag("community-loading").assertIsDisplayed()
        val title = compose.onNode(hasText("Delayed preview") and hasAnyAncestor(isDialog()))
        val install = compose.onNodeWithTag("detail-install")
        val report = compose.onNodeWithTag("detail-report")
        val close = compose.onNodeWithText("Close")
        assertTrue(report.getUnclippedBoundsInRoot().right <= close.getUnclippedBoundsInRoot().left)
        assertTrue(close.getUnclippedBoundsInRoot().right <= install.getUnclippedBoundsInRoot().left)
        val titleWhileLoading = title.fetchSemanticsNode().positionOnScreen
        val installWhileLoading = install.fetchSemanticsNode().positionOnScreen
        capture(compose.onNode(isDialog()), "$kind-detail-loading")
        compose.runOnIdle { io.scheduler.runCurrent() }
        loading.assertDoesNotExist()
        compose.onNodeWithTag("community-preview").assertIsDisplayed()
        assertEquals(titleWhileLoading, title.fetchSemanticsNode().positionOnScreen)
        assertEquals(installWhileLoading, install.fetchSemanticsNode().positionOnScreen)
        capture(compose.onNode(isDialog()), "$kind-detail-loaded")
        if (kind == "toy") compose.onNodeWithText("Press").assertIsDisplayed()
        else compose.onNodeWithText("Press").assertDoesNotExist()
        assertTrue(store.list().isEmpty())
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-notnight-xhdpi", fontScale = 1.6f)
    fun longAnimationTitleAndActionsStayReachableOnASmallPhone() {
        val id = idOf(2)
        val title = "A long walk through the city after sunset"
        http.on("/v1/toys?", 200, "[${rowJson(id = id, title = title, kind = "animation")}]")
        http.on(fileFor(id), 200, ToyJson.encode(SAMPLE_TOY))
        show()
        val entry = compose.onNodeWithTag("gallery-$id")
        val install = compose.onNodeWithTag("install-$id")
        assertTrue(entry.getUnclippedBoundsInRoot().bottom <= install.getUnclippedBoundsInRoot().top)
        compose.onNodeWithTag("filter-animations").assertContentDescriptionEquals("Animations").performClick().assertIsSelected()
        capture(compose.onRoot(), "gallery-large-text")
        entry.performTouchInput { click(Offset(5.dp.toPx(), centerY)) }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(title) and hasAnyAncestor(isDialog())).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse("The full title must be readable in detail", layouts.single().hasVisualOverflow)
        compose.onNodeWithText("Restart").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("detail-install").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        capture(compose.onNode(isDialog()), "animation-actions-large-text")
        compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithText("Report this animation").assertIsDisplayed()
        compose.onNodeWithTag("reason-other").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("report-submit").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(savedDesigns.isEmpty())
        assertTrue(http.requests.none { it.method == "POST" })
    }

    @Test fun reportingWithoutAnIdentityShowsTheCheckAndThenSendsTheReport() {
        listing(2); http.allowSignup(); http.on("/reports", 204, "")
        show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick()
        compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithTag("reason-broken").performClick()
        compose.onNodeWithTag("report-submit").performClick()
        until { compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(http.requests.none { it.url.contains("/reports") })      // nothing sent before the check
        compose.onNodeWithTag("check-pass").performClick(); compose.waitForIdle()
        assertTrue(http.requests.first { it.url.endsWith("/v1/sessions") }.body!!.contains(TOKEN))
        assertTrue(http.requests.single { it.url.contains("/reports") }.body!!.contains("\"reason\":\"broken\""))
        compose.onNodeWithTag("check-pass").assertDoesNotExist()
    }

    @Test fun backingOutOfTheCheckSendsNothing() {
        listing(2); http.allowSignup()
        show()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick(); compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithTag("reason-spam").performClick(); compose.onNodeWithTag("report-submit").performClick()
        until { compose.onAllNodes(hasTestTag("check-cancel")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("report-submit").assertDoesNotExist()
        compose.onNodeWithTag("detail-report").assertDoesNotExist()
        compose.onNodeWithTag("check-cancel").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("report-submit").assertIsEnabled()
        assertTrue(http.requests.none { it.url.endsWith("/v1/sessions") || it.url.contains("/reports") })
    }

    @Test fun withAnIdentityTheCheckIsNeverShownAgain() {
        signedIn(sessions); listing(2); http.on("/reports", 204, "")
        show(); compose.waitForIdle()
        compose.onNodeWithTag("gallery-${idOf(2)}").performClick(); compose.onNodeWithTag("detail-report").performClick()
        compose.onNodeWithTag("reason-broken").performClick(); compose.onNodeWithTag("report-submit").performClick(); compose.waitForIdle()
        assertEquals(0, checksShown); assertTrue(http.requests.any { it.url.contains("/reports") })
    }

    @Test fun yourOwnToyOffersDeleteNotReport() {
        signedIn(sessions); listing(1)
        show(); compose.waitForIdle()
        compose.onNodeWithTag("gallery-${idOf(1)}").performClick()
        compose.onNodeWithTag("detail-delete").assertIsDisplayed(); compose.onNodeWithTag("detail-report").assertDoesNotExist()
    }

    @Test fun hiddenSubmissionCanBeReplacedAndDeletedWithoutDownloadingIt() {
        signedIn(sessions)
        val id = idOf(3)
        val local = ToyStore.newId()
        store.save(local, "Replacement", SAMPLE_TOY)
        listing()
        var mine = rowJson(id, USER, "Old title", status = "hidden")
        http.on({ "/v1/toys/mine" in it.url }) { HttpResponse(200, if (mine.isEmpty()) "[]" else "[$mine]") }
        http.on({ it.url.endsWith(fileFor(id)) && it.method == "PUT" }) {
            mine = rowJson(id, USER, it.jsonBody().getValue("title").jsonPrimitive.content, status = "pending", sourceId = local)
            HttpResponse(200, mine)
        }
        http.on({ it.url.endsWith(fileFor(id)) && it.method == "DELETE" }) { mine = ""; HttpResponse(204, "") }
        show()
        compose.onNodeWithTag("community-profile").performClick()
        compose.onNodeWithText("“Old title” is hidden. It isn’t public.").assertIsDisplayed()
        compose.onNodeWithText("Install").assertDoesNotExist()
        compose.onNodeWithText("Preview").assertDoesNotExist()
        compose.onNodeWithText("Replace mine").performClick()
        until { compose.onAllNodes(hasTestTag("share-$local")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-$local").performClick()
        awaitTag("share-update")
        compose.onNodeWithTag("share-confirm").assertDoesNotExist()
        compose.onNodeWithTag("share-update").performClick()
        compose.onNodeWithTag("community-profile").performClick()
        compose.onNodeWithText("“Replacement” is pending review. It isn’t public.").assertIsDisplayed()
        compose.onNodeWithText("Delete from community").performClick()
        compose.onNodeWithText("“Replacement” is pending review. It isn’t public.").assertDoesNotExist()
        compose.onNodeWithText("Close").performClick()
        pick()
        awaitTag("share-$local")
        compose.onNodeWithTag("share-$local").assertIsEnabled()
        assertEquals(listOf("PUT", "DELETE"), http.requests.filter { it.url.endsWith(fileFor(id)) }.map { it.method })
    }

    // ---- the community holds both interactive toys and plain animations ------------------------------------

    private fun mixed() {
        http.on("/v1/toys?", 200, "[" + rowJson(id = idOf(1), title = "Dino", kind = "toy") + "," + rowJson(id = idOf(2), title = "Sunrise", kind = "animation") + "]")
        http.on({ it.url.contains("/v1/toys/") }) { HttpResponse(200, ToyJson.encode(SAMPLE_TOY)) }
    }

    @Test fun eachCardSaysWhetherItIsAToyOrAnAnimation() {
        mixed(); show()
        compose.onNodeWithTag("gallery-${idOf(1)}").assertTextContains("Interactive toy", substring = true)
        compose.onNodeWithTag("gallery-${idOf(2)}").assertTextContains("Animation", substring = true)
    }

    @Test fun theFilterShowsOnlyToysOrOnlyAnimations() {
        mixed()
        http.on("kind=toy", 200, "[${rowJson(id = idOf(1), title = "Dino")}]")
        http.on("kind=animation", 200, "[${rowJson(id = idOf(2), title = "Sunrise", kind = "animation")}]")
        show()
        val all = compose.onNodeWithTag("filter-all")
        val toys = compose.onNodeWithTag("filter-toys")
        val animations = compose.onNodeWithTag("filter-animations")
        val toy = compose.onNodeWithTag("gallery-${idOf(1)}")
        val animation = compose.onNodeWithTag("gallery-${idOf(2)}")

        all.assertIsSelected()
        animations.assertIsNotSelected().performTouchInput { click() }
        animations.assertIsSelected()
        all.assertIsNotSelected()
        toy.assertDoesNotExist()
        animation.assertIsDisplayed()

        toys.assertIsNotSelected().performClick()
        toys.assertIsSelected()
        animations.assertIsNotSelected()
        animation.assertDoesNotExist()
        toy.assertIsDisplayed()

        all.performClick()
        all.assertIsSelected()
        toys.assertIsNotSelected()
        toy.assertIsDisplayed()
        animation.assertIsDisplayed()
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
        compose.onNodeWithTag("community-preview").assertIsDisplayed()
        compose.onNodeWithText("Restart").assertIsDisplayed()
        compose.onAllNodes(hasText("Press")).assertCountEquals(0)
        compose.onNodeWithTag("detail-install").performClick(); compose.waitForIdle()
        assertEquals(1, savedDesigns.size)
    }

    @Test fun playOnceAnimationPreviewAdvancesWithoutAKeyPress() {
        val design = design("Sunrise").copy(keyMode = space.linuxct.glyphworks.core.design.KeyMode.PLAY_ONCE)
        val exported = (ToyImport.fromDesign(design) as ToyImport.Result.Ok).toy
        var now = 0L
        val preview = ToyRuntime(animationPreviewToy(exported), ToyClock { now })
        preview.start()
        assertArrayEquals(exported.framedata.getValue("f1").toBuffer(), preview.render())
        now = 120
        preview.advance()
        assertArrayEquals(exported.framedata.getValue("f2").toBuffer(), preview.render())
    }

    @Test fun anUnsetUpServerSaysSoInsteadOfLookingEmpty() {
        http.on("/v1/toys?", 404, "not found")
        show()
        compose.onNodeWithTag("community-error").assertTextContains("Check the gallery URL", substring = true)
    }

    // ---- sharing: from here, for both ---------------------------------------------------------------------------

    private fun awaitTag(tag: String) {
        until { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun pick() {
        compose.runOnIdle { page.upload() }
        until { compose.onAllNodes(hasText("Upload to community")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun capture(node: SemanticsNodeInteraction, name: String) {
        val image = node.captureToImage().asAndroidBitmap()
        val file = File("build/reports/community/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun uploadFabOpensStillPickerAndMatchesSourcesNotTitles() {
        signedIn(sessions)
        listing(1)
        val first = ToyStore.newId()
        val second = ToyStore.newId()
        val toy = SAMPLE_TOY.copy(framedata = mapOf("a" to ToyFrame((64..104).toList())))
        store.save(first, "Morning", toy)
        store.save(second, "Morning", toy)
        val shared = rowJson(idOf(7), USER, "Before renaming", status = "pending", sourceId = first)
        http.on("/v1/toys/mine", 200, "[$shared]")
        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        // The real nav FAB animates continuously. Step its frames explicitly.
        compose.mainClock.autoAdvance = false
        show(withFab = true)
        until { compose.onAllNodes(hasContentDescription("Upload to community")).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(800)
        capture(compose.onRoot(), "browser")
        compose.onNodeWithContentDescription("Upload to community").performClick()
        awaitTag("share-$first")
        compose.onNodeWithTag("share-$first").assertTextContains("Uploaded").assertIsNotEnabled()
        compose.onNodeWithTag("share-$second").assertTextContains("Upload").assertIsEnabled()
        val disc = compose.onNodeWithTag("toy-still-$first").captureToImage().asAndroidBitmap()
        val center = (disc.height / 2 - 2)..(disc.height / 2 + 2)
        assertTrue("The stored frame should light the center of the picker thumbnail",
            center.any { y -> center.any { x -> android.graphics.Color.red(disc.getPixel(x, y)) > 200 } })
        val lastSource = maxOf(
            compose.onNodeWithTag("share-$first").getUnclippedBoundsInRoot().bottom,
            compose.onNodeWithTag("share-$second").getUnclippedBoundsInRoot().bottom,
        )
        val cancel = compose.onNodeWithText("Cancel").getUnclippedBoundsInRoot()
        assertTrue("A short picker should end beside its choices", cancel.top - lastSource < (cancel.bottom - cancel.top) * 2)
        capture(compose.onNode(isDialog()), "picker")
        compose.onNodeWithText("Cancel").performClick()
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithTag("community-profile").assertTextContains("H").performClick()
        awaitTag("community-submissions")
        compose.onNodeWithText("“Before renaming” is pending review. It isn’t public.").assertIsDisplayed()
        capture(compose.onNode(isDialog()), "profile")
    }

    @Test fun checkingOrUnavailableOwnershipDisablesPickerUntilRetry() {
        signedIn(sessions)
        val id = ToyStore.newId()
        store.save(id, "Rain", SAMPLE_TOY)
        listing()
        val release = java.util.concurrent.CountDownLatch(1)
        http.on({ "/v1/toys/mine" in it.url }) {
            release.await(10, java.util.concurrent.TimeUnit.SECONDS)
            HttpResponse(503, "{}")
        }
        show(active = androidx.compose.runtime.mutableStateOf(false), io = Dispatchers.IO)
        try {
            pick(); awaitTag("share-$id")
            compose.onNodeWithTag("share-$id").assertIsNotEnabled()
            compose.onNodeWithText("Checking your submissions…").assertIsDisplayed()
        } finally { release.countDown() }
        until { compose.onAllNodes(hasText("Try again")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-$id").assertIsNotEnabled()
        http.on("/v1/toys/mine", 200, "[]")
        compose.onNodeWithText("Try again").performClick()
        until { compose.onAllNodes(hasTestTag("share-$id") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-$id").assertIsEnabled()
    }

    @Test fun directLibraryUploadChecksOwnershipAndOnlyOffersReplacementForTheOriginalDesign() {
        signedIn(sessions)
        listing()
        val local = design("New name")
        http.on("/v1/toys/mine", 503, "{}")
        show(designs = listOf(local))
        compose.runOnIdle { page.upload(local.id, false) }
        awaitTag("share-confirm")
        compose.onNodeWithTag("share-confirm").assertIsNotEnabled()
        val shared = rowJson(idOf(7), USER, "Old name", kind = "animation", status = "pending", sourceId = local.id)
        http.on("/v1/toys/mine", 200, "[$shared]")
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithTag("share-update").assertIsEnabled()
        compose.onNodeWithTag("share-confirm").assertDoesNotExist()
        compose.onNodeWithText("Upload to community").assertDoesNotExist()
        assertTrue(http.requests.none { it.method == "POST" || it.method == "PUT" })
    }

    @Test fun theSharePickerListsYourToysAndYourAnimations() {
        val id = ToyStore.newId(); store.save(id, "Rain", SAMPLE_TOY)
        val sun = design("Sunrise")
        http.on("/v1/toys?", 200, "[]")
        show(designs = listOf(sun)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Your toys").assertIsDisplayed(); compose.onNodeWithText("Your animations").assertIsDisplayed()
        compose.onNodeWithTag("share-$id").assertIsDisplayed(); compose.onNodeWithTag("share-design-${sun.id}").assertIsDisplayed()
    }

    @Test fun anEmptyPickerSaysWhereToMakeSomething() {
        http.on("/v1/toys?", 200, "[]")
        show(); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-none")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aTabBuiltAheadOfTimeNeverContactsTheServerUntilItIsOpened() {
        signedIn(sessions); listing(1); http.on("/v1/profile", 200, """{"username":null}""")
        val active = androidx.compose.runtime.mutableStateOf(false)
        show(active = active); compose.waitForIdle()
        assertEquals("built and drawn, still silent", emptyList<String>(), http.requests.map { it.url })
        active.value = true
        until { http.requests.any { it.url.contains("/v1/toys?") } }
        until { compose.onAllNodes(hasTestTag("gallery-${idOf(1)}")).fetchSemanticsNodes().isNotEmpty() }
        fun contentRequests() = http.requests.filter { "/v1/toys" in it.url }.map { it.url }
        val firstVisit = contentRequests()
        active.value = false; compose.waitForIdle()
        active.value = true; compose.waitForIdle()
        // Reopening may refresh ownership, but keeps the loaded page.
        compose.onNodeWithTag("gallery-${idOf(1)}").assertIsDisplayed()
        assertEquals(firstVisit, contentRequests())
    }

    @Test fun theTabShowsTheNameYouChoseOrInvitesYouToChooseOne() {
        listing(); http.on("/v1/profile", 200, """{"username":null}""")
        show(); compose.waitForIdle()
        compose.onNodeWithTag("community-username").assertDoesNotExist()
        compose.onNodeWithTag("community-profile").performClick()
        compose.onNodeWithTag("community-username").assertIsDisplayed()
            .assertContentDescriptionEquals("Choose a username").performClick()
        compose.onNodeWithTag("username-field").assertIsDisplayed()
        assertTrue(http.requests.none { it.url.contains("/v1/profile") })
    }

    @Test fun profileShowsInitialAndOpensTheUsernameAndRecoveryActions() {
        signedIn(sessions); listing(); http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        val c = show(); until { c.username == "Hari_7" }
        compose.onNodeWithTag("community-profile").assertTextContains("H").performClick()
        compose.onNodeWithText("Hari_7").assertIsDisplayed()
        compose.onNodeWithTag("community-username").assertContentDescriptionEquals("Change username").performClick()
        compose.onNodeWithTag("username-field").assertTextContains("Hari_7")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("community-recovery").assertContentDescriptionEquals("Recovery code").performClick()
        compose.onNodeWithTag("recovery-code").assertIsDisplayed()
        val code = compose.onNodeWithTag("recovery-code").getUnclippedBoundsInRoot()
        val copy = compose.onNodeWithTag("recovery-copy")
            .assertIsDisplayed().assertContentDescriptionEquals("Copy code").assertHasClickAction()
            .getUnclippedBoundsInRoot()
        assertTrue(code.right <= copy.left)
        assertEquals((code.top.value + code.bottom.value) / 2f, (copy.top.value + copy.bottom.value) / 2f, 1f)
    }

    @Test
    @Config(qualifiers = "en-w360dp-h640dp-night-xhdpi", fontScale = 1.6f)
    fun largeTextProfileKeepsAccountFieldsAndSubmissionActionsReachable() {
        signedIn(sessions)
        listing()
        http.on("/v1/profile", 200, """{"username":"Hari_7"}""")
        http.on("/v1/toys/mine", 200, "[${rowJson(idOf(7), USER, "Sunrise", status = "pending")}]")
        show(dark = true)
        compose.onNodeWithTag("community-profile").performClick()
        val replace = compose.onNodeWithText("Replace mine").assertIsDisplayed().getUnclippedBoundsInRoot()
        val delete = compose.onNodeWithText("Delete from community").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Each submission action needs room for its whole label", replace.bottom <= delete.top)
        capture(compose.onNode(isDialog()), "profile-large-text")
        compose.onNodeWithTag("community-username").performClick()
        val username = compose.onNodeWithTag("username-field")
        username.performScrollTo().performTextReplacement("Official")
        compose.onNodeWithText("doesn’t sound official", substring = true, useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("username-save").assertIsNotEnabled()
        capture(compose.onNode(isDialog()), "username-large-text")
        username.performTextReplacement("Hari_8")
        compose.onNodeWithTag("username-save").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Hari_7").assertIsDisplayed()
        compose.onNodeWithTag("community-recovery").performClick()
        val recovery = compose.onNodeWithTag("recovery-field")
        recovery.performScrollTo().performTextInput("ABCD-1234")
        val restore = compose.onNodeWithTag("recovery-restore")
        restore.performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        capture(compose.onNode(isDialog()), "recovery-large-text")
        recovery.performTextReplacement("ABCD-EFGH-JKLM-NPQR-STUV-WXYZ")
        restore.performScrollTo().assertIsEnabled()
        compose.onNodeWithText("Close").performClick()
        assertTrue(http.requests.all { it.method == "GET" })
    }

    @Test fun pullsOnlyBelowSearchRefreshEmptyAndPopulatedListsAndLeaveHorizontalPagingAlone() {
        listing()
        show(withPager = true)
        val toggle = compose.onNodeWithTag("community-search-toggle")
        val list = compose.onNodeWithTag("community-list")
        val filter = compose.onNodeWithTag("filter-toys")
        val search = compose.onNodeWithTag("community-search")
        val title = compose.onNodeWithText("Community")
        val expanded = title.getUnclippedBoundsInRoot().top
        val initialRequests = http.requests.count { "/v1/toys?" in it.url }
        filter.dragVertically((-120).dp)
        assertTrue(title.getUnclippedBoundsInRoot().top < expanded)
        toggle.performClick()
        search.dragVertically(320.dp)
        assertEquals(expanded, title.getUnclippedBoundsInRoot().top)
        capture(compose.onRoot(), "guest-light")
        search.dragVertically(320.dp)
        assertEquals(initialRequests, http.requests.count { "/v1/toys?" in it.url })
        search.performTouchInput { swipeLeft() }
        compose.onNodeWithText("Next page").assertIsDisplayed().performTouchInput { swipeRight() }
        toggle.performClick()
        filter.dragVertically(320.dp)
        compose.onNodeWithTag("filter-all").performTouchInput { swipe(center, center + Offset(250.dp.toPx(), 0f)) }
        compose.onNodeWithText("Previous page").assertIsDisplayed().performTouchInput { swipeLeft() }
        list.performTouchInput { swipeLeft() }
        compose.onNodeWithText("Next page").assertIsDisplayed().performTouchInput { swipeRight() }
        assertEquals(initialRequests, http.requests.count { "/v1/toys?" in it.url })

        listing(6)
        list.performTouchInput { swipeDown() }
        compose.onNodeWithTag("gallery-${idOf(6)}").assertIsDisplayed()
        list.performTouchInput { swipeRight() }
        compose.onNodeWithText("Previous page").assertIsDisplayed().performTouchInput { swipeLeft() }
        listing(7)
        list.performTouchInput { swipeDown() }
        compose.onNodeWithTag("gallery-${idOf(7)}").assertIsDisplayed()
        compose.onNodeWithTag("gallery-${idOf(6)}").assertDoesNotExist()
        assertEquals(initialRequests + 2, http.requests.count { "/v1/toys?" in it.url })
    }

    @Test fun galleryShowsNonInteractiveTemplatesUntilTheFirstPageArrives() {
        listing(6)
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        val controller = show(io = io)
        val skeletons = compose.onAllNodesWithTag("community-skeleton")
        val card = compose.onNodeWithTag("gallery-${idOf(6)}")
        skeletons.assertCountEquals(4)
        skeletons[0].assertIsDisplayed().assert(hasClickAction().not())
        card.assertDoesNotExist()
        compose.onNodeWithText("Nothing here yet.").assertDoesNotExist()
        capture(compose.onNodeWithTag("community-list"), "gallery-loading")

        compose.runOnIdle { io.scheduler.runCurrent() }
        card.assertIsDisplayed()
        skeletons.assertCountEquals(0)

        listing(7)
        compose.runOnIdle { controller.refresh() }
        card.assertIsDisplayed()
        skeletons.assertCountEquals(0)
        compose.runOnIdle { io.scheduler.runCurrent() }
        compose.onNodeWithTag("gallery-${idOf(7)}").assertIsDisplayed()
        card.assertDoesNotExist()
    }

    @Test fun pullAndRefreshDrawOneOpaqueDiscAndLeaveArtworkSharpAtItsEdges() {
        listing()
        val io = StandardTestDispatcher(TestCoroutineScheduler())
        show(io = io, pageArtwork = Modifier.drawWithCache {
            val stripes = Brush.horizontalGradient(
                0f to Color.Red, .5f to Color.Red, .5f to Color.Blue, 1f to Color.Blue,
                endX = 4.dp.toPx(), tileMode = TileMode.Repeated,
            )
            onDrawBehind { drawRect(stripes) }
        })
        compose.runOnIdle { io.scheduler.runCurrent() }
        compose.onNodeWithText("Nothing here yet.").assertIsDisplayed()

        val list = compose.onNodeWithTag("community-list")
        val progress = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true)
        fun assertDisc(): Set<Pair<Int, Int>> {
            val glyph = progress.fetchSemanticsNode().boundsInRoot
            val listStart = list.fetchSemanticsNode().boundsInRoot.topLeft
            val center = glyph.center - listStart
            val radius = compose.onNodeWithTag("community-refresh-indicator").fetchSemanticsNode().size.width / 2f
            val image = list.captureToImage().asAndroidBitmap()
            fun pixel(dx: Float, dy: Float) = image.getPixel((center.x + dx).roundToInt(), (center.y + dy).roundToInt())
            val fill = pixel(0f, 0f)
            fun stripe(pixel: Int) = android.graphics.Color.red(pixel) - android.graphics.Color.blue(pixel)
            val clearCorners = mutableSetOf<Pair<Int, Int>>()
            for (sign in listOf(-1, 1)) {
                // Beyond the arrow/spinner, both colours of the artwork must be completely hidden.
                for (dx in (radius * .55f).toInt()..(radius * .9f).toInt()) {
                    assertEquals("Disc fill at x=${sign * dx}", fill, pixel(sign * dx.toFloat(), 0f))
                }
                for (vertical in listOf(-1, 1)) {
                    // Material's stroked arrowhead rotates through the corners of its 16dp
                    // glyph. Record exact fill here; another held angle exposes the covered corner.
                    if (pixel(sign * glyph.width * .46f, vertical * glyph.height * .46f) == fill) {
                        clearCorners.add(sign to vertical)
                    }
                    // Just outside the curve but inside its bounding square: allow the Material
                    // elevation shadow, but both sharp red/blue stripes must survive unchanged in hue.
                    for (dx in (radius * .72f).toInt()..radius.toInt()) {
                        val x = sign * dx.toFloat()
                        val edge = stripe(pixel(x, vertical * radius * .88f))
                        val clear = stripe(pixel(x, radius * 2))
                        assertTrue("Expected a red or blue stripe below the disc", abs(clear) > 200)
                        assertTrue("Artwork lost at the disc edge", abs(edge - clear) < 80)
                    }
                }
            }
            assertTrue("Unexpected background behind the glyph", clearCorners.size >= 3)
            return clearCorners
        }

        list.performTouchInput {
            down(Offset(centerX, height * .2f))
            repeat(6) { moveBy(Offset(0f, 22.dp.toPx())) }
        }
        val range = progress.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertTrue(range.current > 0f && range.current < 1f)
        val firstCorners = assertDisc()
        list.performTouchInput { repeat(2) { moveBy(Offset(0f, 22.dp.toPx())) } }
        assertEquals("All four glyph corners must expose the disc during the pull", 4, (firstCorners + assertDisc()).size)
        list.performTouchInput {
            repeat(2) { moveBy(Offset(0f, 22.dp.toPx())) }
            up()
        }
        progress.assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
        assertEquals("The circular spinner cannot cover any glyph corner", 4, assertDisc().size)
        compose.runOnIdle { io.scheduler.runCurrent() }
        compose.onNodeWithText("Nothing here yet.").assertIsDisplayed()
        progress.assertDoesNotExist()
    }

    @Test fun scrollingSubmissionsKeepsProfileActionsAndCloseVisible() {
        signedIn(sessions); listing()
        http.on("/v1/profile", 200, """{"username":"Lucent"}""")
        http.on("/v1/toys/mine", 200, (1..30).joinToString(",", "[", "]") { rowJson(idOf(it), USER, "Submission $it", status = "pending") })
        val c = show(dark = true)
        until { c.username == "Lucent" }
        val avatar = compose.onNodeWithTag("community-profile").assertTextContains("L")
        val title = compose.onNodeWithText("Community").getUnclippedBoundsInRoot()
        val avatarBounds = avatar.getUnclippedBoundsInRoot()
        assertTrue(avatarBounds.bottom <= title.top)
        capture(compose.onRoot(), "avatar-dark")
        avatar.performClick()
        val username = compose.onNodeWithText("Lucent").getUnclippedBoundsInRoot()
        val edit = compose.onNodeWithTag("community-username").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val recovery = compose.onNodeWithTag("community-recovery").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val editBounds = edit.getUnclippedBoundsInRoot()
        val recoveryBounds = recovery.getUnclippedBoundsInRoot()
        assertTrue(username.right < editBounds.left && editBounds.right < recoveryBounds.left)
        assertTrue(abs(((username.top + username.bottom) - (editBounds.top + editBounds.bottom)).value / 2f) < 1f)
        assertEquals(editBounds.top, recoveryBounds.top)
        compose.onNodeWithTag("community-submissions").performScrollToIndex(29)
        compose.onNodeWithText("Submission 30", substring = true).assertIsDisplayed()
        edit.assertIsDisplayed(); recovery.assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        capture(compose.onNode(isDialog()), "scrollable-profile")
    }

    @Test fun sharingAToyUploadsItAsAToyAfterOneCheck() {
        val id = ToyStore.newId(); store.save(id, "Rain", SAMPLE_TOY)
        http.on("/v1/toys?", 200, "[]"); http.allowSignup()
        http.allowUpload()
        show(designs = listOf(design("Sunrise"))); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-$id")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-$id").performClick()
        awaitTag("share-confirm")
        compose.onNodeWithText("Upload “Rain”?").assertIsDisplayed()
        assertTrue("nothing is sent until you confirm", http.requests.none { it.method == "POST" })
        compose.onNodeWithTag("share-confirm").performClick()
        until { compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("exactly one check, not two stacked", 1, compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().size)
        compose.onNodeWithTag("check-pass").performClick(); compose.waitForIdle()
        assertTrue(http.requests.last { it.url.endsWith("/v1/toys") && it.method == "POST" }.body!!.contains("\"kind\":\"toy\""))
    }

    @Test fun sharingAnAnimationUploadsItAsAnAnimation() {
        signedIn(sessions)
        val sun = design("Sunrise")
        http.on("/v1/toys?", 200, "[]")
        http.allowUpload()
        show(designs = listOf(sun)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-design-${sun.id}")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-design-${sun.id}").performClick()
        awaitTag("share-confirm")
        compose.onNodeWithText("Upload “Sunrise”?").assertIsDisplayed()
        compose.onNodeWithText("Animation").assertIsDisplayed()
        compose.onNodeWithTag("share-confirm").performClick(); compose.waitForIdle()
        val rowBody = http.requests.last { it.url.endsWith("/v1/toys") && it.method == "POST" }.body!!
        assertTrue(rowBody.contains("\"kind\":\"animation\"")); assertTrue(rowBody.contains("\"title\":\"Sunrise\""))
        val file = http.requests.last { it.url.endsWith("/v1/toys") && it.method == "POST" }.jsonBody().getValue("toy").toString()
        assertTrue("the file is a toy file the community can run", ToyJson.decode(file) is ToyJson.Result.Ok)
    }

    @Test
    @Config(qualifiers = "en-w320dp-h568dp-notnight-xhdpi", fontScale = 1.5f)
    fun smallPhoneCanReviewReplacementBeforeConfirming() {
        signedIn(sessions)
        listing()
        val design = design("Morning light over the hills and valleys")
        val existing = rowJson(idOf(7), USER, "Sunrise", kind = "animation", status = "approved", sourceId = design.id)
        http.on("/v1/toys/mine", 200, "[$existing]")
        show(designs = listOf(design))
        compose.onNodeWithTag("community-profile").performClick()
        compose.onNodeWithText("Replace mine").performScrollTo().performClick()
        awaitTag("share-design-${design.id}")
        val source = compose.onNodeWithTag("share-design-${design.id}").performScrollTo().assertIsEnabled()
        capture(compose.onNode(isDialog()), "replacement-picker-large-text")
        source.performClick()
        awaitTag("share-update")
        compose.onNodeWithText("Upload “${design.name}”?").assertIsDisplayed()
        compose.onNodeWithText("private Telegram chat", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Replacing “Sunrise”", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("share-update").assertIsDisplayed().assertIsEnabled()
        capture(compose.onNode(isDialog()), "replacement-review-large-text")
        compose.onNodeWithTag("share-cancel").performClick()
        assertTrue(http.requests.all { it.method == "GET" })
    }

    @Test fun anAnimationWithNo13x13ArtworkIsNotOfferedAConfirmation() {
        val phone3Only = design("Big", withArt = false)
        http.on("/v1/toys?", 200, "[]")
        show(designs = listOf(phone3Only)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-design-${phone3Only.id}")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-design-${phone3Only.id}").performClick(); compose.waitForIdle()
        awaitTag("upload-unavailable")
        compose.onNodeWithText("That animation has no 13×13 artwork to share.").assertIsDisplayed()
        compose.onAllNodes(hasTestTag("share-confirm")).assertCountEquals(0)
    }

    @Test fun aLongAnimationSaysHowManyFramesHadToGo() {
        signedIn(sessions)
        val long = design("Long", frames = 120).let { d ->
            d.copy(levels = listOf(0, 1000, 4095), variants = mapOf("bellsprout" to space.linuxct.glyphworks.core.design.DesignVariant(
                List(120) { i -> space.linuxct.glyphworks.core.design.DesignFrame(100, String(CharArray(169) { c -> if ((c + i) % 2 == 0) '2' else '1' })) })))
        }
        http.on("/v1/toys?", 200, "[]")
        show(designs = listOf(long)); compose.waitForIdle(); pick()
        until { compose.onAllNodes(hasTestTag("share-design-${long.id}")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("share-design-${long.id}").performClick()
        awaitTag("share-note")
        compose.onNodeWithTag("share-note").assertIsDisplayed()
    }

    @Test fun searchReplacesTheFiltersWithoutMovingTheToggleOrList() {
        listing(2)
        show()
        val toggle = compose.onNodeWithTag("community-search-toggle")
        val filter = compose.onNodeWithTag("filter-toys")
        val search = compose.onNodeWithTag("community-search")
        val searchFill = compose.onNodeWithTag("community-search-fill")
        val list = compose.onNodeWithTag("community-list")
        filter.performClick().assertIsSelected()
        val closed = toggle.getUnclippedBoundsInRoot()
        val filtered = filter.getUnclippedBoundsInRoot()
        val gallery = list.getUnclippedBoundsInRoot()
        assertTrue(filtered.right < closed.left)
        assertEquals(gallery.right, closed.right)

        fun advanceToMovingSearch() {
            val margin = (closed.left - gallery.left) * 0.1f
            repeat(30) {
                compose.mainClock.advanceTimeByFrame()
                org.robolectric.shadows.ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS)
                val fill = searchFill.getUnclippedBoundsInRoot()
                if (gallery.left + margin < fill.left && fill.left < fill.right - margin) return
            }
            fail("No rendered frame showed the search field partially expanded")
        }

        compose.mainClock.autoAdvance = false
        toggle.performClick()
        advanceToMovingSearch()
        assertEquals(closed, toggle.getUnclippedBoundsInRoot())
        val expanding = searchFill.getUnclippedBoundsInRoot()
        compose.onAllNodesWithTag("community-search-toggle").assertCountEquals(1)
        assertEquals(gallery, list.getUnclippedBoundsInRoot())

        compose.mainClock.autoAdvance = true
        val opened = toggle.assertContentDescriptionEquals("Close search").getUnclippedBoundsInRoot()
        val field = search.assertIsFocused().getUnclippedBoundsInRoot()
        assertEquals(closed, opened)
        assertEquals(gallery.left, field.left)
        assertEquals(opened.top, field.top)
        assertTrue(field.right < opened.left)
        assertTrue(field.left < expanding.left && expanding.left < field.right)
        assertEquals(field.right, expanding.right)
        assertEquals(gallery, list.getUnclippedBoundsInRoot())
        compose.onNodeWithTag("filter-all").assertDoesNotExist()
        compose.onNodeWithTag("filter-animations").assertDoesNotExist()
        capture(compose.onRoot(), "search-inline")

        compose.mainClock.autoAdvance = false
        toggle.performClick()
        advanceToMovingSearch()
        assertEquals(closed, toggle.getUnclippedBoundsInRoot())
        search.assertDoesNotExist()
        compose.onAllNodesWithTag("community-search-toggle").assertCountEquals(1)
        assertEquals(gallery, list.getUnclippedBoundsInRoot())

        compose.mainClock.autoAdvance = true
        assertEquals(closed, toggle.assertContentDescriptionEquals("Search toys").getUnclippedBoundsInRoot())
        assertEquals(filtered, filter.assertIsSelected().getUnclippedBoundsInRoot())
        assertEquals(gallery, list.getUnclippedBoundsInRoot())
    }

    @Test fun searchWaitsForAPauseInTyping() {
        listing(2)
        show(); compose.waitForIdle()
        val before = http.requests.size
        val search = compose.onNodeWithTag("community-search")
        search.assertDoesNotExist()
        val toggle = compose.onNodeWithTag("community-search-toggle")
        toggle.assertContentDescriptionEquals("Search toys").performClick()
        toggle.assertContentDescriptionEquals("Close search")
        search.assertIsFocused()
        compose.mainClock.autoAdvance = false
        search.performTextInput("din")
        compose.mainClock.advanceTimeBy(200); assertEquals(before, http.requests.size)
        compose.mainClock.advanceTimeBy(400)
        compose.mainClock.autoAdvance = true; compose.waitForIdle()
        assertTrue(http.requests.last { it.url.contains("/v1/toys?") }.url.contains("q=din"))
        compose.runOnIdle { activity!!.get().onBackPressedDispatcher.onBackPressed() }
        search.assertDoesNotExist()
        toggle.assertContentDescriptionEquals("Search toys")
        compose.onNodeWithTag("community-list").assertIsDisplayed()
        assertFalse(http.requests.last { it.url.contains("/v1/toys?") }.url.contains("q="))

        toggle.performClick()
        search.assertIsFocused()
        search.performTextInput("unsent")
        toggle.performClick()
        search.assertDoesNotExist()
        assertTrue(http.requests.none { it.url.contains("q=unsent") })
    }
}
