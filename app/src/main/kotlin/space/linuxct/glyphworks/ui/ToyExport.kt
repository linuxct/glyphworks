package space.linuxct.glyphworks.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.ToyDocument
import space.linuxct.glyphworks.toyengine.ToyStore

@Composable
internal fun rememberToyExporter(): (ToyStore.Entry) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Capture what was visible when Export was tapped, including edits not yet autosaved. The
    // payload is capped at 5 KB, so it can also survive Activity recreation while SAF is open.
    var snapshot by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DESIGN_MIME)) { uri ->
        val document = snapshot
        val name = title
        snapshot = null
        if (uri != null && document != null) scope.launch {
            val written = withContext(Dispatchers.IO) { writeJsonDocument(context, uri, document) }
            val message = if (written) context.getString(R.string.create_exported, name)
                else context.getString(R.string.toy_export_failed)
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    return { entry ->
        snapshot = ToyDocument.encode(entry)
        title = entry.name.ifBlank { context.getString(R.string.toy_builder_default_name) }
        val base = sanitiseFileBaseName(entry.name).ifEmpty { entry.id }
        launcher.launch(base + DESIGN_FILE_EXTENSION)
    }
}
