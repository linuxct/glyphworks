package space.linuxct.glyphworks.community

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyStore

private const val CREATOR_NAME_BACKFILLED = "communityCreatorNameBackfilled"

/** Something to tell the person, as a string resource so it can be translated. */
data class Say(@StringRes val res: Int, val args: List<Any> = emptyList())

@get:StringRes
val ModerationStatus.description: Int get() = when (this) {
    ModerationStatus.PENDING -> R.string.community_status_pending
    ModerationStatus.APPROVED -> R.string.community_status_approved
    ModerationStatus.HIDDEN -> R.string.community_status_hidden
}

/** Gets a Cloudflare Turnstile answer from the person, or null if they backed out. */
fun interface CaptchaProvider { suspend fun token(): String? }

/** Lets the screen show Turnstile when the controller asks for it. */
class CaptchaGate : CaptchaProvider {
    var pending by mutableStateOf<CompletableDeferred<String?>?>(null)
        private set

    override suspend fun token(): String? {
        val ask = CompletableDeferred<String?>()
        pending = ask
        return try { ask.await() } finally { pending = null }
    }

    fun answer(token: String?) { pending?.complete(token) }
}

/**
 * Everything the Community tab does, with no UI in it. Network work runs on [io]; the state the
 * screen reads is written back on the caller's dispatcher. Browsing and installing need nothing;
 * sharing, deleting and reporting first make sure there is an anonymous identity, asking for the
 * Turnstile check once if there is not.
 */
class CommunityController(
    private val client: ToyGalleryClient,
    private val auth: CommunityAuth,
    private val store: ToyStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    val configured: Boolean = true,
    private val captcha: CaptchaProvider = CaptchaProvider { null },
    private val needsCaptcha: Boolean = false,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
    /** Where an installed animation goes: the Create tab's designs. */
    private val saveDesign: (space.linuxct.glyphworks.core.design.Design) -> Boolean = { false },
    /** Makes a new recovery code. Tests pass a fixed one. */
    private val newCode: () -> String = { RecoveryCode.generate() },
    private val creatorPrefs: Prefs? = null,
) {
    /** Show only toys or only animations; null shows both. */
    var filter by mutableStateOf<CommunityKind?>(null)
        private set

    var query by mutableStateOf("")
        private set
    var items by mutableStateOf<List<GalleryToy>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var hasListingResult by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var skipped by mutableStateOf(0)
        private set
    var error by mutableStateOf<Say?>(null)
        private set
    var message by mutableStateOf<Say?>(null)
    var account by mutableStateOf<CommunitySession?>(null)
        private set
    /** The recovery code this phone holds, or null before the first share. Whoever has it can take over what you shared. */
    var recoveryCode by mutableStateOf(client.owners.load()?.secret?.takeIf { it.isNotEmpty() })
        private set

    /** The owner this phone shares as, once the server has confirmed it. A toy is yours if it belongs to this. */
    var ownerId by mutableStateOf(client.ownerId())
        private set

    /** The name chosen for this identity, or null. The server owns it; this is what it last said. */
    var username by mutableStateOf<String?>(null)
        private set
    var installed by mutableStateOf<Set<String>>(emptySet())
        private set
    var busy by mutableStateOf(false)
        private set

    private var offset = 0
    private var generation = 0

    fun failureText(f: Outcome.Failed): Say = Say(
        when (f.kind) {
            Failure.NOT_CONFIGURED -> R.string.community_err_not_configured
            Failure.NOT_SET_UP -> R.string.community_err_not_set_up
            Failure.NETWORK -> R.string.community_err_network
            Failure.SIGN_IN_REQUIRED -> R.string.community_err_sign_in
            Failure.LIMIT_REACHED -> R.string.community_err_limit
            Failure.ALREADY_SHARED -> R.string.community_err_already_shared
            Failure.ALREADY_REPORTED -> R.string.community_err_already_reported
            Failure.NOT_FOUND -> R.string.community_err_not_found
            Failure.REJECTED -> R.string.community_err_rejected
            Failure.SERVER -> R.string.community_err_server
            Failure.NAME_TAKEN -> R.string.community_err_name_taken
            Failure.BAD_CODE -> R.string.community_err_bad_code
            Failure.TOO_SOON -> R.string.community_err_too_soon
            Failure.NOT_OWNER -> R.string.community_err_not_owner
            Failure.RESTORE_REQUIRED -> R.string.community_owner_restore_required
            Failure.SHARE_UNCONFIRMED -> R.string.community_err_share_unconfirmed
        },
    )

    fun showOnly(kind: CommunityKind?) { if (kind != filter) { filter = kind; reload() } }

    /** A new search, from the top. */
    fun search(text: String) { query = text; reload() }

    fun refresh() { if (!loading) loadFirstPage(pulled = true) }

    /** The page may be composed before the user visits it. Load once on the first visit. */
    internal fun openGallery() {
        if (!hasListingResult && !loading) reload()
    }

    fun reload() = loadFirstPage(pulled = false)

    private fun loadFirstPage(pulled: Boolean) {
        if (!configured) return
        val mine = ++generation
        offset = 0
        refreshing = pulled
        loading = true
        scope.launch {
            error = null
            val r = withContext(io) { client.list(query, 0, kind = filter) }
            if (mine != generation) return@launch           // a newer search superseded this one
            when (r) {
                is Outcome.Ok -> {
                    items = r.value.toys; hasMore = r.value.hasMore; skipped = r.value.skipped; offset = ToyGalleryClient.PAGE
                }
                is Outcome.Failed -> { items = emptyList(); hasMore = false; skipped = 0; error = failureText(r) }
            }
            hasListingResult = true
            refreshing = false
            loading = false
            if (r is Outcome.Ok) fetchFiles(mine)
        }
    }

    fun loadMore() {
        if (!configured || loading || !hasMore) return
        val mine = generation
        scope.launch {
            loading = true
            val r = withContext(io) { client.list(query, offset, kind = filter) }
            if (mine != generation) return@launch
            loading = false
            when (r) {
                is Outcome.Ok -> {
                    val seen = items.mapTo(HashSet()) { it.id }
                    items = items + r.value.toys.filter { it.id !in seen }
                    hasMore = r.value.hasMore; skipped += r.value.skipped; offset += ToyGalleryClient.PAGE
                    fetchFiles(mine)
                }
                is Outcome.Failed -> message = failureText(r)
            }
        }
    }

    /**
     * The listing arrives first and the toys' files after, a few at a time, so the list shows at
     * once and fills in. A file that is not a valid toy is dropped from the list; one that could
     * not be fetched is left to be tried again when it is opened.
     */
    private suspend fun fetchFiles(forGeneration: Int) {
        val missing = items.filter { it.toy == null }
        for (chunk in missing.chunked(4)) {
            val results = coroutineScope { chunk.map { item -> async { item to withContext(io) { client.fetchToy(item) } } }.awaitAll() }
            if (forGeneration != generation) return
            for ((item, r) in results) when {
                r is Outcome.Ok -> items = items.map { if (it.id == item.id) it.copy(toy = r.value) else it }
                r is Outcome.Failed && (r.kind == Failure.REJECTED || r.kind == Failure.NOT_FOUND) -> {
                    items = items.filter { it.id != item.id }; skipped++
                }
            }
        }
    }

    /** Makes sure [item]'s toy is here, fetching it if it has not arrived. Null (with a message) if it cannot. */
    private suspend fun fileOf(item: GalleryToy): Toy? {
        items.firstOrNull { it.id == item.id && it.instanceId == item.instanceId }?.toy?.let { return it }
        item.toy?.let { return it }
        return when (val r = withContext(io) { client.fetchToy(item) }) {
            is Outcome.Ok -> { items = items.map { if (it.id == item.id && it.instanceId == item.instanceId) it.copy(toy = r.value) else it }; r.value }
            is Outcome.Failed -> { message = failureText(r); null }
        }
    }

    /** Called when a toy is opened, so its preview does not wait for the rest of the list. */
    fun load(item: GalleryToy) {
        if (item.toy != null) return
        scope.launch { fileOf(item) }
    }

    fun refreshAccount() {
        scope.launch {
            account = withContext(io) { auth.session() }
            ownerId = if (account == null) null else withContext(io) { client.ownerId() }
            if (ownerId == null) username = null
            if (account != null) {
                syncOwner()
                loadUsername()
            }
        }
    }

    /** Chooses or changes the username. [onDone] runs only when the server accepted it. */
    fun setUsername(name: String, onDone: () -> Unit = {}) {
        scope.launch {
            busy = true
            try {
                if (!ensureIdentity()) return@launch
                when (val r = withContext(io) { client.setUsername(name) }) {
                    is Outcome.Ok -> {
                        applyUsername(r.value, explicitlySaved = true)
                        message = Say(R.string.community_msg_username_set, listOf(r.value))
                        onDone()
                        reload()
                    }
                    is Outcome.Failed -> message = if (r.kind == Failure.REJECTED) Say(R.string.community_err_username_rules) else failureText(r)
                }
            } finally { busy = false }
        }
    }

    private suspend fun loadUsername() {
        val result = withContext(io) { client.myUsername() }
        if (result is Outcome.Ok) applyUsername(result.value)
    }

    private fun applyUsername(name: String?, explicitlySaved: Boolean = false) {
        username = name
        val prefs = creatorPrefs ?: return
        if (name == null || (!explicitlySaved && prefs.getBoolean(CREATOR_NAME_BACKFILLED, false))) return
        if (prefs.getString(PrefKeys.CREATOR_NAME, PrefKeys.CREATOR_NAME_DEF).isBlank()) {
            prefs.putString(PrefKeys.CREATOR_NAME, name)
        }
        // Loading the profile must not undo a later decision to clear the local credit.
        prefs.putBoolean(CREATOR_NAME_BACKFILLED, true)
    }

    /**
     * An absent link can mean the login expired, not just that ownership was transferred. Keep the
     * code for explicit recovery, but never associate it with an unconfirmed (or different) owner.
     */
    private suspend fun syncOwner() {
        val rec = client.owners.load() ?: return
        if (rec.ownerId == null) return
        when (val r = withContext(io) { client.myOwner() }) {
            is Outcome.Ok -> if (r.value != rec.ownerId && client.owners.load() == rec) {
                client.owners.save(OwnerRecord(rec.secret, null, requiresRestore = true))
                ownerId = null; username = null; recoveryCode = rec.secret
            }
            is Outcome.Failed -> Unit        // offline or limited: what we have is still the best guess
        }
    }

    /** Sign-in and an owner to share as: everything that writes needs both. */
    private suspend fun ensureIdentity(): Boolean = ensureAccount() && ensureOwner()

    /**
     * The first time something is shared the phone makes a recovery code, keeps it, and has the server make an
     * owner for it. The code is written down BEFORE asking, so a reply that never arrives can be retried with the same
     * code and never leaves the server holding a code this phone does not know.
     */
    private suspend fun ensureOwner(): Boolean {
        val rec = client.owners.load()
        if (rec?.requiresRestore == true) {
            ownerId = null; username = null; recoveryCode = rec.secret
            message = Say(R.string.community_owner_restore_required)
            return false
        }
        if (rec?.ownerId != null) { ownerId = rec.ownerId; return true }
        val secret = rec?.secret?.takeIf { it.isNotEmpty() } ?: newCode().also { client.owners.save(OwnerRecord(it, null)) }
        return when (val r = withContext(io) { client.registerOwner(secret) }) {
            is Outcome.Ok -> { client.owners.save(OwnerRecord(secret, r.value)); ownerId = r.value; recoveryCode = secret; true }
            is Outcome.Failed -> { message = failureText(r); false }
        }
    }

    /** Takes back what a recovery code owns, on this account. Once a week at most. */
    fun restore(input: String, onDone: () -> Unit = {}) {
        scope.launch {
            val code = RecoveryCode.normalize(input)
            if (code == null) { message = Say(R.string.community_err_code_shape); return@launch }
            busy = true
            try {
                if (!ensureAccount()) return@launch
                when (val r = withContext(io) { client.claimOwner(code) }) {
                    is Outcome.Ok -> {
                        client.owners.save(OwnerRecord(code, r.value)); ownerId = r.value; recoveryCode = code
                        message = Say(R.string.community_msg_restored); onDone(); reload()
                        loadUsername()
                    }
                    is Outcome.Failed -> message = failureText(r)
                }
            } finally { busy = false }
        }
    }

    /** True once there is an identity to act as; asks for the Turnstile check first if there is none. */
    private suspend fun ensureAccount(): Boolean {
        withContext(io) { auth.session() }?.let {
            if (account?.userId != it.userId) {
                ownerId = withContext(io) { client.ownerId() }
                username = null
            }
            account = it
            return true
        }
        account = null; ownerId = null; username = null
        // kept but not renewable right now (rate limit, outage): wait, and never make a second identity
        if (withContext(io) { auth.isSignedIn() }) { message = Say(R.string.community_msg_identity_later); return false }
        val token = if (needsCaptcha) captcha.token() else null
        if (needsCaptcha && token == null) { message = Say(R.string.community_msg_verify_cancelled); return false }
        return when (val r = withContext(io) { auth.signInAnonymously(token) }) {
            is SignIn.Done -> {
                account = r.session
                ownerId = withContext(io) { client.ownerId() }
                true
            }
            is SignIn.Failed -> { message = Say(R.string.community_msg_sign_in_failed, listOf(r.message)); false }
        }
    }

    fun install(item: GalleryToy) {
        scope.launch {
            val toy = fileOf(item) ?: return@launch
            val animation = item.kind == CommunityKind.ANIMATION
            val ok = withContext(io) {
                // a fresh id and the current time: the copy is the person's own to edit from here.
                // A toy goes to the Toy builder; an animation becomes an ordinary design in Create.
                if (animation) saveDesign(space.linuxct.glyphworks.toyengine.ToyDesignBridge.animationDesign(toy, item.title, item.author))
                else store.save(ToyStore.newId(), item.title, toy.copy(modified = nowSec()))
            }
            if (ok) {
                installed = installed + item.id
                message = Say(R.string.community_msg_installed, listOf(item.title))
            } else message = Say(R.string.community_msg_install_failed)
        }
    }

    fun report(item: GalleryToy, reason: String, onDone: () -> Unit = {}) {
        scope.launch {
            busy = true
            try {
                if (!ensureAccount()) return@launch
                val r = withContext(io) { client.report(item.id, reason, item.instanceId) }
                message = if (r is Outcome.Failed) failureText(r) else Say(R.string.community_msg_reported)
                if (r is Outcome.Ok || (r is Outcome.Failed && r.kind == Failure.ALREADY_REPORTED)) onDone()
            } finally { busy = false }
        }
    }

    fun share(entry: ToyStore.Entry, onDone: () -> Unit = {}) = shareToy(entry.name, entry.toy, entry.id, CommunityKind.TOY, onDone)

    /** Shares [toy] under [title]. An animation is a design turned into a toy file; [kind] says which it is. */
    fun shareToy(title: String, toy: Toy, sourceId: String, kind: CommunityKind = CommunityKind.TOY, onDone: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (!ensureIdentity()) return@launch
                when (val r = withContext(io) { client.upload(title.ifBlank { if (kind == CommunityKind.ANIMATION) "Animation" else "Toy" }, toy.withAuthor(username), sourceId, kind) }) {
                    is Outcome.Ok -> submitted(r.value, onDone)
                    is Outcome.Failed -> message = failureText(r)
                }
            } finally { busy = false }
        }
    }

    suspend fun mySubmissions(): Outcome<List<GalleryToy>> = withContext(io) { client.mine() }

    /** Looks up a local source, including pending and hidden submissions. */
    suspend fun sharedByMe(sourceId: String, kind: CommunityKind): Outcome<GalleryToy?> = withContext(io) {
        when (val r = client.mine(sourceId, kind)) {
            is Outcome.Ok -> Outcome.Ok(r.value.firstOrNull { it.kind == kind && it.sourceId == sourceId })
            is Outcome.Failed -> r
        }
    }

    /** Replaces the community copy [item] (yours) with [toy], instead of adding another. */
    fun updateMine(item: GalleryToy, title: String, toy: Toy, sourceId: String, onDone: () -> Unit = {}) {
        scope.launch {
            busy = true
            try {
                if (!ensureIdentity()) return@launch
                when (val r = withContext(io) { client.update(item, title, toy.withAuthor(username), sourceId) }) {
                    is Outcome.Ok -> submitted(r.value, onDone)
                    is Outcome.Failed -> message = failureText(r)
                }
            } finally { busy = false }
        }
    }

    private fun submitted(item: GalleryToy, onDone: () -> Unit) {
        if (item.moderationStatus != ModerationStatus.APPROVED) items = items.filterNot { it.id == item.id }
        message = Say(item.moderationStatus.description, listOf(item.title))
        onDone()
        reload()
    }

    fun deleteMine(item: GalleryToy, onDone: () -> Unit = {}) {
        scope.launch {
            busy = true
            try {
                when (val r = withContext(io) { client.delete(item) }) {
                    is Outcome.Ok -> { items = items.filterNot { it.id == item.id && it.instanceId == item.instanceId }; message = Say(R.string.community_msg_deleted); onDone() }
                    is Outcome.Failed -> message = failureText(r)
                }
            } finally { busy = false }
        }
    }
}

/** The file carries the sharer's username as its author, when they have one; the listing shows the live name regardless. */
private fun Toy.withAuthor(name: String?): Toy = if (name.isNullOrBlank()) this else copy(author = name.take(space.linuxct.glyphworks.toyengine.ToyJson.MAX_AUTHOR))
