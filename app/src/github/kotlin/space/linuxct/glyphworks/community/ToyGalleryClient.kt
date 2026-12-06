package space.linuxct.glyphworks.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

enum class Failure { NOT_CONFIGURED, NOT_SET_UP, NETWORK, SIGN_IN_REQUIRED, LIMIT_REACHED, ALREADY_REPORTED, NOT_FOUND, REJECTED, SERVER, NAME_TAKEN, BAD_CODE, TOO_SOON }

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

    // Until the server has the usernames migration there is no feed view: browsing falls back to the
    // toys themselves, with the name each was shared under, rather than breaking.
    @Volatile private var feedMissing = false
    private fun listing() = if (feedMissing) "toys" else "toys_feed"

    private fun getListing(build: (String) -> String, signedIn: Boolean = false): Outcome<String> {
        val first = call("GET", build(listing()), signedIn = signedIn)
        if (first is Outcome.Failed && first.kind == Failure.NOT_SET_UP && !feedMissing) {
            feedMissing = true
            return call("GET", build("toys"), signedIn = signedIn)
        }
        return first
    }

    // ---- browsing: no account needed ------------------------------------------------------------

    fun list(query: String?, offset: Int, limit: Int = PAGE, kind: CommunityKind? = null): Outcome<GalleryPage> {
        val filter = sanitizeQuery(query)?.let { "&title=ilike." + enc("*$it*") }.orEmpty() +
            (kind?.let { "&kind=eq.${it.id}" } ?: "")
        // one more than asked for tells us whether there is another page
        return when (val r = getListing({ src -> "/rest/v1/$src?select=$COLUMNS&order=created_at.desc,id.desc&limit=${limit + 1}&offset=${offset.coerceAtLeast(0)}$filter" })) {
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
        return when (val r = getListing({ src -> "/rest/v1/$src?select=$COLUMNS&user_id=eq.$me&order=created_at.desc&limit=100" }, signedIn = true)) {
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
            is Outcome.Ok -> Outcome.Ok(uuidReply(r.value))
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
     * Two steps: the file goes into the identity's folder in the bucket, then the listing is added.
     * If the listing is refused the file is taken out again, so a failed share leaves nothing behind.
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
        return when (val r = call("POST", "/rest/v1/toys", body, signedIn = true, prefer = "return=representation")) {
            is Outcome.Failed -> { removeFile(path); r }
            is Outcome.Ok -> parseArray(r.value)?.let { parseRows(it).first.firstOrNull() }
                ?.let { Outcome.Ok(it.copy(toy = toy)) } ?: run { removeFile(path); Outcome.Failed(Failure.SERVER, "unreadable reply") }
        }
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
            is Outcome.Ok -> parseArray(r.value)?.let { parseRows(it).first.firstOrNull() }?.let { Outcome.Ok(it.copy(toy = toy)) } ?: Outcome.Failed(Failure.NOT_FOUND)
        }
    }

    /** Takes down the listing, then the file. Somebody else's toy is "not found": the server hides it. */
    fun delete(item: GalleryToy): Outcome<Unit> {
        if (!UUID_RE.matches(item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        return when (val r = call("DELETE", "/rest/v1/toys?id=eq.${item.id}", signedIn = true, prefer = "return=representation")) {
            is Outcome.Failed -> r
            is Outcome.Ok -> if (runCatching { Json.parseToJsonElement(r.value).jsonArray.isEmpty() }.getOrDefault(true)) {
                Outcome.Failed(Failure.NOT_FOUND)
            } else {
                if (validPath(item.path, item.userId, item.id)) removeFile(item.path)
                Outcome.Ok(Unit)
            }
        }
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

    private fun removeFile(path: String) {
        // best effort: a file that cannot be removed now is still capped by the daily limit
        if (path.count { it == '/' } == 1) call("DELETE", "/storage/v1/object/$BUCKET/$path", signedIn = true, storage = true)
    }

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
        return if (r.code in 200..299) Outcome.Ok(r.body) else Outcome.Failed(classify(r.code, r.body, storage), r.body.take(200))
    }

    private fun classify(http: Int, body: String, storage: Boolean): Failure {
        val o = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
        val code = o?.get("code")?.jsonPrimitive?.content.orEmpty()
        val message = o?.get("message")?.jsonPrimitive?.content.orEmpty()
        val status = o?.get("statusCode")?.jsonPrimitive?.content?.toIntOrNull() ?: http
        return when {
            // The tables or the bucket are not there: the server has not been set up (the SQL has not
            // been run). Said apart from "that toy is gone", which means something else entirely.
            code == "PGRST205" || code == "42P01" || code == "PGRST200" || code == "PGRST202" || message.contains("schema cache", ignoreCase = true) ||
                message.contains("Bucket not found", ignoreCase = true) -> Failure.NOT_SET_UP
            http == 401 || status == 401 || code == "PGRST301" || code == "PGRST303" || message.contains("JWT", ignoreCase = true) -> Failure.SIGN_IN_REQUIRED
            // PostgREST answers both a duplicate and a foreign-key violation with 409, so the SQL
            // code decides, and a bare 409 is only the fallback
            code == "23503" -> Failure.NOT_FOUND
            code == "23505" || (http == 409 && !storage) -> Failure.ALREADY_REPORTED
            code == "P0001" && message.contains("upload limit", ignoreCase = true) -> Failure.LIMIT_REACHED
            code == "P0001" && message.contains("once a week", ignoreCase = true) -> Failure.TOO_SOON
            code == "P0001" && message.contains("recovery code", ignoreCase = true) -> Failure.BAD_CODE
            // the bucket's own rules: the only thing they refuse an honest client for is the daily limit
            storage && (status == 403 || message.contains("row-level security", ignoreCase = true)) -> Failure.LIMIT_REACHED
            storage && (status == 413 || message.contains("too large", ignoreCase = true) || message.contains("maximum allowed size", ignoreCase = true)) -> Failure.REJECTED
            storage && (status == 404 || message.contains("not found", ignoreCase = true)) -> Failure.NOT_FOUND
            code == "42501" || code == "23514" || http == 403 || http == 400 -> Failure.REJECTED
            http == 404 -> Failure.NOT_FOUND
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
