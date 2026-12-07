package space.linuxct.glyphworks.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.toyengine.ToyJson
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID

/**
 * A toy in the gallery. The listing (title, author, where the file is) arrives first; the toy
 * itself is a small file that is fetched afterwards, so [toy] is null until it has been.
 */
/** What a shared item is: an interactive toy, or a plain animation (which installs into Create as a design). */
enum class CommunityKind(val id: String) {
    TOY("toy"), ANIMATION("animation");

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } }
}

data class GalleryToy(
    val id: String,
    val userId: String,
    val title: String,
    val author: String,
    val createdAt: String,
    val path: String,
    val toy: Toy? = null,
    val kind: CommunityKind = CommunityKind.TOY,
)

enum class Failure { NOT_CONFIGURED, NOT_SET_UP, NETWORK, SIGN_IN_REQUIRED, LIMIT_REACHED, ALREADY_REPORTED, NOT_FOUND, REJECTED, SERVER, NAME_TAKEN, BAD_CODE, TOO_SOON, NOT_OWNER, DELETE_PENDING, DELETE_STORE, SHARE_UNCONFIRMED }

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Failed(val kind: Failure, val detail: String = "") : Outcome<Nothing>
}

data class GalleryPage(val toys: List<GalleryToy>, val skipped: Int, val hasMore: Boolean)

/**
 * The gallery over Supabase: a table of listings and a private Storage bucket of small files.
 * Everything it asks of the server is something row-level security and the bucket's own rules also
 * check; this class is a convenience for the honest case, not the lock. Anything the server sends
 * back is untrusted: a listing that does not look right is skipped, and a file that does not pass
 * [ToyJson.decode] is never shown, installed or run.
 */
class ToyGalleryClient(
    private val config: CommunityConfig,
    private val http: HttpTransport,
    private val auth: CommunityAuth,
    /** Who owns what this phone shares. Defaults to the account itself, as it was before owners existed. */
    val owners: OwnerStore = AccountOwner(auth),
    private val pendingDeletions: PendingDeletionStore,
) {
    companion object {
        const val PAGE = 20
        const val MAX_TITLE = 48
        const val MAX_REASON = 280
        const val BUCKET = "community-files"
        val REASONS = listOf("inappropriate", "broken", "spam", "other")
        private const val COLUMNS = "id,user_id,title,author,created_at,path,kind"
        private val UUID_RE = CommunityAuth.UUID
        val USERNAME_RE = Regex("^[A-Za-z0-9_.-]{3,20}$")
        private val OFFICIAL = Regex("^(glyphworks|glyph[-_. ]?works|admin|administrator|moderator|official|staff|support|nothing)", RegexOption.IGNORE_CASE)

        /** Null if [name] can be a username, otherwise what is wrong with it. The server checks the same rules. */
        fun usernameProblem(name: String): String? = when {
            !USERNAME_RE.matches(name) -> "shape"
            OFFICIAL.containsMatchIn(name) -> "official"
            else -> null
        }
    }

    // ---- browsing: no account needed ------------------------------------------------------------

    fun list(query: String?, offset: Int, limit: Int = PAGE, kind: CommunityKind? = null): Outcome<GalleryPage> {
        val filter = sanitizeQuery(query)?.let { "&title=ilike." + enc("*$it*") }.orEmpty() +
            (kind?.let { "&kind=eq.${it.id}" } ?: "")
        // one more than asked for tells us whether there is another page
        return when (val r = call("GET", "/rest/v1/toys_feed?select=$COLUMNS&order=created_at.desc,id.desc&limit=${limit + 1}&offset=${offset.coerceAtLeast(0)}$filter")) {
            is Outcome.Failed -> r
            is Outcome.Ok -> {
                val arr = parseArray(r.value) ?: return Outcome.Failed(Failure.SERVER, "unreadable reply")
                // Pages are counted in rows the server sent, not rows we accepted: a bad row inside
                // the page must not pull the look-ahead row in, or the next page would repeat it.
                val (toys, skipped) = parseRows(JsonArray(arr.take(limit)))
                Outcome.Ok(GalleryPage(toys, skipped, hasMore = arr.size > limit))
            }
        }
    }

    /** The toy's file. Nothing about it is trusted until it has been through the toy decoder. */
    fun fetchToy(item: GalleryToy): Outcome<Toy> {
        if (!validPath(item.path, item.userId, item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        return when (val r = call("GET", "/storage/v1/object/authenticated/$BUCKET/${item.path}", storage = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> when (val d = ToyJson.decode(r.value)) {
                is ToyJson.Result.Ok -> Outcome.Ok(d.toy)
                is ToyJson.Result.Invalid -> Outcome.Failed(Failure.REJECTED, d.reason)
            }
        }
    }

    // ---- sharing, deleting, reporting: need the anonymous identity ---------------------------------

    /** The identity's own uploads, newest first. */
    fun mine(): Outcome<List<GalleryToy>> {
        val me = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        return when (val r = call("GET", "/rest/v1/toys_feed?select=$COLUMNS&user_id=eq.$me&order=created_at.desc&limit=100", signedIn = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> parseArray(r.value)?.let { Outcome.Ok(parseRows(it).first) } ?: Outcome.Failed(Failure.SERVER, "unreadable reply")
        }
    }

    /** The owner this phone shares as, once the server has confirmed it. Null before the first share. */
    fun ownerId(): String? = owners.load()?.ownerId?.lowercase()

    /**
     * Makes this account an owner (or confirms it already is) with [secret] as its recovery code. Asking again with
     * the same code is harmless, so a lost reply can simply be retried.
     */
    fun registerOwner(secret: String): Outcome<String> = ownerCall("register_owner", secret)

    /** Moves ownership of whatever [secret] belongs to onto this account. Once a week at most, enforced by the server. */
    fun claimOwner(secret: String): Outcome<String> = ownerCall("claim_owner", secret)

    /** Who the server says this account owns for: null if it is not linked to an owner (yet). */
    fun myOwner(): Outcome<String?> {
        if (auth.session() == null) return Outcome.Failed(if (auth.isSignedIn()) Failure.NETWORK else Failure.SIGN_IN_REQUIRED)
        return when (val r = call("POST", "/rest/v1/rpc/my_owner", "{}", signedIn = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> if (r.value.trim() == "null") Outcome.Ok(null)
                else uuidReply(r.value)?.let { Outcome.Ok(it) } ?: Outcome.Failed(Failure.SERVER, "unreadable reply")
        }
    }

    private fun ownerCall(fn: String, secret: String): Outcome<String> {
        if (secret.length < 20) return Outcome.Failed(Failure.REJECTED, "code")
        val body = buildJsonObject { put("p_secret", secret) }.toString()
        return when (val r = call("POST", "/rest/v1/rpc/$fn", body, signedIn = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> uuidReply(r.value)?.let { Outcome.Ok(it) } ?: Outcome.Failed(Failure.SERVER, "unreadable reply")
        }
    }

    /** A function that returns a uuid answers with a bare JSON string: `"1111-..."` (or `null`). */
    private fun uuidReply(text: String): String? =
        runCatching { (Json.parseToJsonElement(text) as? JsonPrimitive)?.takeIf { it.isString }?.content }.getOrNull()?.takeIf { UUID_RE.matches(it) }?.lowercase()

    /** The name this identity chose, or null if it has not chosen one. */
    fun myUsername(): Outcome<String?> {
        val me = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        if (!UUID_RE.matches(me)) return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        return when (val r = call("GET", "/rest/v1/profiles?select=username&user_id=eq.$me", signedIn = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> {
                val arr = parseArray(r.value) ?: return Outcome.Failed(Failure.SERVER, "unreadable reply")
                Outcome.Ok(((arr.firstOrNull() as? JsonObject)?.get("username") as? JsonPrimitive)?.takeIf { it.isString }?.content)
            }
        }
    }

    /**
     * Sets (or changes) this identity's username. Names are one per person, ignoring capitals. The server is
     * what enforces that and the rest of the rules; checking here first only saves a round trip.
     */
    fun setUsername(name: String): Outcome<String> {
        val clean = name.trim()
        if (usernameProblem(clean) != null) return Outcome.Failed(Failure.REJECTED, "name")
        if (auth.session() == null) return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        val body = buildJsonObject { put("p_name", clean) }.toString()
        return when (val r = call("POST", "/rest/v1/rpc/set_username", body, signedIn = true)) {
            is Outcome.Failed -> if (r.kind == Failure.ALREADY_REPORTED) Outcome.Failed(Failure.NAME_TAKEN) else r
            is Outcome.Ok -> Outcome.Ok(
                runCatching { ((Json.parseToJsonElement(r.value) as? JsonObject)?.get("username") as? JsonPrimitive)?.content }.getOrNull() ?: clean,
            )
        }
    }

    /**
     * The file goes up first. A rejected listing queues its file for removal; a lost reply is
     * ambiguous, so check the feed instead of destroying a possibly published toy.
     */
    fun upload(title: String, toy: Toy, kind: CommunityKind = CommunityKind.TOY): Outcome<GalleryToy> {
        val clean = title.trim().take(MAX_TITLE)
        if (clean.isEmpty()) return Outcome.Failed(Failure.REJECTED, "title")
        val payload = ToyJson.encode(toy)
        if (payload.toByteArray(Charsets.UTF_8).size > ToyBudget.MAX_BYTES) return Outcome.Failed(Failure.REJECTED, "size")
        val me = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        val id = UUID.randomUUID().toString()
        val path = "$me/$id.json"

        val put = call("POST", "/storage/v1/object/$BUCKET/$path", payload, signedIn = true, storage = true, contentType = "application/json", extra = mapOf("x-upsert" to "false"))
        if (put is Outcome.Failed) return put

        val body = buildJsonObject { put("id", id); put("title", clean); put("author", toy.author.take(64)); put("path", path); put("kind", kind.id) }.toString()
        fun matchingRow(text: String): GalleryToy? = parseRow(parseArray(text)?.singleOrNull() as? JsonObject)
            ?.takeIf { it.id == id && it.userId == me && it.title == clean && it.kind == kind }

        val result = call("POST", "/rest/v1/toys", body, signedIn = true, prefer = "return=representation")
        if (result is Outcome.Ok) {
            // This representation is the base table, not the public feed. Its artwork author is not a byline.
            matchingRow(result.value)?.let { return Outcome.Ok(it.copy(author = "", toy = toy)) }
        } else if (result is Outcome.Failed) {
            when (result.kind) {
                Failure.REJECTED, Failure.LIMIT_REACHED, Failure.NOT_SET_UP, Failure.SIGN_IN_REQUIRED -> {
                    val cleanup = beginDeletion(me, id, DeletionStage.FILE)
                    return if (cleanup is Outcome.Failed && cleanup.kind == Failure.DELETE_STORE) cleanup else result
                }
                else -> Unit
            }
        }

        // A timeout, server error or malformed success does not prove that the insert rolled back.
        val listing = call("GET", "/rest/v1/toys_feed?select=$COLUMNS&id=eq.$id", signedIn = true)
        if (listing is Outcome.Ok) matchingRow(listing.value)?.let { published ->
            val file = call("GET", "/storage/v1/object/authenticated/$BUCKET/$path", signedIn = true, storage = true)
            if (file is Outcome.Ok && file.value == payload) return Outcome.Ok(published.copy(toy = toy))
        }
        return Outcome.Failed(Failure.SHARE_UNCONFIRMED)
    }

    /**
     * Replaces what [item] holds with [toy] and [title]. Only the identity that shared it can: the
     * server's rules tie the file's folder and the listing to that identity, so for anyone else this is
     * refused and nothing changes. The listing keeps its id and path, so installs and reports stay linked.
     */
    fun update(item: GalleryToy, title: String, toy: Toy): Outcome<GalleryToy> {
        if (!UUID_RE.matches(item.id) || !validPath(item.path, item.userId, item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        val me = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        if (!me.equals(item.userId, ignoreCase = true)) return Outcome.Failed(Failure.REJECTED, "not yours")
        val clean = title.trim().take(MAX_TITLE)
        if (clean.isEmpty()) return Outcome.Failed(Failure.REJECTED, "title")
        val payload = ToyJson.encode(toy)
        if (payload.toByteArray(Charsets.UTF_8).size > ToyBudget.MAX_BYTES) return Outcome.Failed(Failure.REJECTED, "size")
        val put = call("POST", "/storage/v1/object/$BUCKET/${item.path}", payload, signedIn = true, storage = true, contentType = "application/json", extra = mapOf("x-upsert" to "true"))
        if (put is Outcome.Failed) return put
        val body = buildJsonObject { put("p_id", item.id); put("p_title", clean); put("p_author", toy.author.take(64)) }.toString()
        return when (val r = call("POST", "/rest/v1/rpc/update_toy", body, signedIn = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> parseArray(r.value)?.let { parseRows(it).first.firstOrNull() }?.let { Outcome.Ok(it.copy(author = "", toy = toy)) } ?: Outcome.Failed(Failure.NOT_FOUND)
        }
    }

    fun delete(item: GalleryToy): Outcome<Unit> {
        if (!UUID_RE.matches(item.id) || !UUID_RE.matches(item.userId) || !validPath(item.path, item.userId, item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        val owner = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        if (!owner.equals(item.userId, ignoreCase = true)) return Outcome.Failed(Failure.NOT_OWNER)
        return beginDeletion(owner, item.id.lowercase(), DeletionStage.LISTING)
    }

    @Synchronized
    private fun beginDeletion(owner: String, id: String, stage: DeletionStage): Outcome<Unit> {
        if (!pendingDeletions.save(owner, id, stage)) return Outcome.Failed(Failure.DELETE_STORE)
        return finishDeletion(owner, id, stage)
    }

    /** Nothing to do for other owners, or when just browsing. Retry independent items even if one is refused. */
    @Synchronized
    fun retryPendingDeletions(): Outcome<Int> {
        val owner = ownerId() ?: return Outcome.Ok(0)
        val pending = pendingDeletions.entries(owner)
        var failed: Outcome.Failed? = null
        for ((id, stage) in pending) {
            // SharedPreferences can retain a failed commit in memory. Confirm it on disk before replay too.
            when (val r = beginDeletion(owner, id, stage)) {
                is Outcome.Failed -> {
                    if (failed == null) failed = r
                    if (r.kind == Failure.NETWORK || r.kind == Failure.NOT_OWNER || r.kind == Failure.SIGN_IN_REQUIRED) break
                }
                is Outcome.Ok -> Unit
            }
        }
        return failed ?: Outcome.Ok(pending.size)
    }

    private fun finishDeletion(owner: String, id: String, stage: DeletionStage): Outcome<Unit> {
        if (!UUID_RE.matches(owner) || !UUID_RE.matches(id)) return Outcome.Failed(Failure.NOT_FOUND)
        // A cached owner can have been recovered elsewhere. RLS checks again on each mutation.
        when (val me = myOwner()) {
            is Outcome.Failed -> return me
            is Outcome.Ok -> if (me.value != owner) return Outcome.Failed(Failure.NOT_OWNER)
        }
        if (stage == DeletionStage.LISTING) {
            val del = call("DELETE", "/rest/v1/toys?id=eq.$id&user_id=eq.$owner", signedIn = true)
            if (del is Outcome.Failed) return del
            // PostgREST succeeds even if RLS filtered the DELETE. Re-reading also handles a lost reply.
            val listing = call("GET", "/rest/v1/toys_feed?select=id&id=eq.$id", signedIn = true)
            if (listing is Outcome.Failed) return listing
            val rows = parseArray((listing as Outcome.Ok).value) ?: return Outcome.Failed(Failure.SERVER)
            if (rows.isNotEmpty()) return Outcome.Failed(Failure.DELETE_PENDING)
            if (!pendingDeletions.save(owner, id, DeletionStage.FILE)) return Outcome.Failed(Failure.DELETE_STORE)
        }
        val path = "$BUCKET/$owner/$id.json"
        val del = call("DELETE", "/storage/v1/object/$path", signedIn = true, storage = true)
        if (del is Outcome.Failed && del.kind != Failure.NOT_FOUND) return del
        // Older Storage versions also return NoSuchKey when the DELETE policy hides a live row.
        // GET info checks bucket existence separately and uses the gallery's independent public-read policy.
        when (val info = call("GET", "/storage/v1/object/info/authenticated/$path", signedIn = true, storage = true)) {
            is Outcome.Ok -> return Outcome.Failed(Failure.DELETE_PENDING)
            is Outcome.Failed -> if (info.kind != Failure.NOT_FOUND) return info
        }
        return if (pendingDeletions.remove(owner, id)) Outcome.Ok(Unit) else Outcome.Failed(Failure.DELETE_STORE)
    }

    fun report(toyId: String, reason: String): Outcome<Unit> {
        if (!UUID_RE.matches(toyId)) return Outcome.Failed(Failure.NOT_FOUND)
        val clean = reason.trim().take(MAX_REASON)
        if (clean.isEmpty()) return Outcome.Failed(Failure.REJECTED, "reason")
        val body = buildJsonObject { put("toy_id", toyId); put("reason", clean) }.toString()
        return when (val r = call("POST", "/rest/v1/toy_reports", body, signedIn = true)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> Outcome.Ok(Unit)
        }
    }

    // ---- plumbing -------------------------------------------------------------------------------------

    /**
     * [signedIn] demands the anonymous identity. Without it the request goes out with the
     * publishable key alone, which is all browsing needs; if there is an identity it is used anyway.
     */
    private fun call(
        method: String, path: String, body: String? = null, signedIn: Boolean = false, storage: Boolean = false,
        prefer: String? = null, contentType: String = "application/json", extra: Map<String, String> = emptyMap(),
    ): Outcome<String> {
        if (!config.isConfigured) return Outcome.Failed(Failure.NOT_CONFIGURED)
        val session = auth.session()
        // an identity that is kept but could not be renewed just now is "try again", not "sign in again"
        if (signedIn && session == null) return Outcome.Failed(if (auth.isSignedIn()) Failure.NETWORK else Failure.SIGN_IN_REQUIRED)
        val headers = buildMap {
            put("apikey", config.anonKey); put("Accept", "application/json")
            if (session != null) put("Authorization", "Bearer ${session.accessToken}")
            if (body != null) put("Content-Type", contentType)
            if (prefer != null) put("Prefer", prefer)
            putAll(extra)
        }
        val r = try { http.execute(HttpRequest(method, config.baseUrl + path, headers, body)) } catch (e: IOException) { return Outcome.Failed(Failure.NETWORK, e.message.orEmpty()) }
        return if (r.code in 200..299) Outcome.Ok(r.body) else Outcome.Failed(classify(r.code, r.body, storage, method), r.body.take(200))
    }

    private fun classify(http: Int, body: String, storage: Boolean, method: String): Failure {
        if (http >= 500) return Failure.SERVER  // an upstream failure cannot prove a write was rejected
        val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
        fun field(key: String) = (o?.get(key) as? JsonPrimitive)?.content.orEmpty()
        val code = field("code")
        val message = field("message")
        val status = field("statusCode").toIntOrNull() ?: http
        val storageCode = code.ifEmpty { field("error") }
        return when {
            // The tables or the bucket are not there: the server has not been set up (the SQL has not
            // been run). Said apart from "that toy is gone", which means something else entirely.
            code == "PGRST205" || code == "42P01" || code == "PGRST200" || code == "PGRST202" || message.contains("schema cache", ignoreCase = true) ||
                (storage && (storageCode == "NoSuchBucket" || message.equals("Bucket not found", ignoreCase = true))) -> Failure.NOT_SET_UP
            http == 401 || status == 401 || code == "PGRST301" || code == "PGRST303" || message.contains("JWT", ignoreCase = true) -> Failure.SIGN_IN_REQUIRED
            // PostgREST answers both a duplicate and a foreign-key violation with 409, so the SQL
            // code decides, and a bare 409 is only the fallback
            !storage && code == "23503" -> Failure.NOT_FOUND
            code == "23505" || (http == 409 && !storage) -> Failure.ALREADY_REPORTED
            code == "P0001" && message.contains("upload limit", ignoreCase = true) -> Failure.LIMIT_REACHED
            code == "P0001" && message.contains("once a week", ignoreCase = true) -> Failure.TOO_SOON
            code == "P0001" && message.contains("recovery code", ignoreCase = true) -> Failure.BAD_CODE
            storage && method == "POST" && (status == 403 || message.contains("row-level security", ignoreCase = true)) -> Failure.LIMIT_REACHED
            storage && (status == 413 || message.contains("too large", ignoreCase = true) || message.contains("maximum allowed size", ignoreCase = true)) -> Failure.REJECTED
            // Only a specific missing key, never a route, bucket, tenant or bare 404, proves absence.
            storage && (http == 400 || http == 404) && (status == 400 || status == 404) && (storageCode == "NoSuchKey" ||
                (status == 404 && (storageCode.isEmpty() || storageCode == "not_found") && message == "Object not found")) -> Failure.NOT_FOUND
            code == "42501" || code == "23514" || http == 403 || http == 400 -> Failure.REJECTED
            !storage && http == 404 -> Failure.NOT_FOUND
            else -> Failure.SERVER
        }
    }

    private fun parseArray(text: String): JsonArray? = try { Json.parseToJsonElement(text) as? JsonArray } catch (_: Exception) { null }

    /** Valid rows, and how many the server sent that were not (so the screen can say so). */
    private fun parseRows(arr: JsonArray): Pair<List<GalleryToy>, Int> {
        var skipped = 0
        val out = ArrayList<GalleryToy>(arr.size)
        for (e in arr) {
            val row = parseRow(e as? JsonObject)
            if (row == null) skipped++ else out.add(row)
        }
        return out to skipped
    }

    private fun parseRow(o: JsonObject?): GalleryToy? {
        o ?: return null
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val id = str("id")?.takeIf { UUID_RE.matches(it) }?.lowercase() ?: return null
        val userId = str("user_id")?.takeIf { UUID_RE.matches(it) }?.lowercase() ?: return null
        val title = str("title")?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TITLE } ?: return null
        val path = str("path")?.takeIf { validPath(it, userId, id) } ?: return null
        // a server from before kinds existed sends none: that is a toy. Anything else unknown is not shown.
        val kind = if (o["kind"] == null || o["kind"] is kotlinx.serialization.json.JsonNull) CommunityKind.TOY else CommunityKind.of(str("kind")) ?: return null
        return GalleryToy(id, userId, title, str("author").orEmpty().take(64), str("created_at").orEmpty(), path, kind = kind)
    }

    /** The only shape a path can have: `<user>/<id>.json`. It goes into a URL, so nothing else is let through. */
    private fun validPath(path: String, userId: String, id: String) = path == "${userId.lowercase()}/${id.lowercase()}.json"

    // %20, not +: a space must not depend on how the other end reads a query string
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** What a person typed, made safe to put in an `ilike` filter. */
    internal fun sanitizeQuery(q: String?): String? {
        val t = q.orEmpty().filter { !it.isISOControl() }.replace("\\", "").replace("%", "").replace("*", "").replace("_", "\\_").trim().take(40)
        return t.ifEmpty { null }
    }
}
