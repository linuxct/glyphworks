package space.linuxct.glyphworks.ui

import android.text.format.DateUtils
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.toyengine.ToyImport
import space.linuxct.glyphworks.community.*
import space.linuxct.glyphworks.toyengine.GRID
import space.linuxct.glyphworks.toyengine.CELLS
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.ToyStill
import space.linuxct.glyphworks.toyengine.ui.MatrixDisc
import space.linuxct.glyphworks.toyengine.ui.ToyPreviewPanel

private sealed interface Panel {
    data object Profile : Panel
    data object Username : Panel
    data object Recovery : Panel
    data class Pick(val replace: GalleryToy? = null) : Panel
    // A pick already checked this source against the owner's entire list; a direct upload hasn't.
    data class Prepare(val id: String, val isToy: Boolean, val checked: Outcome.Ok<GalleryToy?>? = null) : Panel
    data class Unavailable(val reason: Int, val back: Pick?) : Panel
    data class Confirm(val request: ShareRequest, val checked: Outcome.Ok<GalleryToy?>?) : Panel
}

internal class CommunityTabState(
    private val controller: CommunityController,
    private val store: ToyStore,
    private val gate: CaptchaGate,
    private val config: CommunityConfig,
    private val designs: () -> List<Design>,
    private val designById: (String) -> Design?,
    private val captchaDialog: @Composable (String, String, (String?) -> Unit) -> Unit = { k, u, r -> TurnstileDialog(k, u, r) },
) : CommunityPage {
    private var panel by mutableStateOf<Panel?>(null)
    override val configured get() = controller.configured

    override fun upload(id: String?, isToy: Boolean) {
        panel = if (id == null) Panel.Pick() else Panel.Prepare(id, isToy)
    }

    @Composable
    override fun ProfileAction() {
        val label = stringResource(R.string.community_profile)
        FilledIconButton(
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            onClick = { panel = Panel.Profile }, enabled = configured,
            modifier = Modifier.testTag("community-profile").semantics { contentDescription = label },
        ) {
            val initial = controller.username?.takeIf { controller.account != null }?.firstOrNull()
            if (initial == null) Icon(Icons.Outlined.Person, contentDescription = null)
            else Text(initial.uppercase(), style = MaterialTheme.typography.titleLarge)
        }
    }

    @Composable
    override fun Content(active: Boolean, onInstalled: () -> Unit, modifier: Modifier, listState: LazyListState) {
        CompositionLocalProvider(LocalCommunityDialogHidden provides (gate.pending != null)) {
            CommunityBrowser(controller, active, onInstalled, modifier, listState, controller.message.takeUnless { panel is Panel.Confirm })
            UploadAndProfileDialogs()
        }
        gate.pending?.let { captchaDialog(config.turnstileSiteKey, config.baseUrl) { gate.answer(it) } }
    }

    @Composable
    private fun UploadAndProfileDialogs() {
        val context = LocalContext.current
        fun open(next: Panel?) { panel = next }
        when (val current = panel) {
            null -> Unit
            Panel.Profile -> ProfileDialog(controller, ::open)
            Panel.Username -> UsernameDialog(controller) { open(Panel.Profile) }
            Panel.Recovery -> RecoveryDialog(controller, config.baseUrl) { open(Panel.Profile) }
            is Panel.Pick -> SharePicker(controller, store, designs, current.replace, ::open)
            is Panel.Prepare -> {
                LaunchedEffect(current) {
                    when (val result = withContext(Dispatchers.IO) { prepareSource(context, current, store, designById) }) {
                        is Prepared.Ready -> open(Panel.Confirm(result.request, current.checked))
                        is Prepared.Error -> open(Panel.Unavailable(result.message, current.checked?.let { Panel.Pick(it.value) }))
                    }
                }
                CommunityAlertDialog(
                    onDismissRequest = { open(null) }, text = { Text(stringResource(R.string.community_loading)) },
                    confirmButton = { TextButton(onClick = { open(null) }) { Text(stringResource(R.string.community_cancel)) } },
                )
            }
            is Panel.Unavailable -> CommunityAlertDialog(
                onDismissRequest = { open(current.back) },
                text = { Text(stringResource(current.reason), Modifier.testTag("upload-unavailable")) },
                confirmButton = {
                    TextButton(onClick = { open(current.back) }) { Text(stringResource(R.string.toy_ok)) }
                },
            )
            is Panel.Confirm -> ShareDialogs(current.request, controller, gate, config, onDone = { open(null) }, showCaptcha = false, checked = current.checked)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommunityBrowser(
    controller: CommunityController, active: Boolean, onInstalled: () -> Unit, modifier: Modifier, listState: LazyListState, say: Say?,
) {
    val context = LocalContext.current
    var selectedId by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<GalleryToy?>(null) }
    var typed by remember { mutableStateOf(controller.query) }
    // always the current copy of the toy, so a file that arrives while the card is open shows up
    val selected = controller.items.firstOrNull { it.id == selectedId }

    // Nothing leaves the phone until the tab has actually been opened, once; after that it stays loaded.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active) { if (active) opened = true }
    LaunchedEffect(opened) { if (opened) controller.reload() }
    LifecycleResumeEffect(active) { if (active) controller.refreshAccount(); onPauseOrDispose { } }
    LaunchedEffect(typed) { if (typed != controller.query) { delay(400); controller.search(typed) } }
    LaunchedEffect(selectedId, selected?.toy == null) { selected?.let(controller::load) }
    LaunchedEffect(say) {
        say?.let {
            Toast.makeText(context, context.getString(it.res, *it.args.toTypedArray()), Toast.LENGTH_SHORT).show()
            if (it.res == R.string.community_msg_installed) {
                selectedId = null
                onInstalled()
            }
            controller.message = null
        }
    }

    Column(modifier) {
        // Share the gallery's drag and fling state, but keep the controls outside pull-to-refresh.
        val controlsScroll = if (controller.configured) {
            Modifier.scrollable(listState, Orientation.Vertical, reverseDirection = true)
        } else Modifier.verticalScroll(rememberScrollState())
        Column(
            Modifier.fillMaxWidth().then(controlsScroll).padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterRow(controller)
            if (controller.configured) {
                OutlinedTextField(
                    typed, { typed = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("community-search"),
                    label = { Text(stringResource(R.string.community_search)) },
                )
            } else {
                Text(stringResource(R.string.community_not_configured), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("community-unconfigured"))
            }
        }
        if (!controller.configured) return@Column
        val pullState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = controller.refreshing,
            onRefresh = controller::refresh,
            modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp),
            state = pullState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = controller.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter).testTag("community-refresh-indicator"),
                    // This small disc sits directly over scrolling text, not on a blurred backdrop.
                    containerColor = PullToRefreshDefaults.indicatorContainerColor.copy(alpha = 1f),
                )
            },
        ) {
            LazyColumn(Modifier.fillMaxSize().testTag("community-list"), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                controller.error?.let { e ->
                    item {
                        Text(stringResource(e.res), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("community-error"))
                        OutlinedButton(onClick = controller::reload) { Text(stringResource(R.string.community_retry)) }
                    }
                }
                if (controller.items.isEmpty() && !controller.loading && controller.error == null) {
                    item { Text(stringResource(R.string.community_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(controller.items, key = { it.id }) { t ->
                    GalleryCard(t, installed = t.id in controller.installed, onOpen = { selectedId = t.id }, onInstall = { controller.install(t) })
                }
                if (controller.skipped > 0) item { Text(stringResource(R.string.community_skipped, controller.skipped), style = MaterialTheme.typography.bodySmall) }
                if (controller.hasMore) item {
                    OutlinedButton(onClick = controller::loadMore, enabled = !controller.loading, modifier = Modifier.testTag("community-more")) { Text(stringResource(R.string.community_load_more)) }
                }
            }
        }
    }

    selected?.takeIf { reporting == null }?.let { t ->
        DetailDialog(
            t, controller,
            installed = t.id in controller.installed,
            mine = controller.ownerId != null && controller.ownerId.equals(t.userId, ignoreCase = true),
            onReport = { reporting = t },
            onClose = { selectedId = null },
        )
    }
    reporting?.let { t -> ReportDialog(t, controller) { reporting = null; selectedId = null } }
}

private sealed interface Prepared {
    data class Ready(val request: ShareRequest) : Prepared
    data class Error(val message: Int) : Prepared
}

private fun prepareSource(context: Context, source: Panel.Prepare, store: ToyStore, designById: (String) -> Design?): Prepared {
    if (source.isToy) {
        val entry = store.load(source.id) ?: return Prepared.Error(R.string.community_source_missing)
        return Prepared.Ready(ShareRequest(entry.name.ifBlank { context.getString(R.string.toy_builder_default_name) }, entry.toy, entry.id))
    }
    val design = designById(source.id) ?: return Prepared.Error(R.string.community_source_missing)
    return when (val converted = ToyImport.fromDesign(design)) {
        is ToyImport.Result.Ok -> Prepared.Ready(ShareRequest(
            design.name.ifBlank { context.getString(R.string.pref_custom_unnamed) }, converted.toy, design.id,
            note = converted.framesDropped.takeIf { it > 0 }?.let { context.getString(R.string.community_share_dropped, it) },
            kind = CommunityKind.ANIMATION,
        ))
        is ToyImport.Result.Invalid -> Prepared.Error(
            if (converted.reason == ToyImport.NO_ARTWORK) R.string.community_share_no_art else R.string.community_share_unreadable,
        )
    }
}

/** Private metadata includes pending and hidden submissions. Opening a profile never fetches toy files. */
@Composable
private fun ProfileDialog(controller: CommunityController, open: (Panel?) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(controller.ownerId, attempt) { mutableStateOf<Outcome<List<GalleryToy>>?>(null) }
    LaunchedEffect(controller.ownerId, attempt) { result = controller.mySubmissions() }
    CommunityAlertDialog(
        onDismissRequest = { open(null) },
        title = { Text(stringResource(R.string.community_profile)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                controller.username?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { open(Panel.Username) }, modifier = Modifier.weight(1f).testTag("community-username"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(stringResource(if (controller.username == null) R.string.community_username_choose else R.string.community_username_change))
                    }
                    OutlinedButton(
                        onClick = { open(Panel.Recovery) }, modifier = Modifier.weight(1f).testTag("community-recovery"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) { Text(stringResource(R.string.community_recovery_button)) }
                }
                HorizontalDivider()
                Text(stringResource(R.string.community_submissions), style = MaterialTheme.typography.titleMedium)
                when (val r = result) {
                    null -> Text(stringResource(R.string.community_loading))
                    is Outcome.Failed -> LookupFailure(controller, r) { attempt++ }
                    is Outcome.Ok -> if (r.value.isEmpty()) Text(stringResource(R.string.community_no_submissions))
                    else LazyColumn(Modifier.weight(1f, fill = false).testTag("community-submissions"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(r.value, key = { it.id }) { item ->
                            Column {
                                Text(stringResource(item.moderationStatus.description, item.title))
                                Row {
                                    TextButton(onClick = { open(Panel.Pick(item)) }, enabled = !controller.busy) { Text(stringResource(R.string.community_update)) }
                                    TextButton(onClick = { controller.deleteMine(item) { result = Outcome.Ok(r.value.filterNot { it.id == item.id }) } }, enabled = !controller.busy) {
                                        Text(stringResource(R.string.community_delete_mine))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open(null) }) { Text(stringResource(R.string.community_close)) } },
    )
}

@Composable
private fun RecoveryDialog(controller: CommunityController, destination: String, onClose: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val code = controller.recoveryCode
    CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onClose() },
        title = { Text(stringResource(R.string.community_recovery_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (code == null) {
                    Text(stringResource(R.string.community_recovery_none), modifier = Modifier.testTag("recovery-none"))
                }
                if (code != null) {
                    DisplayRecoveryCode(code)
                }
                Text(stringResource(R.string.community_recovery_restore_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.community_recovery_restore_hint), style = MaterialTheme.typography.bodySmall)
                if (destination.isNotEmpty()) Text(stringResource(R.string.community_recovery_destination, destination), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(typed, { typed = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("recovery-field"))
                Button(
                    onClick = { controller.restore(typed) { onClose() } },
                    enabled = !controller.busy && RecoveryCode.normalize(typed) != null,
                    modifier = Modifier.testTag("recovery-restore"),
                ) { Text(stringResource(R.string.community_recovery_restore)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, enabled = !controller.busy) { Text(stringResource(R.string.community_close)) } },
    )
}

@Composable
private fun DisplayRecoveryCode(code: String) {
    val context = LocalContext.current
    Text(RecoveryCode.display(code), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("recovery-code"))
    Text(stringResource(R.string.community_recovery_warning), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        val clip = android.content.ClipData.newPlainText("", code)
        // Keep it out of the clipboard preview and history where the system allows.
        if (android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
        Toast.makeText(context, R.string.community_recovery_copied, Toast.LENGTH_SHORT).show()
    }, modifier = Modifier.testTag("recovery-copy")) { Text(stringResource(R.string.community_recovery_copy)) }
}

@Composable
private fun UsernameDialog(controller: CommunityController, onClose: () -> Unit) {
    var text by remember { mutableStateOf(controller.username.orEmpty()) }
    val problem = text.isNotEmpty() && ToyGalleryClient.usernameProblem(text.trim()) != null
    CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onClose() },
        title = { Text(stringResource(R.string.community_username_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_username_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    text, { text = it.take(24) }, singleLine = true, isError = problem,
                    modifier = Modifier.fillMaxWidth().testTag("username-field"),
                    supportingText = { Text(stringResource(R.string.community_username_rules)) },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { controller.setUsername(text.trim(), onClose) },
                enabled = !controller.busy && text.isNotBlank() && !problem && text.trim() != controller.username,
                modifier = Modifier.testTag("username-save"),
            ) { Text(stringResource(R.string.community_username_save)) }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !controller.busy) { Text(stringResource(R.string.community_cancel)) } },
    )
}

@Composable
private fun FilterRow(controller: CommunityController) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(controller.filter == null, { controller.showOnly(null) }, { Text(stringResource(R.string.community_filter_all)) }, modifier = Modifier.testTag("filter-all"))
        FilterChip(controller.filter == CommunityKind.TOY, { controller.showOnly(CommunityKind.TOY) }, { Text(stringResource(R.string.community_filter_toys)) }, modifier = Modifier.testTag("filter-toys"))
        FilterChip(controller.filter == CommunityKind.ANIMATION, { controller.showOnly(CommunityKind.ANIMATION) }, { Text(stringResource(R.string.community_filter_animations)) }, modifier = Modifier.testTag("filter-animations"))
    }
}

@Composable
private fun LookupFailure(controller: CommunityController, failure: Outcome.Failed, retry: () -> Unit) {
    Text(stringResource(controller.failureText(failure).res), color = MaterialTheme.colorScheme.error)
    TextButton(onClick = retry) { Text(stringResource(R.string.community_retry)) }
}

private data class LocalSources(val toys: List<ToyStore.Entry>, val animations: List<Design>)

@Composable
private fun SharePicker(controller: CommunityController, store: ToyStore, designs: () -> List<Design>, replace: GalleryToy?, open: (Panel?) -> Unit) {
    var sources by remember(replace) { mutableStateOf<LocalSources?>(null) }
    LaunchedEffect(replace) {
        sources = withContext(Dispatchers.IO) {
            LocalSources(
                if (replace?.kind == CommunityKind.ANIMATION) emptyList() else store.list(),
                if (replace?.kind == CommunityKind.TOY) emptyList() else designs(),
            )
        }
    }
    var attempt by remember { mutableIntStateOf(0) }
    var mine by remember(controller.ownerId, attempt) { mutableStateOf<Outcome<List<GalleryToy>>?>(null) }
    LaunchedEffect(controller.ownerId, attempt) { mine = controller.mySubmissions() }
    val uploaded = remember(mine) { (mine as? Outcome.Ok)?.value?.associateBy { it.kind to it.sourceId } }
    fun close() { open(if (replace == null) null else Panel.Profile) }
    CommunityAlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(R.string.library_upload)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(0.82f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (val lookup = mine) {
                    null -> item { Text(stringResource(R.string.community_checking_submissions)) }
                    is Outcome.Failed -> item { LookupFailure(controller, lookup) { attempt++ } }
                    is Outcome.Ok -> Unit
                }
                val local = sources
                if (local == null) item { Text(stringResource(R.string.community_loading)) }
                else {
                    if (local.toys.isEmpty() && local.animations.isEmpty()) item { Text(stringResource(R.string.community_share_pick_none), modifier = Modifier.testTag("share-none")) }
                    if (local.toys.isNotEmpty()) item { Text(stringResource(R.string.community_share_pick_toys), style = MaterialTheme.typography.titleSmall) }
                    items(local.toys, key = { "toy-${it.id}" }) { entry ->
                        val existing = uploaded?.get(CommunityKind.TOY to entry.id)
                        SharePickerRow(entry.name.ifBlank { stringResource(R.string.toy_builder_default_name) }, "share-${entry.id}",
                            uploaded != null, existing != null && existing.id != replace?.id, replace != null,
                            preview = {
                                val still = remember(entry) { ToyStill.cells(entry.toy) ?: IntArray(CELLS) }
                                MatrixDisc(still, Modifier.size(36.dp).testTag("toy-still-${entry.id}"))
                            },
                        ) { open(Panel.Prepare(entry.id, true, Outcome.Ok(replace))) }
                    }
                    if (local.animations.isNotEmpty()) item { Text(stringResource(R.string.community_share_pick_animations), style = MaterialTheme.typography.titleSmall) }
                    items(local.animations, key = { "design-${it.id}" }) { d ->
                        val existing = uploaded?.get(CommunityKind.ANIMATION to d.id)
                        SharePickerRow(d.name.ifBlank { stringResource(R.string.pref_custom_unnamed) }, "share-design-${d.id}",
                            uploaded != null, existing != null && existing.id != replace?.id, replace != null,
                            preview = {
                                val panel = remember(d) { previewCodename(d, PokemonCodename.BELLSPROUT) }
                                val still = remember(d, panel) { panel?.let { p -> d.variantFor(p)?.frames?.firstOrNull()?.let { DesignFrames.decode(it.cells, d.levels, p.size) } } }
                                ToyThumbnail(still, panel?.size ?: GRID, Modifier.size(36.dp))
                            },
                        ) { open(Panel.Prepare(d.id, false, Outcome.Ok(replace))) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.community_cancel)) } },
    )
}

@Composable
private fun SharePickerRow(name: String, tag: String, checked: Boolean, alreadyUploaded: Boolean, replacing: Boolean, preview: @Composable () -> Unit, pick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        preview()
        Text(name, Modifier.weight(1f), maxLines = 2)
        OutlinedButton(onClick = pick, enabled = checked && !alreadyUploaded, modifier = Modifier.testTag(tag)) {
            Text(stringResource(when {
                alreadyUploaded -> R.string.community_uploaded
                replacing -> R.string.community_update
                else -> R.string.community_upload
            }))
        }
    }
}

@Composable
private fun GalleryCard(t: GalleryToy, installed: Boolean, onOpen: () -> Unit, onInstall: () -> Unit) {
    // A still picture from the stored frames. A card never runs someone else's code: that happens in
    // Preview, on its own thread, and a toy made only of code simply shows an empty disc here.
    val thumb = remember(t.id, t.toy) { t.toy?.let { ToyStill.cells(it) } ?: IntArray(CELLS) }
    val by = stringResource(R.string.community_by, t.author.ifBlank { stringResource(R.string.community_anonymous) })
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen).testTag("gallery-${t.id}")) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MatrixDisc(thumb, Modifier.size(64.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(by + dateSuffix(t.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(
                    stringResource(if (t.kind == CommunityKind.ANIMATION) R.string.community_kind_animation else R.string.community_kind_toy) +
                        " \u00b7 " + (t.toy?.let { ToyBudget.measure(it).label } ?: stringResource(R.string.community_loading)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onInstall, enabled = !installed, modifier = Modifier.testTag("install-${t.id}")) {
                Text(stringResource(if (installed) R.string.community_installed else R.string.community_install))
            }
        }
    }
}

private fun dateSuffix(iso: String): String = runCatching {
    " \u00b7 " + DateUtils.getRelativeTimeSpanString(java.time.Instant.parse(iso).toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
}.getOrDefault("")

@Composable
private fun DetailDialog(t: GalleryToy, controller: CommunityController, installed: Boolean, mine: Boolean, onReport: () -> Unit, onClose: () -> Unit) {
    CommunityAlertDialog(
        onDismissRequest = onClose,
        title = { Text(t.title, maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_by, t.author.ifBlank { stringResource(R.string.community_anonymous) }), style = MaterialTheme.typography.bodySmall)
                val toy = t.toy
                // Opening a card shows a still. Running the toy is Preview's job, started by a tap, on its own thread.
                var previewing by remember(t.id) { mutableStateOf(false) }
                if (toy != null && previewing) ToyPreviewPanel(toy, Modifier.height(300.dp).testTag("community-preview"), interactive = t.kind == CommunityKind.TOY)
                else if (toy != null) {
                    val still = remember(t.id, toy) { ToyStill.cells(toy) ?: IntArray(CELLS) }
                    Column(Modifier.fillMaxWidth().testTag("community-still"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MatrixDisc(still, Modifier.height(240.dp))
                        Button(onClick = { previewing = true }, modifier = Modifier.testTag("detail-preview")) { Text(stringResource(R.string.community_preview)) }
                    }
                }
                else Text(stringResource(R.string.community_loading), modifier = Modifier.testTag("community-loading"))
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { controller.install(t) }, enabled = !installed, modifier = Modifier.testTag("detail-install")) {
                    Text(stringResource(if (installed) R.string.community_installed else R.string.community_install))
                }
                if (mine) TextButton(onClick = { controller.deleteMine(t, onClose) }, modifier = Modifier.testTag("detail-delete")) { Text(stringResource(R.string.community_delete_mine)) }
                else TextButton(onClick = onReport, modifier = Modifier.testTag("detail-report")) { Text(stringResource(R.string.community_report)) }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.community_close)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportDialog(t: GalleryToy, controller: CommunityController, onDone: () -> Unit) {
    var reason by remember { mutableStateOf<String?>(null) }
    CommunityAlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.community_report_title)) },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in ToyGalleryClient.REASONS) FilterChip(
                    selected = reason == r, onClick = { reason = r },
                    label = { Text(stringResource(reasonRes(r))) }, modifier = Modifier.testTag("reason-$r"),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { reason?.let { controller.report(t, it, onDone) } }, enabled = reason != null && !controller.busy, modifier = Modifier.testTag("report-submit")) {
                Text(stringResource(R.string.community_report))
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.community_cancel)) } },
    )
}

private fun reasonRes(r: String) = when (r) {
    "inappropriate" -> R.string.community_reason_inappropriate
    "broken" -> R.string.community_reason_broken
    "spam" -> R.string.community_reason_spam
    else -> R.string.community_reason_other
}
