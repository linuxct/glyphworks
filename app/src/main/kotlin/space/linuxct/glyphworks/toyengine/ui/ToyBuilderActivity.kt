package space.linuxct.glyphworks.toyengine.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.ui.rememberToyExporter
import space.linuxct.glyphworks.ui.showOnMatrixMessage
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import java.io.File

class ToyBuilderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        // device-protected like designs, so it is backed up the same way (see backup_rules.xml)
        val store = ToyStore.forApp(this)
        setContent { GlyphWorksTheme { ToyBuilderHost(store, finish = ::finish, feed = CoreFeed, seedSamples = true) } }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, ToyBuilderActivity::class.java)
    }
}

/** The list of the user's toys, and the editor for the one that is open. */
@Composable
internal fun ToyBuilderHost(store: ToyStore, finish: () -> Unit, feed: FeedControl = NoFeed, seedSamples: Boolean = false) {
    var open by remember { mutableStateOf<ToyStore.Entry?>(null) }
    var toys by remember { mutableStateOf<List<ToyStore.Entry>?>(null) }
    var designs by remember { mutableStateOf<List<FeedItem>>(emptyList()) }
    var feedRev by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val shownMessage = showOnMatrixMessage(afterEditor = false)
    suspend fun refresh() {
        // the starter toys appear the first time the builder opens, and never come back once deleted
        if (seedSamples) withContext(Dispatchers.IO) { ToySamples.seedOnce(store, store.directory) }
        toys = withContext(Dispatchers.IO) { store.list() }
        designs = withContext(Dispatchers.IO) { feed.designs() }
    }
    LaunchedEffect(open == null) { if (open == null) refresh() }

    val current = open
    if (current != null) {
        ToyEditorHost(store, current, feed, onClose = { open = null })
    } else {
        BackHandler(onBack = finish)
        ToyList(
            toys = toys,
            onNew = {
                val id = ToyStore.newId()
                scope.launch {
                    val toy = Toy(modified = System.currentTimeMillis() / 1000)
                    val name = "Toy ${(toys?.size ?: 0) + 1}"
                    if (withContext(Dispatchers.IO) { store.save(id, name, toy) }) {
                        open = ToyStore.Entry(id, name, toy)
                    } else Toast.makeText(context, R.string.toy_save_failed, Toast.LENGTH_SHORT).show()
                }
            },
            onOpen = { open = it },
            onDelete = { e ->
                scope.launch {
                    if (withContext(Dispatchers.IO) { store.delete(e.id) }) {
                        feed.setInFeed(FeedIds.toy(e.id), false)
                        feed.changed(); refresh()
                    } else Toast.makeText(context, R.string.toy_delete_failed, Toast.LENGTH_SHORT).show()
                }
            },
            designs = designs,
            inFeed = { id -> feedRev.let { feed.isInFeed(id) } },
            onFeed = { id, on -> feed.setInFeed(id, on); feedRev++ },
            onPlay = { id -> feed.play(id)?.let { Toast.makeText(context, shownMessage(it), Toast.LENGTH_SHORT).show() }; feedRev++ },
            onClose = finish,
        )
    }
}

@Composable
private fun ToyList(
    toys: List<ToyStore.Entry>?,
    onNew: () -> Unit,
    onOpen: (ToyStore.Entry) -> Unit,
    onDelete: (ToyStore.Entry) -> Unit,
    designs: List<FeedItem>,
    inFeed: (String) -> Boolean,
    onFeed: (String, Boolean) -> Unit,
    onPlay: (String) -> Unit,
    onClose: () -> Unit,
) {
    var deleting by remember { mutableStateOf<ToyStore.Entry?>(null) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text(stringResource(R.string.toy_close)) }
                Text(stringResource(R.string.toy_builder_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            }
            Button(onClick = onNew, modifier = Modifier.testTag("new-toy")) { Text(stringResource(R.string.toy_builder_new)) }
            if (toys != null && toys.isEmpty()) Text(stringResource(R.string.toy_builder_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(toys.orEmpty(), key = { it.id }) { e ->
                    val feedId = FeedIds.toy(e.id)
                    Card(Modifier.fillMaxWidth().clickable { onOpen(e) }.testTag("toy-${e.id}")) {
                        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                            Text(e.name.ifBlank { stringResource(R.string.toy_builder_default_name) }, style = MaterialTheme.typography.titleMedium)
                            Text(
                                ToyBudget.measure(e.toy).label + " \u00b7 " + stringResource(R.string.toy_builder_row_detail, DateUtils.getRelativeTimeSpanString(e.toy.modified * 1000), e.toy.framedata.size),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row {
                                TextButton(onClick = { onPlay(feedId) }, modifier = Modifier.testTag("play-${e.id}")) { Text(stringResource(R.string.toy_feed_play)) }
                                FeedToggle(inFeed(feedId), { onFeed(feedId, it) }, Modifier.testTag("feed-${e.id}"))
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { deleting = e }) { Text(stringResource(R.string.toy_delete)) }
                            }
                        }
                    }
                }
                if (designs.isNotEmpty()) {
                    item {
                        Text(stringResource(R.string.toy_builder_designs_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                        Text(stringResource(R.string.toy_builder_designs_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(designs, key = { it.feedId }) { d ->
                        Card(Modifier.fillMaxWidth().testTag("design-${d.feedId}")) {
                            Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(d.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
                                TextButton(onClick = { onPlay(d.feedId) }, modifier = Modifier.testTag("play-${d.feedId}")) { Text(stringResource(R.string.toy_feed_play)) }
                                FeedToggle(inFeed(d.feedId), { onFeed(d.feedId, it) }, Modifier.testTag("feed-${d.feedId}"))
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.toy_builder_delete_confirm, e.name)) },
            confirmButton = { TextButton(onClick = { deleting = null; onDelete(e) }) { Text(stringResource(R.string.toy_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.toy_builder_cancel)) } },
        )
    }
}

/** Opens one toy, autosaves it 500 ms after each change, and saves once more on the way out. */
@Composable
private fun ToyEditorHost(store: ToyStore, entry: ToyStore.Entry, feed: FeedControl, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val exportToy = rememberToyExporter()
    var name by remember(entry.id) { mutableStateOf(entry.name) }
    var renaming by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Job?>(null) }
    val saves = remember(store, entry.id, feed) {
        PendingToySave { edit ->
            store.save(edit.id, edit.name, edit.toy).also { if (it) feed.changed() }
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
        }
    }
    BackHandler { flush(onSaved = onClose) }
    DisposableEffect(saves) {
        onDispose {
            pending?.cancel()
            if (!saves.flush()) Toast.makeText(context, R.string.toy_save_failed, Toast.LENGTH_SHORT).show()
        }
    }

    val shownMessage = showOnMatrixMessage(afterEditor = false)
    var editing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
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
    ToyEditorScreen(
        holder, title = name.ifBlank { stringResource(R.string.toy_builder_default_name) }, onClose = { flush(onSaved = onClose) },
        onTitleClick = { renaming = true },
        onExport = { exportToy(entry.copy(name = name.trim(), toy = holder.state.toy)) },
        onShow = {
            // the autosave is debounced, so write what is on screen before the matrix reads it
            flush {
                feed.play(FeedIds.toy(entry.id))?.let { Toast.makeText(context, shownMessage(it), Toast.LENGTH_SHORT).show() }
            }
        },
    )
    if (renaming) {
        var text by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.toy_builder_rename)) },
            text = { OutlinedTextField(text, { if (it.length <= ToyStore.MAX_NAME) text = it }, singleLine = true, label = { Text(stringResource(R.string.toy_builder_name)) }) },
            confirmButton = {
                TextButton(onClick = {
                    name = text
                    renaming = false
                    saves.update(ToyStore.Entry(entry.id, name, holder.state.toy))
                    flush()
                }) { Text(stringResource(R.string.toy_ok)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.toy_builder_cancel)) } },
        )
    }
}

@Composable
private fun FeedToggle(inFeed: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = { onChange(!inFeed) }, modifier = modifier) {
        Text(stringResource(if (inFeed) R.string.toy_feed_in else R.string.toy_feed_add))
    }
}
