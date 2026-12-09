package space.linuxct.glyphworks.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import space.linuxct.glyphworks.core.DebugLog
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.toyengine.ToyDocument
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.R
import java.io.File

// The document codecs own validation; these adapters only open the requested content URI.
// Everything that touches a stream blocks. Callers are on `Dispatchers.IO`.

internal const val DESIGN_MIME = "application/json"

private const val JSON_EXTENSION = ".json"

private const val MAX_BASE_NAME = 48

// Must match the path in `res/xml/file_paths.xml` that the `FileProvider` exposes.
private const val SHARE_DIR = "shared"

private const val SHARE_CACHE_MAX_AGE_MS = 24L * 60 * 60 * 1000

private const val TAG = "DesignTransfer"

internal fun designFileName(design: Design): String = jsonFileName(design.name, design.id, "design")

internal fun toyFileName(entry: ToyStore.Entry): String = jsonFileName(entry.name, entry.id, "toy")

private fun jsonFileName(name: String, id: String, fallback: String): String =
    sanitiseFileBaseName(name).ifEmpty { sanitiseFileBaseName(id) }.ifEmpty { fallback } + JSON_EXTENSION

/** Keeps letters and digits, turns every run of anything else into one hyphen. */
internal fun sanitiseFileBaseName(raw: String): String {
    val out = StringBuilder(minOf(raw.length, MAX_BASE_NAME))
    var pendingSeparator = false
    for (ch in raw) {
        if (ch.isLetterOrDigit()) {
            if (pendingSeparator && out.isNotEmpty()) out.append('-')
            pendingSeparator = false
            out.append(ch)
            if (out.length >= MAX_BASE_NAME) break
        } else {
            pendingSeparator = true
        }
    }
    return out.toString()
}

/** An import keeps its author and `createdAt`; only this phone's copy is new. */
internal fun importedDesign(incoming: Design, freshId: String, importedAt: String): Design =
    incoming.copy(id = freshId, modifiedAt = importedAt)

internal fun importLibraryUri(
    context: Context, uri: Uri, designs: DesignStore, toys: ToyStore, panelSize: Int,
): ImportOutcome = try {
    context.contentResolver.openInputStream(uri)?.use {
        importLibraryDocument(it, panelSize, designs, toys, context.getString(R.string.create_import_save_failed))
    } ?: ImportOutcome.Failed(DesignCodec.REASON_UNREADABLE)
} catch (e: Exception) {
    DebugLog.w(TAG, "import from $uri failed: ${e.message}")
    ImportOutcome.Failed(DesignCodec.REASON_UNREADABLE)
}

internal fun writeDesign(context: Context, uri: Uri, design: Design): Boolean =
    writeJsonDocument(context, uri, DesignCodec.encode(design))

internal fun writeJsonDocument(context: Context, uri: Uri, document: String): Boolean = try {
    // "wt" truncates first, so overwriting a longer file leaves no tail behind. Some
    // providers reject the mode, and then the file has to do.
    val stream = try {
        context.contentResolver.openOutputStream(uri, "wt")
    } catch (e: Exception) {
        context.contentResolver.openOutputStream(uri)
    }
    if (stream == null) {
        false
    } else {
        stream.use {
            it.write(document.toByteArray(Charsets.UTF_8))
            it.flush()
        }
        true
    }
} catch (e: Exception) {
    DebugLog.w(TAG, "export failed: ${e.message}")
    false
}

internal fun shareCacheDir(context: Context): File = File(context.cacheDir, SHARE_DIR)

internal fun writeShareCopy(context: Context, item: LibraryItem): Uri? {
    var copy: File? = null
    return try {
        val (name, document) = when (item) {
            is LibraryItem.Animation -> designFileName(item.design) to DesignCodec.encode(item.design)
            is LibraryItem.Interactive -> toyFileName(item.entry) to ToyDocument.encode(item.entry)
        }
        val dir = shareCacheDir(context)
        dir.mkdirs()
        // A grant must keep referring to the original snapshot, even after another identically
        // named item is shared. Only the provider's display name comes from the user's title.
        val file = File.createTempFile("share-", JSON_EXTENSION, dir)
        copy = file
        file.writeText(document, Charsets.UTF_8)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file, name)
    } catch (e: Exception) {
        copy?.delete()
        DebugLog.w(TAG, "share copy of ${item.id} failed: ${e.message}")
        null
    }
}

// The grant needs both parts: the flag authorises the receiver, and the ClipData says
// which URI it covers. Without the clip, some receivers get a SecurityException.
private fun shareIntent(context: Context, uri: Uri, name: String): Intent =
    Intent(Intent.ACTION_SEND).apply {
        type = DESIGN_MIME
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, name)
        clipData = ClipData.newUri(context.contentResolver, name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

/** [context] must be the hosting Activity, so the chooser needs no `NEW_TASK` flag. */
internal fun startShare(context: Context, uri: Uri, name: String, chooserTitle: String): Boolean = try {
    context.startActivity(Intent.createChooser(shareIntent(context, uri, name), chooserTitle))
    true
} catch (e: Exception) {
    DebugLog.w(TAG, "share sheet failed: ${e.message}")
    false
}

internal fun pruneSharedCache(
    dir: File,
    now: Long,
    maxAgeMs: Long = SHARE_CACHE_MAX_AGE_MS,
): Int {
    val files = dir.listFiles() ?: return 0
    var deleted = 0
    for (file in files) {
        val age = now - file.lastModified()
        val datedFromTheFuture = age < 0
        val stale = age >= maxAgeMs || datedFromTheFuture
        if (!stale) continue
        if (file.isFile && file.delete()) deleted++
    }
    return deleted
}
