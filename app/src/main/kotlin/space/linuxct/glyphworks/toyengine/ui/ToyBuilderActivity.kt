package space.linuxct.glyphworks.toyengine.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.ui.MotionDialog
import space.linuxct.glyphworks.ui.PendingToyAccess
import space.linuxct.glyphworks.ui.TourOfferCard
import space.linuxct.glyphworks.ui.rememberToyAccess
import space.linuxct.glyphworks.ui.showOnMatrixMessage
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import java.io.File

class ToyBuilderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        val id = intent.getStringExtra(EXTRA_ID)
        if (id == null) { finish(); return }
        setContent {
            GlyphWorksTheme {
                PendingToyAccess()
                var entry by remember(id) { mutableStateOf<ToyStore.Entry?>(null) }
                LaunchedEffect(id) {
                    entry = withContext(Dispatchers.IO) { Core.toyStore.load(id) }
                    if (entry == null) {
                        Toast.makeText(this@ToyBuilderActivity, R.string.toy_builder_open_failed, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
                PageBackdrop(Modifier.fillMaxSize()) {
                    entry?.let {
                        ToyEditorHost(Core.toyStore, it, onSaved = Core::refreshFeed, onClose = ::finish)
                        ToyTourOffer()
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "toy_id"
        fun intent(context: Context, id: String): Intent =
            Intent(context, ToyBuilderActivity::class.java).putExtra(EXTRA_ID, id)
    }
}

/** Only a successfully opened document can trigger the offer. The tutorial uses its own editor. */
@Composable
private fun ToyTourOffer() {
    var offering by rememberSaveable {
        mutableStateOf(!Core.prefs.getBoolean(PrefKeys.TOY_TOUR_PROMPTED, PrefKeys.TOY_TOUR_PROMPTED_DEF))
    }
    if (!offering) return
    LaunchedEffect(Unit) { Core.prefs.putBoolean(PrefKeys.TOY_TOUR_PROMPTED, true) }
    val context = LocalContext.current
    MotionDialog(onDismiss = { offering = false }) { dismiss ->
        TourOfferCard(
            title = stringResource(R.string.toy_demo_offer_title),
            body = stringResource(R.string.toy_demo_offer_body),
            confirmLabel = stringResource(R.string.toy_demo_offer_start),
            onConfirm = {
                offering = false
                context.startActivity(ToyDemoActivity.intent(context))
            },
            dismissLabel = stringResource(R.string.create_tour_skip),
            onDismiss = dismiss,
        )
    }
}

/** Opens one toy, autosaves it 500 ms after each change, and saves once more on the way out. */
@Composable
internal fun ToyEditorHost(store: ToyStore, entry: ToyStore.Entry, onSaved: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var name by remember(entry.id) { mutableStateOf(entry.name) }
    var renaming by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Job?>(null) }
    val saves = remember(store, entry.id) {
        PendingToySave { edit ->
            store.save(edit.id, edit.name, edit.toy).also { if (it) onSaved() }
        }
    }
    fun flush(waitMillis: Long = 0, onSaved: () -> Unit = {}) {
        pending?.cancel()
        pending = scope.launch {
            if (waitMillis > 0) delay(waitMillis)
            if (withContext(Dispatchers.IO) { saves.flush() }) onSaved()
            else Toast.makeText(context, R.string.toy_save_failed, Toast.LENGTH_SHORT).show()
        }
    }
    val holder = remember(saves) {
        EditorHolder(ToyEditorState(entry.toy)) { toy ->
            saves.update(ToyStore.Entry(entry.id, name, toy))
            flush(500)
        }.also { editor ->
            editor.onUserEdit = { before, after ->
                if ("system_read" in before.code || "system_read" in after.code) {
                    ToyAccess.recordEdit(Core.prefs, entry.id, before, after)
                }
            }
        }
    }
    DisposableEffect(saves) {
        onDispose {
            pending?.cancel()
            if (!saves.flush()) Toast.makeText(context, R.string.toy_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    val shownMessage = showOnMatrixMessage(afterEditor = false)
    val access = rememberToyAccess()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val scratch = remember { File(context.createDeviceProtectedStorageContext().filesDir, "toy-edit") }
    val editor = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) {
        // whatever the result code, what is in the scratch store is what the person left there
        val what = editing
        editing = null
        if (what != null) scope.launch {
            if (what.startsWith("frame:")) {
                val name = what.removePrefix("frame:")
                ToyArtworkSession.applyFrames(holder, withContext(Dispatchers.IO) { ToyArtworkSession.finishFrames(scratch, holder.state.toy, name) })
            } else {
                val back = withContext(Dispatchers.IO) { ToyArtworkSession.finish(scratch, holder.state.toy, what) }
                ToyArtworkSession.apply(holder, what, back)
            }
        }
    }
    val editorIntent = { space.linuxct.glyphworks.ui.design.DesignEditorActivity.intent(context, ToyDesignBridge.SCRATCH_ID, scratch) }
    holder.editArtwork = { name ->
        editing = name
        scope.launch {
            withContext(Dispatchers.IO) { ToyArtworkSession.begin(scratch, holder.state.toy, name) }
            editor.launch(editorIntent())
        }
    }
    holder.editFrame = { name ->
        editing = "frame:$name"
        scope.launch {
            withContext(Dispatchers.IO) { ToyArtworkSession.beginFrame(scratch, holder.state.toy, name) }
            editor.launch(editorIntent())
        }
    }
    ToyPreviewSources(entry.id, holder) {
        ToyEditorScreen(
            holder, title = name.ifBlank { stringResource(R.string.toy_builder_default_name) }, onClose = { flush(onSaved = onClose) },
            toyId = entry.id,
            onTitleClick = { renaming = true },
            onShow = {
                // the autosave is debounced, so write what is on screen before the matrix reads it
                flush {
                    access.request(ToyStore.Entry(entry.id, name, holder.state.toy)) {
                        Toast.makeText(context, shownMessage(playOnMatrix(FeedIds.toy(entry.id))), Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }
    if (renaming) {
        var text by remember { mutableStateOf(name) }
        GlyphAlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.toy_builder_rename)) },
            text = { OutlinedTextField(text, { if (it.length <= ToyStore.MAX_NAME) text = it }, singleLine = true, label = { Text(stringResource(R.string.toy_builder_name)) }) },
            confirmButton = {
                TextButton(onClick = {
                    name = text
                    renaming = false
                    saves.update(ToyStore.Entry(entry.id, name, holder.state.toy))
                    flush()
                }) { Text(stringResource(R.string.toy_builder_rename)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.toy_builder_cancel)) } },
        )
    }
}
