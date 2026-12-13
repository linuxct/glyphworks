package space.linuxct.glyphworks.toyengine

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/**
 * The user's toys on disk. One `<id>.json` per toy holds exactly the compact payload that the
 * gallery would carry; `<id>.name` holds its title, which the payload has no field for.
 * Writes go through a temp file and a rename, so a crash never leaves half a toy.
 */
class ToyStore internal constructor(private val dir: File, private val rename: (File, File) -> Boolean) {
    constructor(dir: File) : this(dir, File::renameTo)

    val directory: File get() = dir

    data class Entry(val id: String, val name: String, val toy: Toy)

    companion object {
        const val MAX_NAME = 48
        private val SAFE_ID = Regex("[0-9a-f]{32}")
        // The builder and the feed each open this directory. Share bounded locks, not one
        // monitor per store (or a permanent map entry for every toy ever created).
        private val locks = Array(32) { Any() }
        private fun lock(id: String) = locks[id.hashCode() and (locks.size - 1)]
        fun newId(): String = UUID.randomUUID().toString().replace("-", "")
        fun isSafeId(id: String) = SAFE_ID.matches(id)
    }

    private fun json(id: String) = File(dir, "$id.json")
    private fun nameFile(id: String) = File(dir, "$id.name")

    private val deletionListeners = CopyOnWriteArrayList<(String) -> Unit>()
    internal fun addDeletionListener(listener: (String) -> Unit) { deletionListeners.add(listener) }
    internal fun storedIds(): Set<String> = dir.list().orEmpty().mapNotNull { name ->
        name.takeIf { it.endsWith(".json") }?.removeSuffix(".json")?.takeIf(::isSafeId)
    }.toSet()

    private val changeListeners = CopyOnWriteArrayList<() -> Unit>()
    fun addChangeListener(listener: () -> Unit) { changeListeners.add(listener) }
    fun removeChangeListener(listener: () -> Unit) { changeListeners.remove(listener) }

    private fun notifyIfChanged(changed: Boolean) {
        if (changed) changeListeners.forEach { runCatching(it) }
    }

    /** Writes the toy. Returns false for an unsafe id, a toy over the cap, or an I/O failure. */
    fun save(id: String, name: String, toy: Toy): Boolean {
        if (!isSafeId(id)) return false
        val bytes = ToyJson.encode(toy).toByteArray(Charsets.UTF_8)
        if (bytes.size > ToyBudget.MAX_BYTES) return false
        return synchronized(lock(id)) {
            try {
                if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return false
                saveFiles(id, name.trim().take(MAX_NAME), bytes)
                true
            } catch (_: IOException) { false }
        }.also(::notifyIfChanged)
    }

    fun load(id: String): Entry? {
        if (!isSafeId(id)) return null
        return synchronized(lock(id)) {
            try {
                recoverTitle(id)
                val toy = (ToyJson.decode(json(id).readText(Charsets.UTF_8)) as? ToyJson.Result.Ok)?.toy ?: return null
                Entry(id, nameFile(id).takeIf { it.isFile }?.readText(Charsets.UTF_8).orEmpty(), toy)
            } catch (_: IOException) { null }
        }
    }

    /** Newest edit first. Unreadable files are skipped, never fatal. */
    fun list(): List<Entry> =
        (dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty())
            .mapNotNull { load(it.name.removeSuffix(".json")) }
            .sortedWith(compareByDescending<Entry> { it.toy.modified }.thenBy { it.id })

    fun delete(id: String): Boolean {
        if (!isSafeId(id)) return false
        return synchronized(lock(id)) {
            try {
                recoverTitle(id)
                val payload = json(id)
                if (!payload.isFile || !payload.delete()) return false
                nameFile(id).delete()
                true
            } catch (_: IOException) { false }
        }.also { deleted ->
            if (deleted) deletionListeners.forEach { runCatching { it(id) } }
            notifyIfChanged(deleted)
        }
    }

    private fun replace(staged: File, target: File) {
        // Same-directory rename replaces atomically on Android. Never unlink the target to
        // force a failed rename through: it may be the only good copy.
        if (!rename(staged, target)) throw IOException("Could not replace ${target.name}")
    }

    private fun saveFiles(id: String, name: String, bytes: ByteArray) {
        recoverTitle(id)
        val payload = json(id)
        val staged = File(dir, "$id.json.tmp")
        val title = nameFile(id)
        val stagedTitle = File(dir, "$id.name.tmp")
        try {
            staged.writeBytes(bytes)
            val oldName = if (title.exists()) title.readText() else null
            if (name != oldName) {
                stagedTitle.writeText(name)
                val backup = File(dir, "$id.name.bak")
                if (oldName != null) replace(title, backup) else Files.createFile(backup.toPath())
                replace(stagedTitle, title)
            }
            replace(staged, payload)
        } finally {
            stagedTitle.delete()
            // If rollback itself fails, leave both the backup and the staged file for recovery.
            recoverTitle(id)
            staged.delete()
        }
    }

    // The JSON rename commits the pair: while the staged JSON still exists, the backup
    // is the previous title (blank for legacy toys without a sidecar). Also runs after
    // process death so a failed/interrupted edit cannot give the old toy the new title.
    private fun recoverTitle(id: String) {
        val backup = File(dir, "$id.name.bak")
        if (!backup.isFile) return
        val staged = File(dir, "$id.json.tmp")
        if (staged.exists()) {
            if (json(id).isFile) {
                replace(backup, nameFile(id))
                return
            }
            Files.deleteIfExists(nameFile(id).toPath()) // interrupted first save
        }
        Files.delete(backup.toPath())
    }
}

/** Debounce, rename, playback and close all flush this same latest edit, never a captured old one. */
internal class PendingToySave(private val persist: (ToyStore.Entry) -> Boolean) {
    private val pending = AtomicReference<ToyStore.Entry?>()

    fun update(entry: ToyStore.Entry) = pending.set(entry)

    @Synchronized fun flush(): Boolean {
        val entry = pending.get() ?: return true
        if (!persist(entry)) return false
        pending.compareAndSet(entry, null) // an edit arriving during I/O still needs a flush
        return true
    }
}
