package space.linuxct.glyphworks.ui

import android.text.format.DateUtils
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.toyengine.ToyImport
import space.linuxct.glyphworks.community.*
import space.linuxct.glyphworks.toyengine.GRID
import space.linuxct.glyphworks.toyengine.CELLS
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.ToyStill
import space.linuxct.glyphworks.toyengine.ui.MatrixDisc
import space.linuxct.glyphworks.toyengine.ui.ToyPreviewPanel
import space.linuxct.glyphworks.ui.theme.GlyphSelectorAction
import space.linuxct.glyphworks.ui.theme.GlyphSegmentedRow
import space.linuxct.glyphworks.ui.theme.glyphSegmentedColors
import space.linuxct.glyphworks.ui.theme.glyphSegmentedIcon
import space.linuxct.glyphworks.ui.theme.glyphSegmentedShape
import space.linuxct.glyphworks.ui.theme.lucent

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
            else Text(initial.uppercase(), Modifier.offset(y = 2.dp), style = MaterialTheme.typography.titleLarge)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CommunityBrowser(
    controller: CommunityController, active: Boolean, onInstalled: () -> Unit, modifier: Modifier, listState: LazyListState, say: Say?,
) {
    val context = LocalContext.current
    var selectedId by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<GalleryToy?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf(controller.query) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun submitSearch() {
        if (typed != controller.query) controller.search(typed)
    }
    fun closeSearch() {
        focusManager.clearFocus()
        keyboard?.hide()
        searchOpen = false
        typed = ""
        submitSearch()
    }
    // Let Android dismiss the IME first; only the next Back collapses the search UI.
    BackHandler(enabled = active && searchOpen && !WindowInsets.isImeVisible, onBack = ::closeSearch)
    // always the current copy of the toy, so a file that arrives while the card is open shows up
    val selected = controller.items.firstOrNull { it.id == selectedId }

    LaunchedEffect(controller, active) { if (active) controller.openGallery() }
    LifecycleResumeEffect(active) { if (active) controller.refreshAccount(); onPauseOrDispose { } }
    LaunchedEffect(searchOpen, typed) {
        if (searchOpen && typed != controller.query) {
            delay(400)
            submitSearch()
        }
    }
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
            if (controller.configured) {
                GallerySearchControls(
                    controller = controller,
                    open = searchOpen,
                    active = active,
                    query = typed,
                    onQueryChange = { typed = it.take(40) },
                    onToggle = { if (searchOpen) closeSearch() else searchOpen = true },
                    onSearch = {
                        submitSearch()
                        keyboard?.hide()
                    },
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
            val busy = !controller.hasListingResult || controller.loading
            val error = controller.error
            LazyColumn(Modifier.fillMaxSize().testTag("community-list"), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    busy && controller.items.isEmpty() && !controller.refreshing ->
                        items(4) { index -> GallerySkeletonRow(announceLoading = index == 0) }
                    !busy && error != null -> item {
                        Text(stringResource(error.res), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("community-error"))
                        OutlinedButton(onClick = controller::reload) { Text(stringResource(R.string.community_retry)) }
                    }
                }
                items(controller.items, key = { it.id }) { t ->
                    GalleryCard(t, installed = t.id in controller.installed, onOpen = { selectedId = t.id }, onInstall = { controller.install(t) })
                }
                if (controller.skipped > 0) item {
                    Text(pluralStringResource(R.plurals.community_skipped, controller.skipped, controller.skipped), style = MaterialTheme.typography.bodySmall)
                }
                if (controller.hasMore) item {
                    OutlinedButton(onClick = controller::loadMore, enabled = !controller.loading, modifier = Modifier.testTag("community-more")) { Text(stringResource(R.string.community_load_more)) }
                }
            }
            if (!busy && error == null && controller.items.isEmpty() && !controller.hasMore && controller.skipped == 0) {
                GalleryEmptyMessage(Modifier.matchParentSize())
            }
        }
    }

    selected?.takeIf { active && reporting == null }?.let { t ->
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

@Composable
private fun GalleryEmptyMessage(modifier: Modifier) {
    var windowCenterY by remember { mutableIntStateOf(Int.MIN_VALUE) }
    Box(
        modifier.onGloballyPositioned { coordinates ->
            windowCenterY = (coordinates.findRootCoordinates().size.height / 2f - coordinates.positionInRoot().y).roundToInt()
        },
        contentAlignment = Alignment { child, space, _ ->
            IntOffset(
                (space.width - child.width) / 2,
                (windowCenterY - child.height / 2).coerceIn(0, (space.height - child.height).coerceAtLeast(0)),
            )
        },
    ) {
        if (windowCenterY != Int.MIN_VALUE) Text(
            stringResource(R.string.community_empty),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
    }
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
@OptIn(ExperimentalLayoutApi::class)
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
                val username = controller.username
                val chooseUsername = stringResource(R.string.community_username_choose)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        username ?: chooseUsername,
                        modifier = Modifier.weight(1f).then(
                            // The pencil already announces this prompt when no username is set.
                            if (username == null) Modifier.clearAndSetSemantics { } else Modifier,
                        ),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    IconButton(
                        onClick = { open(Panel.Username) },
                        modifier = Modifier.size(48.dp).testTag("community-username"),
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = if (username == null) chooseUsername else stringResource(R.string.community_username_change),
                        )
                    }
                    IconButton(
                        onClick = { open(Panel.Recovery) },
                        modifier = Modifier.size(48.dp).testTag("community-recovery"),
                    ) {
                        Icon(Icons.Outlined.LockReset, contentDescription = stringResource(R.string.community_recovery_button))
                    }
                }
                HorizontalDivider()
                Text(stringResource(R.string.community_submissions), style = MaterialTheme.typography.titleMedium)
                when (val r = result) {
                    null -> Text(stringResource(R.string.community_loading))
                    is Outcome.Failed -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        LookupFailure(controller, r) { attempt++ }
                    }
                    is Outcome.Ok -> if (r.value.isEmpty()) Text(stringResource(R.string.community_no_submissions))
                    else LazyColumn(Modifier.weight(1f, fill = false).testTag("community-submissions"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(r.value, key = { it.id }) { item ->
                            Column {
                                Text(stringResource(item.moderationStatus.description, item.title))
                                FlowRow {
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
                val valid = RecoveryCode.normalize(typed) != null
                OutlinedTextField(
                    typed, { typed = it.take(40) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("recovery-field"),
                    label = { Text(stringResource(R.string.community_recovery_button)) },
                    supportingText = { Text(stringResource(R.string.community_err_code_shape)) },
                    isError = typed.isNotBlank() && !valid,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                )
                Button(
                    onClick = { controller.restore(typed) { onClose() } },
                    enabled = !controller.busy && valid,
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
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            RecoveryCode.display(code),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).testTag("recovery-code"),
        )
        IconButton(onClick = {
            val clip = android.content.ClipData.newPlainText("", code)
            // Keep it out of the clipboard preview and history where the system allows.
            if (android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
            Toast.makeText(context, R.string.community_recovery_copied, Toast.LENGTH_SHORT).show()
        }, modifier = Modifier.testTag("recovery-copy")) {
            Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.community_recovery_copy))
        }
    }
    Text(stringResource(R.string.community_recovery_warning), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun UsernameDialog(controller: CommunityController, onClose: () -> Unit) {
    var text by remember { mutableStateOf(controller.username.orEmpty()) }
    val problem = if (text.isEmpty()) null else ToyGalleryClient.usernameProblem(text.trim())
    CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onClose() },
        title = { Text(stringResource(R.string.community_username_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_username_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    text, { text = it.take(24) }, singleLine = true, isError = problem != null,
                    modifier = Modifier.fillMaxWidth().testTag("username-field"),
                    label = { Text(stringResource(R.string.community_username_label)) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    supportingText = {
                        Text(stringResource(if (problem == "official") R.string.community_username_reserved else R.string.community_username_rules))
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { controller.setUsername(text.trim(), onClose) },
                enabled = !controller.busy && text.isNotBlank() && problem == null && text.trim() != controller.username,
                modifier = Modifier.testTag("username-save"),
            ) { Text(stringResource(R.string.community_username_save)) }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !controller.busy) { Text(stringResource(R.string.community_cancel)) } },
    )
}

private enum class GalleryFilter(val kind: CommunityKind?, val label: Int, val tag: String) {
    ALL(null, R.string.community_filter_all, "filter-all"),
    TOYS(CommunityKind.TOY, R.string.community_filter_toys, "filter-toys"),
    ANIMATIONS(CommunityKind.ANIMATION, R.string.community_filter_animations, "filter-animations"),
}

@Composable
private fun GallerySearchControls(
    controller: CommunityController,
    open: Boolean,
    active: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggle: () -> Unit,
    onSearch: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val transition = updateTransition(open, label = "gallerySearch")
    val expansion = transition.animateFloat({ motion.defaultSpatialSpec() }, label = "width") {
        if (it) 1f else 0f
    }
    val fade = transition.animateFloat({ motion.defaultEffectsSpec() }, label = "opacity") {
        if (it) 1f else 0f
    }
    val moving = transition.isRunning || transition.currentState != open
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(open) { if (open && active) focusRequester.requestFocus() }

    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            BoxWithConstraints(
                // Reveal from the original start edge without reflowing the segment labels.
                Modifier.graphicsLayer {
                    clip = true
                    alpha = 1f - fade.value.coerceIn(0f, 1f)
                }.layout { measurable, constraints ->
                    val controls = measurable.measure(constraints.copy(minWidth = constraints.maxWidth))
                    val width = (controls.width * (1f - expansion.value.coerceIn(0f, 1f))).roundToInt()
                    layout(width, controls.height) { controls.placeRelative(0, 0) }
                }.then(if (open) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier),
                propagateMinConstraints = true,
            ) {
                if (!open || moving) {
                    // Material's selected segment also needs room for its check mark.
                    val labelSpace = maxWidth / GalleryFilter.entries.size - if (MaterialTheme.lucent) 0.dp else 26.dp
                    FilterRow(controller, compact = labelSpace < 84.dp * LocalDensity.current.fontScale, enabled = !open)
                }
            }
            GlyphSelectorAction(
                icon = if (open) Icons.Outlined.Close else Icons.Outlined.Search,
                label = stringResource(if (open) R.string.community_search_close else R.string.community_search),
                onClick = onToggle,
                modifier = Modifier.testTag("community-search-toggle"),
            )
            Box(Modifier.testTag("community-search-fill").graphicsLayer {
                clip = true
                alpha = fade.value.coerceIn(0f, 1f)
            }) {
                if (open || moving) GallerySearchField(query, onQueryChange, focusRequester, open, onSearch)
            }
        },
    ) { (filters, toggle, search), constraints ->
        val button = toggle.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val remaining = constraints.maxWidth - button.width
        val gap = 8.dp.roundToPx().coerceAtMost(remaining)
        val slotWidth = remaining - gap
        val filter = filters.measure(Constraints(maxWidth = slotWidth, maxHeight = constraints.maxHeight))
        val fieldWidth = slotWidth - filter.width
        val field = search.measure(Constraints.fixedWidth(fieldWidth).copy(maxHeight = constraints.maxHeight))
        val height = maxOf(constraints.minHeight, filter.height, button.height, field.height)
        layout(constraints.maxWidth, height) {
            filter.placeRelative(0, (height - filter.height) / 2)
            field.placeRelative(filter.width, (height - field.height) / 2)
            button.placeRelative(slotWidth + gap, (height - button.height) / 2)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GallerySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    enabled: Boolean,
    onSearch: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().then(
            if (enabled) Modifier.focusRequester(focusRequester).testTag("community-search")
            else Modifier.clearAndSetSemantics { hideFromAccessibility() },
        ),
        enabled = enabled,
        textStyle = textStyle.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        decorationBox = { input ->
            Box(
                Modifier.fillMaxWidth().height(48.dp)
                    .background(colors.surfaceContainerHigh, SearchBarDefaults.inputFieldShape)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) Text(
                    stringResource(R.string.community_search),
                    color = colors.onSurfaceVariant,
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false,
                )
                input()
            }
        },
    )
}

@Composable
private fun FilterRow(controller: CommunityController, compact: Boolean, enabled: Boolean) {
    val filters = GalleryFilter.entries
    val current = controller.filter
    NoRipple {
        GlyphSegmentedRow(
            selected = filters.indexOfFirst { it.kind == current },
            count = filters.size,
            modifier = Modifier.fillMaxWidth(),
        ) {
            for (filter in filters) {
                val selected = filter.kind == current
                SegmentedButton(
                    selected = selected,
                    onClick = { controller.showOnly(filter.kind) },
                    modifier = if (enabled) Modifier.testTag(filter.tag) else Modifier,
                    enabled = enabled,
                    shape = glyphSegmentedShape(index = filter.ordinal, count = filters.size),
                    colors = glyphSegmentedColors(selected),
                    icon = glyphSegmentedIcon(selected),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    val label = stringResource(filter.label)
                    if (compact && filter == GalleryFilter.ANIMATIONS) {
                        Text(
                            stringResource(R.string.community_filter_animations_short),
                            Modifier.clearAndSetSemantics { contentDescription = label },
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    } else Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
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
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    CommunityItemRow(content = { modifier ->
        Row(modifier.heightIn(min = 56.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            preview()
            Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }) {
        OutlinedButton(onClick = pick, enabled = checked && !alreadyUploaded, modifier = Modifier.testTag(tag)) {
            Text(stringResource(when {
                alreadyUploaded -> R.string.community_uploaded
                replacing -> R.string.community_update
                else -> R.string.community_upload
            }))
        }
    }
}

/** Move the action below its item rather than reducing a title to a few characters. */
@Composable
private fun CommunityItemRow(content: @Composable (Modifier) -> Unit, action: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 280.dp * LocalDensity.current.fontScale) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalAlignment = Alignment.End) {
                content(Modifier.fillMaxWidth())
                action()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                content(Modifier.weight(1f))
                action()
            }
        }
    }
}

@Composable
private fun GallerySkeletonRow(announceLoading: Boolean) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val loading = if (announceLoading) stringResource(R.string.community_loading) else null
    Card(Modifier.fillMaxWidth().testTag("community-skeleton").then(
        if (loading != null) Modifier.semantics { contentDescription = loading } else Modifier,
    )) {
        CommunityItemRow(content = { modifier ->
            Row(modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(64.dp).background(tint, CircleShape))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.fillMaxWidth(0.65f).height(14.dp).background(tint, CircleShape))
                    Box(Modifier.fillMaxWidth(0.88f).height(9.dp).background(tint, CircleShape))
                    Box(Modifier.fillMaxWidth(0.54f).height(9.dp).background(tint, CircleShape))
                }
            }
        }) {
            Box(Modifier.padding(end = 10.dp).size(width = 82.dp, height = 38.dp).background(tint, CircleShape))
        }
    }
}

@Composable
private fun GalleryCard(t: GalleryToy, installed: Boolean, onOpen: () -> Unit, onInstall: () -> Unit) {
    // The feed only reads stored frames. Code-only toys stay blank here until their detail opens.
    val toy = t.toy
    val thumb = remember(toy) { toy?.let { ToyStill.cells(it) ?: IntArray(CELLS) } }
    val by = stringResource(R.string.community_by, t.author.ifBlank { stringResource(R.string.community_anonymous) })
    Card(Modifier.fillMaxWidth()) {
        CommunityItemRow(content = { modifier ->
            Row(
                modifier.clickable(onClick = onOpen).testTag("gallery-${t.id}").padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (thumb == null) Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), CircleShape))
                else MatrixDisc(thumb, Modifier.size(64.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(by + dateSuffix(t.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val kind = stringResource(if (t.kind == CommunityKind.ANIMATION) R.string.community_kind_animation else R.string.community_kind_toy)
                    Text(
                        if (toy == null) kind else "$kind \u00b7 ${ToyBudget.measure(toy).label}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }) {
            OutlinedButton(onClick = onInstall, enabled = !installed, modifier = Modifier.padding(end = 10.dp).testTag("install-${t.id}")) {
                Text(stringResource(if (installed) R.string.community_installed else R.string.community_install))
            }
        }
    }
}

private fun dateSuffix(iso: String): String = runCatching {
    " \u00b7 " + DateUtils.getRelativeTimeSpanString(java.time.Instant.parse(iso).toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
}.getOrDefault("")

/** Play the same stored timeline that Install uses, even for designs normally triggered by a key. */
internal fun animationPreviewToy(toy: Toy): Toy {
    val animation = toy.animation.keys.firstOrNull()
    val start = if (animation != null) "play_anim(\"$animation\")"
        else toy.framedata.keys.firstOrNull()?.let { "show_frame(\"$it\")" } ?: return toy
    return toy.copy(code = "def on_start():\n $start")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailDialog(t: GalleryToy, controller: CommunityController, installed: Boolean, mine: Boolean, onReport: () -> Unit, onClose: () -> Unit) {
    CommunityAlertDialog(
        onDismissRequest = onClose,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.community_by, t.author.ifBlank { stringResource(R.string.community_anonymous) }), style = MaterialTheme.typography.bodySmall)
                val toy = t.toy
                // Size the dialog for the preview from its first frame, so the Android window
                // does not have to resize and recenter as soon as the download finishes.
                Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) {
                    if (toy == null) {
                        Text(stringResource(R.string.community_loading), modifier = Modifier.testTag("community-loading"))
                    } else key(t.id, toy) {
                        val interactive = t.kind == CommunityKind.TOY
                        val preview = remember(toy, interactive) { if (interactive) toy else animationPreviewToy(toy) }
                        ToyPreviewPanel(preview, Modifier.fillMaxSize().testTag("community-preview"), interactive = interactive)
                    }
                }
            }
        },
        confirmButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                if (mine) TextButton(onClick = { controller.deleteMine(t, onClose) }, modifier = Modifier.testTag("detail-delete")) { Text(stringResource(R.string.community_delete_mine)) }
                else TextButton(onClick = onReport, modifier = Modifier.testTag("detail-report")) { Text(stringResource(R.string.community_report)) }
                TextButton(onClick = onClose) { Text(stringResource(R.string.community_close)) }
                TextButton(onClick = { controller.install(t) }, enabled = !installed, modifier = Modifier.testTag("detail-install")) {
                    Text(stringResource(if (installed) R.string.community_installed else R.string.community_install))
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportDialog(t: GalleryToy, controller: CommunityController, onDone: () -> Unit) {
    var reason by remember { mutableStateOf<String?>(null) }
    CommunityAlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(if (t.kind == CommunityKind.ANIMATION) R.string.community_report_animation_title else R.string.community_report_title)) },
        text = {
            FlowRow(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
