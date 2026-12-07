package space.linuxct.glyphworks.community

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.toyengine.ToyStore
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PendingDeletionReplayTest {
    @get:Rule val tmp = TemporaryFolder()
    private val http = FakeHttp()
    private val id = idOf(7)
    private val item = GalleryToy(id, USER, "Rain", "", "", "$USER/$id.json")
    private val missing = HttpResponse(400, """{"statusCode":"404","error":"not_found","message":"Object not found"}""")
    private var listed = true
    private var downloadable = true
    private var serverOwner: String? = USER

    // Rebuild all client objects; only Android's project-scoped preferences and the server survive.
    private fun reopen(config: CommunityConfig = CONFIG, localOwner: String = USER): Pair<ToyGalleryClient, CommunityAuth> {
        val sessions = MemorySessionStore().also { signedIn(it, localOwner) }
        val auth = CommunityAuth(config, http, sessions) { 1_000L }
        val pending = PrefsPendingDeletionStore(RuntimeEnvironment.getApplication(), config)
        return testGalleryClient(config, http, auth, pendingDeletions = pending) to auth
    }

    private fun server(loseListingReply: Boolean = false, loseFileReply: Boolean = false) {
        http.on({ it.url.endsWith("/rest/v1/rpc/my_owner") }) { HttpResponse(200, serverOwner?.let { "\"$it\"" } ?: "null") }
        http.on("/rest/v1/profiles?", 200, "[]")
        http.on({ it.url.contains("/rest/v1/toys_feed?") }) { HttpResponse(200, if (listed) "[${rowJson(id, USER)}]" else "[]") }
        http.on({ it.method == "DELETE" && it.url.endsWith("/rest/v1/toys?id=eq.$id&user_id=eq.$USER") }) {
            val existed = listed
            listed = false
            if (existed && loseListingReply) throw IOException("response lost after row commit")
            HttpResponse(204, "")
        }
        http.on({ it.method == "DELETE" && it.url.endsWith("/storage/v1/object/community-files/${item.path}") }) {
            if (!downloadable) missing else {
                downloadable = false
                if (loseFileReply) throw IOException("response lost after object removal")
                HttpResponse(200, """{"message":"Successfully deleted"}""")
            }
        }
        http.on({ it.url.endsWith("/storage/v1/object/info/authenticated/community-files/${item.path}") }) {
            if (downloadable) HttpResponse(200, """{"name":"${item.path}"}""") else missing
        }
    }

    @Test fun lostListingReplySurvivesRestartButCannotBeReplayedForAnotherProjectOrOwner() {
        server(loseListingReply = true)
        assertEquals(Failure.NETWORK, (reopen().first.delete(item) as Outcome.Failed).kind)
        assertFalse(listed); assertTrue(downloadable)
        http.requests.clear()
        assertEquals(0, (reopen(CONFIG.copy(baseUrl = "https://different.invalid")).first.retryPendingDeletions() as Outcome.Ok).value)
        assertEquals(0, (reopen(localOwner = OTHER).first.retryPendingDeletions() as Outcome.Ok).value)
        assertTrue(http.requests.isEmpty())

        // The old handle still has stale local state after recovery on another device.
        serverOwner = null
        assertEquals(Failure.NOT_OWNER, (reopen().first.retryPendingDeletions() as Outcome.Failed).kind)
        assertTrue(http.requests.none { it.method == "DELETE" }); assertTrue(downloadable)

        serverOwner = USER
        val (client, auth) = reopen()
        val controller = CommunityController(client, auth, ToyStore(File(tmp.root, "toys")), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
        controller.refreshAccount()  // The actual Community tab open/resume path, without another tap on Delete.
        assertFalse(listed); assertFalse(downloadable)
        http.requests.clear()
        assertEquals(0, (reopen().first.retryPendingDeletions() as Outcome.Ok).value)
        assertTrue(http.requests.isEmpty())
    }

    @Test fun lostStorageReplyConvergesWithoutTouchingTheListingAgain() {
        server(loseFileReply = true)
        assertEquals(Failure.NETWORK, (reopen().first.delete(item) as Outcome.Failed).kind)
        assertFalse(listed); assertFalse(downloadable)
        http.requests.clear()
        assertEquals(1, (reopen().first.retryPendingDeletions() as Outcome.Ok).value)
        assertTrue(http.requests.none { it.method == "DELETE" && it.url.contains("/rest/") })
        assertEquals(0, (reopen().first.retryPendingDeletions() as Outcome.Ok).value)
    }

    @Test fun storageMaskingAnUnauthorizedDeleteAsMissingDoesNotProveRemoval() {
        server()
        http.on({ it.method == "DELETE" && it.url.contains("/storage/") }) { missing }
        assertEquals(Failure.DELETE_PENDING, (reopen().first.delete(item) as Outcome.Failed).kind)
        assertTrue(downloadable)
        server()
        assertEquals(1, (reopen().first.retryPendingDeletions() as Outcome.Ok).value)
        assertFalse(downloadable)
    }
}
