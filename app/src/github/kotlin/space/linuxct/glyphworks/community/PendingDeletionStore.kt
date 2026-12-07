package space.linuxct.glyphworks.community

import android.content.Context

enum class DeletionStage { LISTING, FILE }

/** One project's outstanding removals. Store only owner/toy IDs, never paths, tokens or recovery codes. */
interface PendingDeletionStore {
    fun entries(owner: String): Map<String, DeletionStage>
    fun save(owner: String, id: String, stage: DeletionStage): Boolean
    fun remove(owner: String, id: String): Boolean
}

class PrefsPendingDeletionStore(context: Context, config: CommunityConfig) : PendingDeletionStore {
    private val prefs = config.preferences(context, "deletions")

    override fun entries(owner: String): Map<String, DeletionStage> = buildMap {
        val prefix = "$owner/"
        for ((key, listing) in prefs.all) {
            if (key.startsWith(prefix) && listing is Boolean) {
                put(key.removePrefix(prefix), if (listing) DeletionStage.LISTING else DeletionStage.FILE)
            }
        }
    }

    // commit(), not apply(): no destructive request may start until the intent is on disk.
    @Suppress("ApplySharedPref")
    override fun save(owner: String, id: String, stage: DeletionStage): Boolean =
        prefs.edit().putBoolean("$owner/$id", stage == DeletionStage.LISTING).commit()

    @Suppress("ApplySharedPref")
    override fun remove(owner: String, id: String): Boolean = prefs.edit().remove("$owner/$id").commit()
}
