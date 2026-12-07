package space.linuxct.glyphworks.community

import kotlinx.serialization.json.*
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
const val LOCAL_ID = "0123456789abcdef0123456789abcdef"
val CONFIG = CommunityConfig("https://gallery.example", SITE_KEY)

fun sessionReply(access: String = "acc", refresh: String = "ref", expiresIn: Int = 3600, user: String = USER) =
    """{"access_token":"$access","refresh_token":"$refresh","expires_in":$expiresIn,"user":{"id":"$user"}}"""

val SAMPLE_TOY = Toy(
    author = "me", modified = 1700000000,
    framedata = mapOf("a" to ToyFrame(listOf(1, 2, 3), 80)),
    code = "def on_start():\n show_frame(\"a\")",
)

fun idOf(n: Int) = "00000000-0000-0000-0000-%012d".format(n)
fun uuid(n: Int) = idOf(n)

fun rowJson(id: String = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", user: String = OTHER, title: String = "Dino", author: String = "Bluebird", kind: String? = "toy", status: String? = null, sourceId: String? = null, instanceId: String? = null) =
    buildJsonObject {
        put("id", id); put("user_id", user); put("title", title); put("author", author)
        put("created_at", "2026-12-03T10:00:00Z"); kind?.let { put("kind", it) }
        status?.let { put("moderation_status", it) }
        sourceId?.let { put("source_id", it) }
        instanceId?.let { put("instance_id", it) }
    }.toString()

fun fileFor(id: String) = "/v1/toys/$id"

fun FakeHttp.allowSignup() = on({ it.url.endsWith("/v1/sessions") && it.method == "POST" }) { HttpResponse(201, sessionReply()) }

fun HttpRequest.jsonBody() = Json.parseToJsonElement(body!!).jsonObject

fun FakeHttp.allowUpload(owner: String = USER, author: String = "") = on({ it.url.endsWith("/v1/toys") && it.method == "POST" }) { request ->
    val body = request.jsonBody()
    HttpResponse(201, rowJson(body.getValue("id").jsonPrimitive.content, owner, body.getValue("title").jsonPrimitive.content, author, body.getValue("kind").jsonPrimitive.content, status = "pending", sourceId = body.getValue("source_id").jsonPrimitive.content))
}

fun signedIn(store: MemorySessionStore, userId: String = USER) {
    store.session = CommunitySession("jwt", "r", 10_000_000, userId)
}

class MemoryOwnerStore(var record: OwnerRecord? = null) : OwnerStore {
    override fun load() = record
    override fun save(record: OwnerRecord) { this.record = record }
}

fun testGalleryClient(
    config: CommunityConfig, http: HttpTransport, auth: CommunityAuth,
    owners: OwnerStore = object : OwnerStore {
        private var record = OwnerRecord("ABCDEFGHJKLMNPQRSTUVWXYZ", USER)
        override fun load() = record.takeIf { auth.isSignedIn() }
        override fun save(record: OwnerRecord) { this.record = record }
    },
) = ToyGalleryClient(config, http, auth, owners)
