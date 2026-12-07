package space.linuxct.glyphworks.community

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.toyengine.ToyJson
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID

/** What a shared item is: an interactive toy, or a plain animation (which installs into Create as a design). */
enum class CommunityKind(val id: String) {
    TOY("toy"), ANIMATION("animation");

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } }
}

enum class ModerationStatus(val wire: String) {
    PENDING("pending"), APPROVED("approved"), HIDDEN("hidden"),
}

data class GalleryToy(
    val id: String,
    val userId: String,
    val title: String,
    val author: String,
    val createdAt: String,
    val toy: Toy? = null,
    val kind: CommunityKind = CommunityKind.TOY,
    val moderationStatus: ModerationStatus = ModerationStatus.APPROVED,
    /** Only returned to the owner; scoped by publisher and [kind]. */
    val sourceId: String? = null,
    /** Distinguishes two lifetimes of the same publication UUID. */
    val instanceId: String? = null,
)

enum class Failure { NOT_CONFIGURED, NOT_SET_UP, NETWORK, SIGN_IN_REQUIRED, LIMIT_REACHED, ALREADY_SHARED, ALREADY_REPORTED, NOT_FOUND, REJECTED, SERVER, NAME_TAKEN, BAD_CODE, TOO_SOON, NOT_OWNER, RESTORE_REQUIRED, SHARE_UNCONFIRMED }

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Failed(val kind: Failure, val detail: String = "") : Outcome<Nothing>
}

data class GalleryPage(val toys: List<GalleryToy>, val skipped: Int, val hasMore: Boolean)

/** Public reads never need an account. Writes are authorized and committed atomically by the server. */
class ToyGalleryClient(
    private val config: CommunityConfig,
    private val http: HttpTransport,
    private val auth: CommunityAuth,
    val owners: OwnerStore,
) {
    companion object {
        const val PAGE = 20
        const val MAX_TITLE = 48
        const val MAX_REASON = 280
        val REASONS = listOf("inappropriate", "broken", "spam", "other")
        private val UUID_RE = CommunityAuth.UUID
        private val INSTANCE_ID = Regex("[0-9a-f]{32}")
        val USERNAME_RE = Regex("^[A-Za-z0-9_.-]{3,20}$")
        private val OFFICIAL = Regex("^(glyphworks|glyph[-_. ]?works|admin|administrator|moderator|official|staff|support|nothing)", RegexOption.IGNORE_CASE)

        // The v1 service limits titles by Unicode code points, not UTF-16 code units.
        private fun titleFits(s: String) = s.length <= MAX_TITLE || s.codePointCount(0, s.length) <= MAX_TITLE

        internal fun shareTitle(title: String): String {
            val clean = title.trim()
            return if (titleFits(clean)) clean else clean.substring(0, clean.offsetByCodePoints(0, MAX_TITLE)).trimEnd()
        }

        /** Null if [name] can be a username, otherwise what is wrong with it. The server checks the same rules. */
        fun usernameProblem(name: String): String? = when {
            !USERNAME_RE.matches(name) -> "shape"
            OFFICIAL.containsMatchIn(name) -> "official"
            else -> null
        }
    }

    fun list(query: String?, offset: Int, limit: Int = PAGE, kind: CommunityKind? = null): Outcome<GalleryPage> {
        val size = limit.coerceIn(1, 100)
        val path = buildString {
            append("/v1/toys?limit=${size + 1}&offset=${offset.coerceAtLeast(0)}")
            query?.trim()?.take(40)?.takeIf { it.isNotEmpty() }?.let { append("&q=" + URLEncoder.encode(it, "UTF-8")) }
            kind?.let { append("&kind=${it.id}") }
        }
        return call("GET", path).mapReply { text ->
            val rows = json(text) as? JsonArray ?: return@mapReply null
            val count = minOf(size, rows.size)
            val toys = buildList(count) {
                for (i in 0 until count) parseRow(rows[i] as? JsonObject, public = true)?.let { add(it) }
            }
            GalleryPage(toys, count - toys.size, rows.size > size)
        }
    }

    fun fetchToy(item: GalleryToy): Outcome<Toy> {
        if (item.moderationStatus != ModerationStatus.APPROVED || !UUID_RE.matches(item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        return when (val r = call("GET", "/v1/toys/${item.id}", instanceId = item.instanceId)) {
            is Outcome.Failed -> r
            is Outcome.Ok -> when (val d = ToyJson.decode(r.value)) {
                is ToyJson.Result.Ok -> Outcome.Ok(d.toy)
                is ToyJson.Result.Invalid -> Outcome.Failed(Failure.REJECTED, d.reason)
            }
        }
    }

    fun ownerId(): String? = owners.load()?.ownerId

    fun mine(sourceId: String? = null, kind: CommunityKind? = null): Outcome<List<GalleryToy>> {
        val record = owners.load()
        if (record?.requiresRestore == true) return Outcome.Failed(Failure.RESTORE_REQUIRED)
        if (record == null && !auth.isSignedIn()) return Outcome.Ok(emptyList())
        // A signed-in reporter may not have a publisher yet. A registration reply
        // may also have been lost. Only the server can distinguish those states.
        val owner = record?.ownerId ?: when (val lookup = myOwner()) {
            is Outcome.Ok -> lookup.value ?: return Outcome.Ok(emptyList())
            is Outcome.Failed -> return lookup
        }
        val pageSize = 100
        val path = buildString {
            append("/v1/toys/mine?limit=$pageSize")
            sourceId?.let { append("&source_id=" + URLEncoder.encode(it, "UTF-8")) }
            kind?.let { append("&kind=${it.id}") }
        }
        val items = ArrayList<GalleryToy>()
        var offset = 0
        while (true) {
            val response = call("GET", "$path&offset=$offset", signedIn = true)
            val rows = when (response) {
                is Outcome.Failed -> return response
                is Outcome.Ok -> json(response.value) as? JsonArray ?: return Outcome.Failed(Failure.SERVER)
            }
            for (row in rows) {
                val item = parseRow(row as? JsonObject) ?: return Outcome.Failed(Failure.SERVER)
                if (item.userId == owner) items.add(item)
            }
            if (rows.size < pageSize) return Outcome.Ok(items)
            offset += rows.size
        }
    }

    fun registerOwner(secret: String) = ownerCall("register", secret)
    fun claimOwner(secret: String) = ownerCall("claim", secret)

    private fun ownerCall(action: String, secret: String): Outcome<String> {
        if (RecoveryCode.normalize(secret) != secret) return Outcome.Failed(Failure.REJECTED, "code")
        val body = buildJsonObject { put("code", secret) }
        return call("POST", "/v1/owner/$action", body.toString(), signedIn = true).mapReply(::uuidReply)
    }

    fun myOwner(): Outcome<String?> = when (val r = call("GET", "/v1/owner", signedIn = true)) {
        is Outcome.Ok -> if (r.value.trim() == "null") Outcome.Ok(null) else r.mapReply(::uuidReply)
        is Outcome.Failed -> r
    }

    private fun uuidReply(text: String) = (json(text) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(UUID_RE::matches)?.lowercase()

    fun myUsername(): Outcome<String?> = when (val r = call("GET", "/v1/profile", signedIn = true)) {
        is Outcome.Failed -> r
        is Outcome.Ok -> {
            val name = (json(r.value) as? JsonObject)?.get("username")
            when {
                name == JsonNull -> Outcome.Ok(null)
                name is JsonPrimitive && name.isString && usernameProblem(name.content) == null -> Outcome.Ok(name.content)
                else -> Outcome.Failed(Failure.SERVER)
            }
        }
    }

    fun setUsername(name: String): Outcome<String> {
        val clean = name.trim()
        if (usernameProblem(clean) != null) return Outcome.Failed(Failure.REJECTED, "name")
        val body = buildJsonObject { put("username", clean) }
        return call("PUT", "/v1/profile", body.toString(), signedIn = true).mapReply {
            (json(it) as? JsonObject)?.string("username")?.takeIf { stored -> usernameProblem(stored) == null }
        }
    }

    fun upload(title: String, toy: Toy, sourceId: String, kind: CommunityKind = CommunityKind.TOY) =
        publish(null, title, toy, kind, sourceId)

    fun update(item: GalleryToy, title: String, toy: Toy, sourceId: String) = publish(item, title, toy, item.kind, sourceId)

    private fun publish(item: GalleryToy?, title: String, toy: Toy, kind: CommunityKind, sourceId: String): Outcome<GalleryToy> {
        val owner = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        if (item != null && !UUID_RE.matches(item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        if (item != null && owner != item.userId) return Outcome.Failed(Failure.NOT_OWNER)
        val clean = shareTitle(title)
        if (clean.isEmpty()) return Outcome.Failed(Failure.REJECTED, "title")
        if (!DesignCodec.isSafeId(sourceId)) return Outcome.Failed(Failure.REJECTED, "source")
        val payload = ToyJson.encode(toy)
        if (payload.toByteArray(Charsets.UTF_8).size > ToyBudget.MAX_BYTES) return Outcome.Failed(Failure.REJECTED, "size")
        val id = item?.id ?: UUID.randomUUID().toString()
        val body = buildJsonObject {
            if (item == null) put("id", id)
            put("source_id", sourceId)
            put("title", clean); put("kind", kind.id); put("toy", Json.parseToJsonElement(payload))
        }.toString()
        fun send() = call(if (item == null) "POST" else "PUT", if (item == null) "/v1/toys" else "/v1/toys/$id", body, signedIn = true, instanceId = item?.instanceId).mapReply {
            parseRow(json(it) as? JsonObject)?.takeIf { row ->
                row.id == id && row.userId == owner && row.title == clean && row.kind == kind && row.sourceId == sourceId &&
                    (item?.instanceId == null || row.instanceId == item.instanceId)
            }
        }
        val result = send()
        if (item != null || result !is Outcome.Failed || (result.kind != Failure.NETWORK && result.kind != Failure.SERVER)) return result
        // The server compares the owner and the complete request for this UUID before acknowledging a replay.
        // Never generate a second UUID or remove the possibly committed share to reconcile a lost reply.
        return send().takeIf { it is Outcome.Ok } ?: Outcome.Failed(Failure.SHARE_UNCONFIRMED)
    }

    fun delete(item: GalleryToy): Outcome<Unit> {
        if (!UUID_RE.matches(item.id)) return Outcome.Failed(Failure.NOT_FOUND)
        val owner = ownerId() ?: return Outcome.Failed(Failure.SIGN_IN_REQUIRED)
        if (owner != item.userId) return Outcome.Failed(Failure.NOT_OWNER)
        return call("DELETE", "/v1/toys/${item.id}", signedIn = true, noContent = true, instanceId = item.instanceId).mapReply { Unit }
    }

    fun report(toyId: String, reason: String, instanceId: String? = null): Outcome<Unit> {
        if (!UUID_RE.matches(toyId)) return Outcome.Failed(Failure.NOT_FOUND)
        val clean = reason.trim().take(MAX_REASON)
        if (clean.isEmpty()) return Outcome.Failed(Failure.REJECTED, "reason")
        val body = buildJsonObject { put("reason", clean) }
        return call("POST", "/v1/toys/$toyId/reports", body.toString(), signedIn = true, noContent = true, instanceId = instanceId).mapReply { Unit }
    }

    private fun call(method: String, path: String, body: String? = null, signedIn: Boolean = false, noContent: Boolean = false, instanceId: String? = null): Outcome<String> {
        if (!config.isConfigured) return Outcome.Failed(Failure.NOT_CONFIGURED)
        val session = if (signedIn) auth.session() ?: return Outcome.Failed(if (auth.isSignedIn()) Failure.NETWORK else Failure.SIGN_IN_REQUIRED) else null
        val headers = buildMap {
            put("Accept", "application/json")
            if (session != null) put("Authorization", "Bearer ${session.accessToken}")
            if (body != null) put("Content-Type", "application/json")
            if (instanceId != null) put("X-GlyphWorks-Instance", instanceId)
        }
        val r = try { http.execute(HttpRequest(method, config.baseUrl + path, headers, body)) } catch (e: IOException) { return Outcome.Failed(Failure.NETWORK, e.message.orEmpty()) }
        if (r.code in 200..299) return if (!noContent || r.code == 204) Outcome.Ok(r.body) else Outcome.Failed(Failure.SERVER)
        if (r.code >= 500) return Outcome.Failed(Failure.SERVER)
        val failure = when ((json(r.body) as? JsonObject)?.string("code")) {
            "unauthorized" -> Failure.SIGN_IN_REQUIRED
            "forbidden" -> Failure.NOT_OWNER
            "limit" -> Failure.LIMIT_REACHED
            "already_shared" -> Failure.ALREADY_SHARED
            "already_reported" -> Failure.ALREADY_REPORTED
            "not_found" -> Failure.NOT_FOUND
            "name_taken" -> Failure.NAME_TAKEN
            "bad_code" -> Failure.BAD_CODE
            "too_soon" -> Failure.TOO_SOON
            "invalid", "conflict" -> Failure.REJECTED
            else -> if (r.code == 404) Failure.NOT_SET_UP else Failure.SERVER
        }
        return Outcome.Failed(failure)
    }

    private inline fun <T : Any> Outcome<String>.mapReply(decode: (String) -> T?): Outcome<T> = when (this) {
        is Outcome.Failed -> this
        is Outcome.Ok -> decode(value)?.let { Outcome.Ok(it) } ?: Outcome.Failed(Failure.SERVER, "unreadable reply")
    }

    private fun json(text: String) = try { Json.parseToJsonElement(text) } catch (_: IllegalArgumentException) { null }
    private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun parseRow(o: JsonObject?, public: Boolean = false): GalleryToy? {
        o ?: return null
        val id = o.string("id")?.takeIf(UUID_RE::matches)?.lowercase() ?: return null
        val owner = o.string("user_id")?.takeIf(UUID_RE::matches)?.lowercase() ?: return null
        val title = o.string("title")?.trim()?.takeIf { it.isNotEmpty() && titleFits(it) } ?: return null
        val kind = CommunityKind.of(o.string("kind")) ?: return null
        val author = o.string("author")?.takeIf { it.isEmpty() || usernameProblem(it) == null } ?: return null
        // Only the public listing endpoint vouches for visibility when no status is supplied.
        val status = if (public && "moderation_status" !in o) ModerationStatus.APPROVED else {
            val wire = o.string("moderation_status") ?: return null
            ModerationStatus.entries.firstOrNull { it.wire == wire } ?: return null
        }
        if (public && status != ModerationStatus.APPROVED) return null
        val instance = if ("instance_id" !in o) null else o.string("instance_id")?.takeIf(INSTANCE_ID::matches) ?: return null
        val source = if (public || "source_id" !in o) null else o.string("source_id")?.takeIf(DesignCodec::isSafeId) ?: return null
        return GalleryToy(id, owner, title, author, o.string("created_at") ?: return null, kind = kind, moderationStatus = status, sourceId = source, instanceId = instance)
    }
}
