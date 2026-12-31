package space.linuxct.glyphworks.toyengine

import space.linuxct.glyphworks.core.Prefs
import java.security.MessageDigest

/** Grants belong to this installed copy, never to its name, author or exported JSON.
 * The first digest is the exact reviewed declaration (also the original storage format).
 * Subsequent digests are individual readings the person added in Blocks or Code.
 * Neither URLs nor queries are copied to device-protected preferences or diagnostics. */
internal object ToyAccess {
    private const val PREFIX = "toyDataAccess:"
    fun key(id: String) = PREFIX + id
    fun changedId(key: String) = if (key.startsWith(PREFIX)) key.removePrefix(PREFIX) else null

    private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).toHexString()

    private fun signature(requests: ToyRequests) = digest(buildString {
        for (key in requests.customKeys.sorted()) appendLine(key)
        for ((url, paths) in requests.feeds.toSortedMap()) {
            appendLine(url)
            appendLine(paths.sorted().joinToString(","))
        }
    })

    /** Keep a local edit separate from pre-existing, unreviewed sources in the same toy. */
    fun recordEdit(prefs: Prefs, id: String, before: Toy, after: Toy) {
        val old = ToyRequests.from(before)
        val next = ToyRequests.from(after)
        val prior = old.authoredKeys
        val current = next.authoredKeys
        if (old.keys == next.keys && prior == current) return
        val previous = prefs.getString(key(id), "")
        val stored = previous.split(':')
        var reviewed = stored.first()
        val wasReviewed = reviewed.isNotEmpty() && reviewed == signature(old)
        // Prioritize current choices over undo history. Never infer authorship from
        // the whole current program, a fallback edit, or the toy's modified date.
        val local = linkedSetOf<String>()
        for (key in current) {
            val hash = digest(key)
            if (key !in prior || hash in stored || (wasReviewed && key in old.keys && key !in next.keys)) local.add(hash)
        }
        // Enabling pre-existing downloaded code is not authorship. Never extend
        // a reviewed signature over such a query, even inside a reviewed parent.
        if (wasReviewed && old.feeds == next.feeds &&
            next.customKeys.all { it in old.keys || digest(it) in local }) {
            reviewed = signature(next)
        }
        for (hash in stored.drop(1)) {
            if (local.size >= 64) break
            local.add(hash)
        }
        val updated = buildString {
            append(reviewed)
            for (hash in local) append(':').append(hash)
        }
        if (updated != previous) prefs.putString(key(id), updated)
    }

    /** Returns the original declaration for full access, a restricted one for mixed
     * authorship, or null. A partial grant never contains a website. */
    fun permitted(prefs: Prefs, id: String, requests: ToyRequests): ToyRequests? {
        val stored = prefs.getString(key(id), "")
        if (stored.isEmpty()) return null
        val reviewed = stored.substringBefore(':')
        if (reviewed.isNotEmpty() && reviewed == signature(requests)) return requests
        if (':' !in stored) return null
        val local = stored.substringAfter(':').split(':').toSet()
        val keys = requests.keys.filter { digest(it) in local }
        if (keys.isEmpty()) return null
        if (requests.feeds.isEmpty() && keys.containsAll(requests.customKeys)) return requests
        return requests.onlyReadings(keys)
    }

    fun allowed(prefs: Prefs, id: String, requests: ToyRequests) = permitted(prefs, id, requests) === requests

    fun allow(prefs: Prefs, id: String, requests: ToyRequests) {
        val local = prefs.getString(key(id), "").substringAfter(':', "")
        val reviewed = signature(requests)
        prefs.putString(key(id), if (local.isEmpty()) reviewed else "$reviewed:$local")
    }

    fun revoke(prefs: Prefs, id: String) = prefs.remove(key(id))
}
