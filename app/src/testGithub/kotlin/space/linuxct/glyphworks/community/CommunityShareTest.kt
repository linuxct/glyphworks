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
import space.linuxct.glyphworks.ui.ShareDialogs
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CommunityShareTest {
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
    private val gate = CaptchaGate()
    private var done = 0

    private fun show(request: ShareRequest, configured: Boolean = true): CommunityController {
        val c = CommunityController(client, auth, ToyStore(File(tmp.root, "toys")), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, configured, gate, needsCaptcha = true)
        val a = Robolectric.buildActivity(ComponentActivity::class.java)
        a.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        a.setup()
        a.get().setContent {
            MaterialTheme {
                ShareDialogs(request, c, gate, CONFIG, onDone = { done++ }, captchaDialog = { _, _, onResult ->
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

    private fun uploadRules() {
        http.on("/auth/v1/signup", 200, sessionReply())
        http.on({ it.url.contains("/storage/v1/object/community-files/") && it.method == "POST" }) { HttpResponse(200, "{}") }
        http.on({ it.url.endsWith("/rest/v1/toys") && it.method == "POST" }) { r ->
            val path = Regex("\"path\":\"([^\"]+)\"").find(r.body!!)!!.groupValues[1]
            HttpResponse(201, "[" + rowJson(id = path.substringAfter('/').removeSuffix(".json"), user = USER, title = "Dino", path = path) + "]")
        }
        http.on({ it.url.contains("/rest/v1/toys_feed?") && it.method == "GET" }) { HttpResponse(200, "[]") }
    }

    @Test fun nothingIsSentUntilYouConfirm() {
        show(ShareRequest("Dino", SAMPLE_TOY))
        compose.onNodeWithText("Share “Dino”?").assertIsDisplayed()
        assertTrue(http.requests.isEmpty())
        compose.onNodeWithTag("share-cancel").performClick()
        assertEquals(1, done); assertTrue(http.requests.isEmpty())
    }

    @Test fun confirmingChecksYouOnceThenUploadsTheFileAndTheListing() {
        uploadRules(); show(ShareRequest("Dino", SAMPLE_TOY))
        compose.onNodeWithTag("share-confirm").performClick()
        until { compose.onAllNodes(hasTestTag("check-pass")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("nothing uploaded before the check", http.requests.none { it.url.contains("/storage/") })
        compose.onNodeWithTag("check-pass").performClick(); compose.waitForIdle()
        assertTrue(http.requests.any { it.url.contains("/storage/v1/object/community-files/$USER/") && it.method == "POST" })
        assertTrue(http.requests.any { it.url.endsWith("/rest/v1/toys") && it.method == "POST" })
        assertEquals("finished", 1, done)
    }

    @Test fun anExistingIdentityMeansNoCheck() {
        signedIn(sessions); uploadRules(); show(ShareRequest("Dino", SAMPLE_TOY))
        compose.onNodeWithTag("share-confirm").performClick(); compose.waitForIdle()
        assertTrue(http.requests.none { it.url.contains("/auth/v1/signup") }); assertEquals(1, done)
    }

    @Test fun backingOutOfTheCheckUploadsNothingAndEndsTheDialog() {
        uploadRules(); show(ShareRequest("Dino", SAMPLE_TOY))
        compose.onNodeWithTag("share-confirm").performClick()
        until { compose.onAllNodes(hasTestTag("check-cancel")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("check-cancel").performClick(); compose.waitForIdle()
        assertTrue(http.requests.none { it.url.contains("/storage/") }); assertEquals(1, done)
    }

    @Test fun aDesignThatLostFramesToFitSaysSoBeforeSharing() {
        show(ShareRequest("Sunrise", SAMPLE_TOY, note = "12 frames didn't fit in 5 KB and were left out of the shared copy."))
        compose.onNodeWithTag("share-note").assertIsDisplayed()
    }

    @Test fun theConfirmationSaysWhetherItIsAnAnimationOrAToy() {
        show(ShareRequest("Sunrise", SAMPLE_TOY, kind = CommunityKind.ANIMATION))
        compose.onNodeWithText("Animation").assertIsDisplayed()
    }

    @Test fun anUnconfiguredBuildSaysSoInsteadOfPretending() {
        show(ShareRequest("Dino", SAMPLE_TOY), configured = false)
        compose.onNodeWithText("The community gallery isn’t set up in this build.").assertIsDisplayed()
        compose.onAllNodes(hasTestTag("share-confirm")).assertCountEquals(0)
        assertTrue(http.requests.isEmpty())
    }

    @Test fun theDailyLimitIsExplainedAndEndsTheDialog() {
        signedIn(sessions)
        http.on({ it.url.contains("/storage/") && it.method == "POST" }) { HttpResponse(403, """{"statusCode":"403","message":"new row violates row-level security policy"}""") }
        show(ShareRequest("Dino", SAMPLE_TOY))
        compose.onNodeWithTag("share-confirm").performClick(); compose.waitForIdle()
        assertEquals(1, done); assertTrue(http.requests.none { it.url.endsWith("/rest/v1/toys") })
    }
}
