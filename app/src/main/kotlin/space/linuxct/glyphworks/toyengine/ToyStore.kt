package space.linuxct.glyphworks.toyengine

import java.io.File
import java.util.UUID

/**
 * The user's toys on disk. One `<id>.json` per toy holds exactly the compact payload that the
 * gallery would carry; `<id>.name` holds its title, which the payload has no field for.
 * Writes go through a temp file and a rename, so a crash never leaves half a toy.
 */
class ToyStore(private val dir: File) {
    val directory: File get() = dir

    data class Entry(val id: String, val name: String, val toy: Toy)

    companion object {
        const val MAX_NAME = 48
        private val SAFE_ID = Regex("[0-9a-f]{32}")
        fun newId(): String = UUID.randomUUID().toString().replace("-", "")
        fun isSafeId(id: String) = SAFE_ID.matches(id)
    }

    private fun json(id: String) = File(dir, "$id.json")
    private fun nameFile(id: String) = File(dir, "$id.name")

    /** Writes the toy. Returns false for an unsafe id, a toy over the cap, or an I/O failure. */
    fun save(id: String, name: String, toy: Toy): Boolean {
        if (!isSafeId(id)) return false
        val text = ToyJson.encode(toy)
        if (text.toByteArray(Charsets.UTF_8).size > ToyBudget.MAX_BYTES) return false
        return try {
            dir.mkdirs()
            atomicWrite(json(id), text)
            atomicWrite(nameFile(id), name.trim().take(MAX_NAME))
            true
        } catch (_: java.io.IOException) { false }
    }

    fun load(id: String): Entry? {
        if (!isSafeId(id)) return null
        return try {
            val toy = (ToyJson.decode(json(id).readText(Charsets.UTF_8)) as? ToyJson.Result.Ok)?.toy ?: return null
            Entry(id, nameFile(id).takeIf { it.isFile }?.readText(Charsets.UTF_8).orEmpty(), toy)
        } catch (_: java.io.IOException) { null }
    }

    /** Newest edit first. Unreadable files are skipped, never fatal. */
    fun list(): List<Entry> =
        (dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty())
            .mapNotNull { load(it.name.removeSuffix(".json")) }
            .sortedWith(compareByDescending<Entry> { it.toy.modified }.thenBy { it.id })

    fun delete(id: String): Boolean {
        if (!isSafeId(id)) return false
        val a = json(id).delete(); nameFile(id).delete()
        return a
    }

    private fun atomicWrite(target: File, text: String) {
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) throw java.io.IOException("rename failed") }
    }
}
