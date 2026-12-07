package space.linuxct.glyphworks.community

import space.linuxct.glyphworks.toyengine.*
import java.io.IOException

class FakeHttp : HttpTransport {
    val requests = ArrayList<HttpRequest>()
    private val rules = ArrayList<Pair<(HttpRequest) -> Boolean, (HttpRequest) -> HttpResponse>>()
    var offline = false

    fun on(match: (HttpRequest) -> Boolean, respond: (HttpRequest) -> HttpResponse) { rules.add(0, match to respond) }
    fun on(contains: String, code: Int = 200, body: String = "{}") = on({ it.url.contains(contains) }) { _ -> HttpResponse(code, body) }

    override fun execute(request: HttpRequest): HttpResponse {
        requests.add(request)
        if (offline) throw IOException("offline")
        val rule = rules.firstOrNull { it.first(request) } ?: return HttpResponse(404, "{\"message\":\"no rule\"}")
        return rule.second(request)
    }
}

class MemorySessionStore : SessionStore {
    var session: CommunitySession? = null
    override fun load() = session
    override fun save(session: CommunitySession) { this.session = session }
    override fun clear() { session = null }
}

const val USER = "11111111-1111-1111-1111-111111111111"
const val OTHER = "22222222-2222-2222-2222-222222222222"
const val SITE_KEY = "0x4AAAAAAATestSiteKey_0123456789"
const val TOKEN = "0.AbCdEfGhIjKlMnOpQrStUvWxYz-0123456789_turnstile-token"
val CONFIG = CommunityConfig("https://proj.supabase.co", "anon-key", SITE_KEY)

fun sessionReply(access: String = "acc", refresh: String = "ref", expiresIn: Int = 3600, user: String = USER) =
    """{"access_token":"$access","refresh_token":"$refresh","expires_in":$expiresIn,"token_type":"bearer","user":{"id":"$user","is_anonymous":true}}"""

val SAMPLE_TOY = Toy(
    author = "me", modified = 1700000000,
    framedata = mapOf("a" to ToyFrame(listOf(1, 2, 3), 80)),
    code = "def on_start():\n show_frame(\"a\")",
)

fun idOf(n: Int) = "00000000-0000-0000-0000-%012d".format(n)
fun uuid(n: Int) = idOf(n)

/** A listing row as the server sends it; the file lives at `<user>/<id>.json`. */
fun rowJson(id: String = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", user: String = OTHER, title: String = "Dino", author: String = "me", path: String? = null, kind: String? = "toy") =
    """{"id":"$id","user_id":"$user","title":"$title","author":"$author","created_at":"2026-12-03T10:00:00Z","path":"${path ?: "$user/$id.json"}"${kind?.let { ""","kind":"$it"""" } ?: ""}}"""

fun fileFor(id: String, user: String = OTHER) = "/storage/v1/object/authenticated/community-files/$user/$id.json"

fun signedIn(store: MemorySessionStore, userId: String = USER) {
    store.session = CommunitySession("jwt", "r", 10_000_000, userId)
}

class MemoryOwnerStore(var record: OwnerRecord? = null) : OwnerStore {
    override fun load() = record
    override fun save(record: OwnerRecord) { this.record = record }
}

class MemoryPendingDeletionStore : PendingDeletionStore {
    private val pending = mutableMapOf<String, MutableMap<String, DeletionStage>>()
    override fun entries(owner: String) = pending[owner]?.toMap().orEmpty()
    override fun save(owner: String, id: String, stage: DeletionStage): Boolean {
        pending.getOrPut(owner) { mutableMapOf() }[id] = stage
        return true
    }
    override fun remove(owner: String, id: String): Boolean {
        pending[owner]?.remove(id)
        return true
    }
}

fun testGalleryClient(
    config: CommunityConfig, http: HttpTransport, auth: CommunityAuth, owners: OwnerStore = AccountOwner(auth),
    pendingDeletions: PendingDeletionStore = MemoryPendingDeletionStore(),
) = ToyGalleryClient(config, http, auth, owners, pendingDeletions)
