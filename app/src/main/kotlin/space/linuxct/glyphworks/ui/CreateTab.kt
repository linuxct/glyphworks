package space.linuxct.glyphworks.ui

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog
import space.linuxct.glyphworks.ui.theme.GlyphDropdownMenu
import space.linuxct.glyphworks.ui.theme.GlyphDialogSurface
import space.linuxct.glyphworks.ui.theme.glyphCorner
import space.linuxct.glyphworks.ui.theme.glyphSegmentedColors
import space.linuxct.glyphworks.ui.theme.glyphSegmentedIcon
import space.linuxct.glyphworks.ui.theme.glyphSegmentedShape
import space.linuxct.glyphworks.ui.theme.GlyphSegmentedRow
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.BuildConfig
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.design.DESIGN_FORMAT
import space.linuxct.glyphworks.core.design.DESIGN_FORMAT_VERSION
import space.linuxct.glyphworks.core.design.DEFAULT_LEVELS
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.design.DesignCodec
import space.linuxct.glyphworks.core.design.DesignFrame
import space.linuxct.glyphworks.core.design.DesignFrames
import space.linuxct.glyphworks.core.design.DesignKind
import space.linuxct.glyphworks.core.design.DesignVariant
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.core.design.nowIsoUtc
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.screens.CustomScreen
import space.linuxct.glyphworks.toyengine.CELLS
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToySamples
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.ToyThumbnail as EngineThumbnail
import space.linuxct.glyphworks.toyengine.ui.MatrixDisc
import space.linuxct.glyphworks.toyengine.ui.ToyBuilderActivity
import space.linuxct.glyphworks.toyengine.ui.ToyDemoActivity
import space.linuxct.glyphworks.toyengine.ui.playOnMatrix
import space.linuxct.glyphworks.ui.design.DemoTarget
import space.linuxct.glyphworks.ui.design.DesignDemoActivity
import space.linuxct.glyphworks.ui.design.DesignEditorActivity
import space.linuxct.glyphworks.ui.design.LocalDemoTargets
import space.linuxct.glyphworks.ui.design.demoTarget
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun CreateTab(
    innerPadding: PaddingValues,
    @Suppress("UNUSED_PARAMETER") listState: LazyListState,
    state: CreateState,
    onUpload: ((String, Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { Core.designStore }

    val toyStore = remember { Core.toyStore }
    val exportToy = rememberToyExporter()
    val access = rememberToyAccess()
    val feed = rememberFeedEntries()
    var designs by remember { mutableStateOf<List<Design>?>(null) }
    var toys by remember { mutableStateOf<List<ToyStore.Entry>?>(null) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(state) {
        // Re-read both directories when returning from another activity, and subscribe before the
        // first read so an in-app install cannot fall between that read and the subscription.
        val designUpdates = scope.launch {
            libraryChanges(store::addChangeListener, store::removeChangeListener).collect {
                designs = withContext(Dispatchers.IO) { store.list() }
            }
        }
        val toyUpdates = scope.launch {
            withContext(Dispatchers.IO) { ToySamples.seedOnce(toyStore, toyStore.directory) }
            libraryChanges(toyStore::addChangeListener, toyStore::removeChangeListener).collect {
                toys = withContext(Dispatchers.IO) { toyStore.list() }
            }
        }
        resumed = true
        onPauseOrDispose {
            resumed = false
            designUpdates.cancel()
            toyUpdates.cancel()
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { pruneSharedCache(shareCacheDir(context), System.currentTimeMillis()) }
    }

    val library = remember(designs, toys) {
        designs?.let { animations -> toys?.let { libraryItems(animations, it) } }
    }
    val saveFailed = stringResource(R.string.create_save_failed)
    val unnamed = stringResource(R.string.pref_custom_unnamed)
    val exportedTemplate = stringResource(R.string.create_exported)
    val exportFailed = stringResource(R.string.create_export_failed)
    val importedTemplate = stringResource(R.string.create_imported)
    val showMessage = showOnMatrixMessage(afterEditor = false)
    var pendingRename by remember { mutableStateOf<LibraryItem?>(null) }
    var pendingDelete by remember { mutableStateOf<LibraryItem?>(null) }
    var importError by rememberSaveable { mutableStateOf<String?>(null) }

    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(DESIGN_MIME),
    ) { uri: Uri? ->
        val id = pendingExportId
        pendingExportId = null
        if (uri != null && id != null) {
            scope.launch {
                val name = withContext(Dispatchers.IO) {
                    val design = store.load(id) ?: return@withContext null
                    if (writeDesign(context, uri, design)) design.name else null
                }
                val message = if (name != null) {
                    exportedTemplate.format(name.ifBlank { unnamed })
                } else {
                    exportFailed
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    importLibraryUri(context, uri, store, Core.toyStore, Core.glyphLink.size)
                }
                when (val outcome = imported) {
                    is ImportOutcome.Ok -> {
                        Toast.makeText(
                            context,
                            importedTemplate.format(outcome.name.ifBlank { unnamed }),
                            Toast.LENGTH_SHORT,
                        ).show()
                        state.gridState.animateScrollToItem(0)
                    }
                    is ImportOutcome.Failed -> importError = outcome.reason
                }
            }
        }
    }

    val onImport = { importLauncher.launch(arrayOf(DESIGN_MIME)) }

    val clock = remember { PreviewClock() }

    var onScreen by remember { mutableStateOf(false) }

    LaunchedEffect(clock) {
        snapshotFlow { resumed && onScreen && clock.animating }.collectLatest { run ->
            if (!run) return@collectLatest
            while (true) {
                withFrameMillis { clock.advance(it) }
            }
        }
    }

    val columns = designGridColumns(LocalWindowInfo.current.containerDpSize.width)

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { onScreen = !it.boundsInWindow().isEmpty },
        state = state.gridState,
        contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + NAV_PILL_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(DESIGN_GRID_GUTTER),
    ) {
        when {
            library == null -> Unit

            library.isEmpty() -> {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    CreateEmptyState(
                        onStart = { state.newDesignRequested = true },
                        onImport = onImport,
                    )
                }
            }

            else -> {
                item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        HintText(stringResource(R.string.create_hint))
                        ImportButton(onImport)
                    }
                }
                itemsIndexed(library, key = { _, item -> item.feedId }) { index, item ->
                    val design = (item as? LibraryItem.Animation)?.design
                    val entry = (item as? LibraryItem.Interactive)?.entry
                    val name = item.name.ifBlank { if (entry == null) unnamed else stringResource(R.string.toy_builder_default_name) }
                    val copyName = stringResource(R.string.create_copy_suffix, name)
                    LibraryCard(
                        item = item,
                        name = name,
                        clock = clock,
                        home = PokemonCodename.ofSize(Core.glyphLink.size),
                        inFeed = feed.any { it.id == item.feedId },
                        onFeed = { id, add ->
                            if (add && entry != null) access.request(entry) { Core.setInFeed(id, true) }
                            else Core.setInFeed(id, add)
                        },
                        onAccess = if (entry == null) null else { { access.manage(entry) } },
                        onRename = { pendingRename = item },
                        onOpen = {
                            context.startActivity(if (entry != null) ToyBuilderActivity.intent(context, entry.id)
                                else DesignEditorActivity.intent(context, item.id))
                        },
                        onShow = {
                            fun show() {
                                val outcome = if (design != null) showDesignOnMatrix(design) else playOnMatrix(item.feedId)
                                Toast.makeText(context, showMessage(outcome), Toast.LENGTH_SHORT).show()
                            }
                            if (entry == null) show() else access.request(entry, ::show)
                        },
                        onDuplicate = design?.let { {
                            scope.launch {
                                val ok = state.duplicate(store, it, copyName)
                                if (!ok) Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                            }
                        } },
                        onDelete = { pendingDelete = item },
                        onExport = {
                            if (entry != null) exportToy(entry)
                            else if (design != null) {
                                pendingExportId = design.id
                                exportLauncher.launch(designFileName(design))
                            }
                        },
                        onShare = {
                            scope.launch {
                                val uri = withContext(Dispatchers.IO) { writeShareCopy(context, item) }
                                val title = context.getString(if (entry == null) R.string.create_share_chooser else R.string.toy_share_chooser)
                                if (uri == null || !startShare(context, uri, item.name, title)) {
                                    val error = if (entry == null) R.string.create_shared_failed else R.string.toy_shared_failed
                                    Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onUpload = onUpload,
                        placement = Modifier
                            .animateItem(
                                fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                                placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            )
                            .padding(designCellPadding(index % columns, columns)),
                        discSideInset = designDiscSideInset(index % columns, columns),
                    )
                }
            }
        }
    }

    if (state.newDesignRequested) {
        NewDesignDialog(
            suggestedName = remember(designs) {
                generateDesignName(designs.orEmpty().mapTo(HashSet()) { it.name })
            },
            defaultTarget = remember { homeCodename() },
            onDismiss = { state.newDesignRequested = false },
            onCreateToy = { name ->
                state.newDesignRequested = false
                scope.launch {
                    val id = ToyStore.newId()
                    val saved = withContext(Dispatchers.IO) {
                        toyStore.save(id, name, Toy(modified = System.currentTimeMillis() / 1000))
                    }
                    if (saved) context.startActivity(ToyBuilderActivity.intent(context, id))
                    else Toast.makeText(context, R.string.toy_save_failed, Toast.LENGTH_SHORT).show()
                }
            },
            onCreate = { name, kind, targets ->
                state.newDesignRequested = false
                scope.launch {
                    val ok = state.create(context, store, name, kind, targets)
                    if (ok) {
                        state.gridState.animateScrollToItem(0)
                    } else {
                        Toast.makeText(context, saveFailed, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    pendingRename?.let { item ->
        RenameLibraryDialog(
            item = item,
            onDismiss = { pendingRename = null },
            onRename = { newName ->
                pendingRename = null
                scope.launch {
                    val ok = when (item) {
                        is LibraryItem.Animation -> state.rename(store, item.id, newName)
                        is LibraryItem.Interactive -> withContext(Dispatchers.IO) {
                            val current = toyStore.load(item.id) ?: return@withContext false
                            toyStore.save(item.id, newName, current.toy.copy(modified = System.currentTimeMillis() / 1000))
                        }
                    }
                    if (ok) Core.refreshFeed() else {
                        Toast.makeText(context,
                            if (item is LibraryItem.Interactive) R.string.toy_save_failed else R.string.create_save_failed,
                            Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    importError?.let { reason ->
        ImportFailedDialog(reason) { importError = null }
    }

    pendingDelete?.let { item ->
        DeleteLibraryDialog(
            item = item,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    val removed = withContext(Dispatchers.IO) {
                        when (item) {
                            is LibraryItem.Animation -> store.delete(item.id)
                            is LibraryItem.Interactive -> toyStore.delete(item.id)
                        }
                    }
                    if (removed) Core.setInFeed(item.feedId, false)
                    else Toast.makeText(context, R.string.library_delete_failed, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    CreateTourOffer(state)
}

private fun libraryChanges(add: (() -> Unit) -> Unit, remove: (() -> Unit) -> Unit) = callbackFlow<Unit> {
    val listener: () -> Unit = { trySend(Unit) }
    add(listener)
    listener()
    awaitClose { remove(listener) }
}.conflate()

/** Namespace the lazy keys as well as the feed ids: a toy and a design can share a raw id. */
internal sealed class LibraryItem(val id: String, val name: String, val feedId: String, val modified: Long) {
    class Animation(val design: Design) : LibraryItem(
        design.id, design.name, FeedIds.design(design.id), Instant.parse(design.modifiedAt).epochSecond,
    )
    class Interactive(val entry: ToyStore.Entry) : LibraryItem(
        entry.id, entry.name, FeedIds.toy(entry.id), entry.toy.modified,
    )
}

internal fun libraryItems(designs: List<Design>, toys: List<ToyStore.Entry>): List<LibraryItem> =
    buildList(designs.size + toys.size) {
        designs.mapTo(this, LibraryItem::Animation)
        toys.mapTo(this, LibraryItem::Interactive)
        sortWith(compareByDescending<LibraryItem> { it.modified }.thenBy { it.feedId })
    }

@Composable
private fun CreateTourOffer(state: CreateState) {
    val context = LocalContext.current
    val inDemo = LocalDemoTargets.current != null
    var offering by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.visited, inDemo) {
        val prompted = Core.prefs.getBoolean(
            PrefKeys.CREATE_TOUR_PROMPTED,
            PrefKeys.CREATE_TOUR_PROMPTED_DEF,
        )
        if (!shouldOfferCreateTour(visited = state.visited, prompted = prompted, inDemo = inDemo)) {
            return@LaunchedEffect
        }
        Core.prefs.putBoolean(PrefKeys.CREATE_TOUR_PROMPTED, true)
        offering = true
    }

    if (offering) {
        MotionDialog(onDismiss = { offering = false }) { dismiss ->
            TourOfferCard(
                title = stringResource(R.string.create_tour_title),
                body = stringResource(R.string.create_tour_body),
                confirmLabel = stringResource(R.string.create_tour_watch),
                onConfirm = {
                    offering = false
                    context.startActivity(DesignDemoActivity.intent(context))
                },
                dismissLabel = stringResource(R.string.create_tour_skip),
                onDismiss = dismiss,
            )
        }
    }
}

internal fun shouldOfferCreateTour(visited: Boolean, prompted: Boolean, inDemo: Boolean): Boolean =
    visited && !prompted && !inDemo

@Composable
internal fun TourOfferCard(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
) {
    GlyphDialogSurface {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(dismissLabel) }
                TextButton(onClick = onConfirm) { Text(confirmLabel) }
            }
        }
    }
}

internal fun homeCodename(): PokemonCodename =
    PokemonCodename.ofSize(Core.glyphLink.size) ?: PokemonCodename.BELLSPROUT

internal fun designTargetOptions(): List<Set<PokemonCodename>> =
    PokemonCodename.entries.map { setOf(it) } + listOf(PokemonCodename.entries.toSet())

internal fun seedVariants(
    targets: Set<PokemonCodename>,
    home: PokemonCodename,
): Map<String, DesignVariant> {
    val chosen = targets.ifEmpty { setOf(home) }
    return PokemonCodename.entries.filter { it in chosen }.associate { codename ->
        codename.codename to if (codename == home) {
            DesignVariant(frames = listOf(DesignFrame(cells = DesignFrames.blank(codename))))
        } else {
            DesignVariant()
        }
    }
}

internal class CreateState {

    val gridState = LazyGridState()

    var newDesignRequested by mutableStateOf(false)

    var visited by mutableStateOf(false)

    suspend fun create(
        context: Context,
        store: DesignStore,
        name: String,
        kind: DesignKind,
        targets: Set<PokemonCodename>,
    ): Boolean {
        val now = nowIsoUtc()
        val variants = seedVariants(targets, homeCodename())
        val design = Design(
            format = DESIGN_FORMAT,
            formatVersion = DESIGN_FORMAT_VERSION,
            id = withContext(Dispatchers.IO) { store.allocateId() },
            name = name.take(DesignCodec.MAX_NAME_LENGTH),
            author = Core.prefs.getString(PrefKeys.CREATOR_NAME, PrefKeys.CREATOR_NAME_DEF)
                .take(DesignCodec.MAX_AUTHOR_LENGTH),
            createdAt = now,
            modifiedAt = now,
            createdWith = createdWith(),
            kind = kind,
            levels = DEFAULT_LEVELS,
            variants = variants,
        )
        return withContext(Dispatchers.IO) { saveRespectingAuthor(store, design) }
    }

    suspend fun duplicate(store: DesignStore, design: Design, newName: String): Boolean {
        val now = nowIsoUtc()
        val copy = design.copy(
            id = withContext(Dispatchers.IO) { store.allocateId() },
            name = newName.take(DesignCodec.MAX_NAME_LENGTH),
            createdAt = now,
            modifiedAt = now,
        )
        return withContext(Dispatchers.IO) { saveRespectingAuthor(store, copy) }
    }

    suspend fun rename(store: DesignStore, id: String, name: String): Boolean {
        return withContext(Dispatchers.IO) {
            val stored = store.load(id) ?: return@withContext false
            val renamed = stored.copy(
                name = name.take(DesignCodec.MAX_NAME_LENGTH),
                modifiedAt = nowIsoUtc(),
            )
            saveRespectingAuthor(store, renamed)
        }
    }
}

internal sealed interface ImportOutcome {
    data class Ok(val name: String) : ImportOutcome
    data class Failed(val reason: String) : ImportOutcome
}

internal fun saveRespectingAuthor(store: DesignStore, design: Design): Boolean {
    val stored = store.load(design.id)?.author
    val safe = if (!stored.isNullOrEmpty()) design.copy(author = stored) else design
    return store.save(safe)
}

internal sealed interface ShowOnMatrix {

    data object Shown : ShowOnMatrix

    data object ShownWhenEnabled : ShowOnMatrix

    data class NoArt(val codename: PokemonCodename?) : ShowOnMatrix
}

internal fun showDesignOnMatrix(design: Design): ShowOnMatrix {
    val codename = PokemonCodename.ofSize(Core.glyphLink.size)
    val frames = codename?.let { design.variantFor(it)?.frames }.orEmpty()
    if (frames.isEmpty()) return ShowOnMatrix.NoArt(codename)

    Core.prefs.putString(PrefKeys.CUSTOM_DESIGN_ID, design.id)
    Core.prefs.putBoolean(PrefKeys.screenEnabled(CustomScreen.ID), true)
    selectToy(CustomScreen.ID)
    Core.scheduler.run { Core.screenManager.refreshCurrentScreen() }

    val driven = Core.prefs.getBoolean(PrefKeys.MASTER_TOGGLE, PrefKeys.MASTER_TOGGLE_DEF) ||
        Core.arbiter.toyBound
    return if (driven) ShowOnMatrix.Shown else ShowOnMatrix.ShownWhenEnabled
}

@Composable
internal fun showOnMatrixMessage(afterEditor: Boolean): (ShowOnMatrix) -> String {
    val shown = stringResource(
        if (afterEditor) R.string.create_shown_on_close else R.string.create_shown,
    )
    val whenEnabled = stringResource(R.string.create_shown_needs_capture)
    val noArt = stringResource(R.string.create_show_no_art)
    val noArtFor = stringResource(R.string.create_show_no_art_for)
    val deviceNames = PokemonCodename.entries.associateWith { stringResource(it.displayNameRes()) }
    return { result ->
        when (result) {
            is ShowOnMatrix.Shown -> shown
            is ShowOnMatrix.ShownWhenEnabled -> whenEnabled
            is ShowOnMatrix.NoArt ->
                result.codename?.let { noArtFor.format(deviceNames[it]) } ?: noArt
        }
    }
}

private fun createdWith(): String =
    "GlyphWorks ${BuildConfig.VERSION_NAME}".take(DesignCodec.MAX_CREATED_WITH_LENGTH)

private fun designCellPadding(column: Int, columns: Int): PaddingValues = PaddingValues(
    start = if (column == 0) DESIGN_GRID_OUTER_MARGIN else DESIGN_GRID_GUTTER / 2,
    end = if (column == columns - 1) DESIGN_GRID_OUTER_MARGIN else DESIGN_GRID_GUTTER / 2,
)

private val DESIGN_CARD_CORNER = 20.dp
private val DESIGN_CARD_MENU_BUTTON = DESIGN_CARD_CORNER * 2

private val DESIGN_CARD_MENU_TARGET = 48.dp

@Composable
internal fun LibraryCard(
    item: LibraryItem,
    name: String,
    clock: PreviewClock,
    home: PokemonCodename?,
    inFeed: Boolean,
    onFeed: (String, Boolean) -> Unit,
    onOpen: () -> Unit,
    onShow: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: (() -> Unit)?,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onUpload: ((String, Boolean) -> Unit)?,
    placement: Modifier,
    discSideInset: Dp,
    onAccess: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val type = stringResource(if (item is LibraryItem.Animation) R.string.library_type_animation else R.string.library_type_toy)
    val text = when (item) {
        is LibraryItem.Animation -> rememberDesignCardText(item.design, name)
        is LibraryItem.Interactive -> {
            val toy = item.entry.toy
            val frames = LocalResources.current.getQuantityString(R.plurals.create_frame_count, toy.framedata.size, toy.framedata.size)
            val credit = if (toy.author.isNotBlank()) stringResource(R.string.create_by, toy.author)
                else DateUtils.getRelativeTimeSpanString(toy.modified * 1000).toString()
            DesignCardText(frames, credit, "$name$META_SEPARATOR$frames$META_SEPARATOR$credit")
        }
    }
    Card(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .then(placement),
        shape = glyphCorner(DESIGN_CARD_CORNER, 28.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            val disc = Modifier.align(Alignment.TopCenter)
                .padding(start = discSideInset, end = discSideInset, top = DESIGN_DISC_TOP_INSET)
                .fillMaxWidth().aspectRatio(1f)
            when (item) {
                is LibraryItem.Animation -> {
                    val art = remember(item.design, home) { designPreviewArt(item.design, home) }
                    DesignPreviewDisc(art, rememberPreviewPlayer(art, clock), disc)
                }
                is LibraryItem.Interactive -> {
                    // A real, deterministic rendering of the toy, without a game thread per card.
                    val toy = item.entry.toy
                    val cells by produceState(BLANK_TOY_CELLS, toy) {
                        value = withContext(Dispatchers.Default) { EngineThumbnail.cells(toy, 700L) }
                    }
                    MatrixDisc(cells, disc)
                }
            }
            val menuInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(DESIGN_CARD_MENU_TARGET)
                    .clickable(
                        interactionSource = menuInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = { menuOpen = true },
                    ),
                contentAlignment = Alignment.TopEnd,
            ) {
                Box(
                    modifier = Modifier
                        .size(DESIGN_CARD_MENU_BUTTON)
                        .clip(CircleShape)
                        .indication(menuInteraction, ripple()),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.create_more, name),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                GlyphDropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = MaterialTheme.shapes.large,
                ) {
                    fun choose(action: () -> Unit) { menuOpen = false; action() }
                    LibraryMenuItem(R.string.create_show, Icons.Outlined.Smartphone) { choose(onShow) }
                    LibraryMenuItem(
                        if (inFeed) R.string.library_remove_feed else R.string.library_add_feed,
                        if (inFeed) Icons.Outlined.RemoveCircleOutline else Icons.Outlined.AddCircleOutline,
                    ) { choose { onFeed(item.feedId, !inFeed) } }
                    if (onAccess != null && item is LibraryItem.Interactive &&
                        remember(item.entry.toy.code) { usesToyAccess(item.entry.toy) }) {
                        LibraryMenuItem(R.string.toy_data_access, Icons.Outlined.PrivacyTip) { choose(onAccess) }
                    }
                    LibraryMenuItem(R.string.create_rename, Icons.Outlined.DriveFileRenameOutline) { choose(onRename) }
                    onDuplicate?.let { LibraryMenuItem(R.string.create_duplicate, Icons.Outlined.ContentCopy) { choose(it) } }
                    LibraryMenuItem(R.string.create_share, Icons.Outlined.Share) { choose(onShare) }
                    LibraryMenuItem(R.string.create_export, Icons.Outlined.Download) { choose(onExport) }
                    onUpload?.let { upload ->
                        LibraryMenuItem(R.string.library_upload, Icons.Outlined.Upload) {
                            choose { upload(item.id, item is LibraryItem.Interactive) }
                        }
                    }
                    LibraryMenuItem(R.string.create_delete, Icons.Outlined.DeleteOutline) { choose(onDelete) }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)
                .clearAndSetSemantics { contentDescription = "$type$META_SEPARATOR${text.spoken}" },
        ) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(type, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(
                text.meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text.credit,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val BLANK_TOY_CELLS = IntArray(CELLS)

@Composable
private fun LibraryMenuItem(label: Int, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(MenuDefaults.LeadingIconSize)) },
        onClick = onClick,
    )
}

@Immutable
internal class DesignCardText(
    val meta: String,
    val credit: String,
    val spoken: String,
)

internal class DesignCardStrings(
    val noArt: String,
    val kindStatic: String,
    val kindDynamic: String,
    val frameCount: (Int) -> String,
    val by: (String) -> String,
    val variantEmpty: (String) -> String,
    val deviceName: (PokemonCodename) -> String,
)

@Composable
private fun rememberDesignCardStrings(): DesignCardStrings {
    val resources = LocalResources.current
    return remember(resources) {
        DesignCardStrings(
            noArt = resources.getString(R.string.create_no_art),
            kindStatic = resources.getString(R.string.create_kind_static),
            kindDynamic = resources.getString(R.string.create_kind_dynamic),
            frameCount = { n -> resources.getQuantityString(R.plurals.create_frame_count, n, n) },
            by = { author -> resources.getString(R.string.create_by, author) },
            variantEmpty = { name -> resources.getString(R.string.create_variant_empty, name) },
            deviceName = { codename -> resources.getString(codename.displayNameRes()) },
        )
    }
}

@Composable
private fun rememberDesignCardText(design: Design, name: String): DesignCardText {
    val strings = rememberDesignCardStrings()
    return remember(design, name, strings) {
        designCardText(design, name, strings)
    }
}

internal fun designCardText(design: Design, name: String, strings: DesignCardStrings): DesignCardText {
    val frames = designFrameCount(design)
    val date = formatTimestamp(design.modifiedAt)
    return DesignCardText(
        meta = designMeta(frames, strings),
        credit = designCredit(design, date, strings),
        spoken = name + META_SEPARATOR + designSummary(design, frames, strings) +
            META_SEPARATOR + designProvenance(design, date, strings),
    )
}

internal fun designFrameCount(design: Design): Int =
    design.variants.values.maxOfOrNull { it.frames.size } ?: 0

private fun designMeta(frames: Int, strings: DesignCardStrings): String =
    if (frames == 0) strings.noArt else strings.frameCount(frames)

private fun designCredit(design: Design, date: String, strings: DesignCardStrings): String =
    if (design.author.isNotBlank()) strings.by(design.author) else date

private fun designSummary(design: Design, frames: Int, strings: DesignCardStrings): String {
    val kind = if (design.kind == DesignKind.DYNAMIC) strings.kindDynamic else strings.kindStatic
    val parts = mutableListOf(kind, strings.frameCount(frames))
    if (design.author.isNotBlank()) parts += strings.by(design.author)
    return parts.joinToString(META_SEPARATOR)
}

private fun designProvenance(design: Design, date: String, strings: DesignCardStrings): String {
    val present = PokemonCodename.entries.mapNotNull { codename ->
        val variant = design.variantFor(codename) ?: return@mapNotNull null
        val name = strings.deviceName(codename)
        if (variant.frames.isEmpty()) strings.variantEmpty(name) else name
    }
    val variants = if (present.isEmpty()) strings.noArt else present.joinToString(META_SEPARATOR)
    return variants + META_SEPARATOR + date
}

private const val META_SEPARATOR = " · "

internal fun formatTimestamp(iso: String): String = try {
    DATE_FORMAT.format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
} catch (e: Exception) {
    iso.take(10)
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
internal fun CreateEmptyState(onStart: () -> Unit, onImport: () -> Unit) {
    Column(Modifier.padding(top = 24.dp)) {
        SectionCard {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.create_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.create_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = onStart, colors = filledButtonColors()) {
                        Text(stringResource(R.string.create_empty_action), textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onImport) { ImportLabel() }
                }
            }
        }
    }
}

@Composable
private fun ImportButton(onImport: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 6.dp)) {
        Button(onClick = onImport, colors = filledButtonColors()) { ImportLabel() }
    }
}

@Composable
private fun ImportLabel() {
    Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(stringResource(R.string.create_import), textAlign = TextAlign.Center)
}

@Composable
private fun filledButtonColors(): ButtonColors = if (isSystemInDarkTheme()) {
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.secondary,
        contentColor = MaterialTheme.colorScheme.onSecondary,
    )
} else {
    ButtonDefaults.buttonColors()
}

internal enum class NewItemKind(val label: Int, val hint: Int) {
    STATIC(R.string.create_kind_static, R.string.create_kind_hint_static),
    DYNAMIC(R.string.create_kind_dynamic, R.string.create_kind_hint_dynamic),
    TOY(R.string.library_type_toy, R.string.create_kind_hint_toy),
}

@Composable
internal fun NewDesignDialog(
    suggestedName: String,
    defaultTarget: PokemonCodename,
    onDismiss: () -> Unit,
    onCreateToy: (String) -> Unit,
    onCreate: (String, DesignKind, Set<PokemonCodename>) -> Unit,
) {
    var name by remember { mutableStateOf(suggestedName) }
    var kind by remember { mutableStateOf(NewItemKind.STATIC) }
    var target by remember(defaultTarget) { mutableStateOf(setOf(defaultTarget)) }
    GlyphAlertDialog(
        modifier = Modifier.width(dialogCardWidth()).padding(vertical = DIALOG_VERTICAL_MARGIN),
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_new)) },
        text = {
            NewDesignFields(
                name = name,
                onName = { name = it },
                kind = kind,
                onKind = { kind = it },
                target = target,
                onTarget = { target = it },
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (kind != NewItemKind.TOY || name.trim().length <= ToyStore.MAX_NAME),
                onClick = {
                    val title = name.trim()
                    when (kind) {
                        NewItemKind.STATIC -> onCreate(title, DesignKind.STATIC, target)
                        NewItemKind.DYNAMIC -> onCreate(title, DesignKind.DYNAMIC, target)
                        NewItemKind.TOY -> onCreateToy(title)
                    }
                },
            ) {
                Text(stringResource(R.string.create_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.create_cancel)) }
        },
    )
}

@Composable
internal fun NewDesignFields(
    name: String,
    onName: (String) -> Unit,
    kind: NewItemKind,
    onKind: (NewItemKind) -> Unit,
    target: Set<PokemonCodename>,
    onTarget: (Set<PokemonCodename>) -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        val nameError = if (kind == NewItemKind.TOY && name.trim().length > ToyStore.MAX_NAME) {
            stringResource(R.string.create_toy_name_limit, ToyStore.MAX_NAME)
        } else null
        DesignNameField(
            name = name,
            onName = onName,
            modifier = Modifier.fillMaxWidth(),
            nameError = nameError,
        )
        Spacer(Modifier.height(16.dp))
        NewDesignKind(kind, onKind)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(kind.hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (kind == NewItemKind.TOY) {
            if (LocalDemoTargets.current == null) {
                val context = LocalContext.current
                TextButton(onClick = { context.startActivity(ToyDemoActivity.intent(context)) }) {
                    Text(stringResource(R.string.toy_demo_try))
                }
            }
            return@Column
        }
        val targetOptions = remember { designTargetOptions() }

        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.create_target_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.selectableGroup()) {
            targetOptions.forEach { option ->
                ChoiceRow(
                    label = targetLabel(option),
                    selected = option == target,
                    onSelect = { onTarget(option) },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(
                if (target.size > 1) {
                    R.string.create_target_hint_both
                } else {
                    R.string.create_target_hint_one
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NewDesignKind(kind: NewItemKind, onKind: (NewItemKind) -> Unit) {
    val kinds = NewItemKind.entries
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Keep the compact picker when the three labels fit without splitting words.
        if (maxWidth < 240.dp * LocalDensity.current.fontScale) {
            Column(Modifier.selectableGroup()) {
                for (choice in kinds) {
                    Box(Modifier.demoTarget(DemoTarget.DIALOG_KIND, choice.ordinal)) {
                        ChoiceRow(stringResource(choice.label), choice == kind) { onKind(choice) }
                    }
                }
            }
        } else NoRipple {
            GlyphSegmentedRow(selected = kind.ordinal, count = kinds.size, modifier = Modifier.fillMaxWidth(), onCard = true) {
                for (choice in kinds) {
                    val selected = choice == kind
                    SegmentedButton(
                        selected = selected,
                        onClick = { onKind(choice) },
                        modifier = Modifier.demoTarget(DemoTarget.DIALOG_KIND, choice.ordinal),
                        shape = glyphSegmentedShape(index = choice.ordinal, count = kinds.size),
                        colors = glyphSegmentedColors(selected = selected, onCard = true),
                        icon = glyphSegmentedIcon(selected),
                    ) { Text(stringResource(choice.label)) }
                }
            }
        }
    }
}

@Composable
private fun DesignNameField(
    name: String,
    onName: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxLength: Int = DesignCodec.MAX_NAME_LENGTH,
    nameError: String? = null,
) {
    OutlinedTextField(
        value = name,
        onValueChange = { onName(it.replace('\n', ' ').take(maxLength)) },
        modifier = if (nameError == null) modifier else modifier.semantics { error(nameError) },
        label = { Text(stringResource(R.string.create_name_label)) },
        isError = nameError != null,
        supportingText = if (nameError == null) null else {
            { Text(nameError, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        },
        singleLine = true,
    )
}

@Composable
private fun RenameLibraryDialog(item: LibraryItem, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var typed by remember(item.feedId) { mutableStateOf(item.name) }
    val renamed = renamedName(item.name, typed)
    GlyphAlertDialog(
        modifier = Modifier.padding(vertical = DIALOG_VERTICAL_MARGIN),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (item is LibraryItem.Interactive) R.string.library_rename_toy else R.string.create_rename_title)) },
        text = {
            DesignNameField(
                name = typed,
                onName = { typed = it },
                modifier = Modifier.fillMaxWidth(),
                maxLength = if (item is LibraryItem.Interactive) ToyStore.MAX_NAME else DesignCodec.MAX_NAME_LENGTH,
            )
        },
        confirmButton = {
            TextButton(enabled = renamed != null, onClick = { renamed?.let(onRename) }) {
                Text(stringResource(R.string.create_rename_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.create_cancel)) }
        },
    )
}

internal fun renamedName(current: String, typed: String): String? {
    val cleaned = typed.replace('\n', ' ').take(DesignCodec.MAX_NAME_LENGTH).trim()
    if (cleaned.isEmpty()) return null
    if (cleaned == current) return null
    return cleaned
}

@Composable
private fun targetLabel(option: Set<PokemonCodename>): String =
    option.singleOrNull()?.let { stringResource(it.displayNameRes()) }
        ?: stringResource(R.string.create_target_both)

@Composable
private fun DeleteLibraryDialog(item: LibraryItem, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val isToy = item is LibraryItem.Interactive
    val unnamed = stringResource(if (isToy) R.string.toy_builder_default_name else R.string.pref_custom_unnamed)
    GlyphAlertDialog(
        modifier = Modifier.padding(vertical = DIALOG_VERTICAL_MARGIN),
        onDismissRequest = onDismiss,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.create_delete_title, item.name.ifBlank { unnamed }),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(if (isToy) R.string.library_delete_toy_body else R.string.create_delete_body))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.create_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.create_cancel)) } },
    )
}

@Composable
private fun ImportFailedDialog(reason: String, onDismiss: () -> Unit) {
    GlyphAlertDialog(
        modifier = Modifier.padding(vertical = DIALOG_VERTICAL_MARGIN),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_import_failed_title)) },
        text = { Text(reason, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.create_import_dismiss)) }
        },
    )
}

internal fun generateDesignName(taken: Set<String>): String {
    repeat(8) {
        val candidate = "${NAME_ADJECTIVES.random()} ${NAME_NOUNS.random()}"
        if (candidate !in taken) return candidate
    }
    return "${NAME_ADJECTIVES.random()} ${NAME_NOUNS.random()}"
}

private val NAME_ADJECTIVES = listOf(
    "Slow", "Quiet", "Soft", "Bright", "Late", "Deep", "Pale", "Warm", "Still", "Sharp",
    "Faint", "Idle", "Lone", "Calm", "Bold", "Low", "Half", "Near", "First", "Last",
)

private val NAME_NOUNS = listOf(
    "Ember", "Comet", "Signal", "Drift", "Echo", "Beacon", "Cinder", "Pulse", "Halo", "Orbit",
    "Spark", "Lantern", "Tide", "Vapour", "Marker", "Lattice", "Current", "Flare", "Shutter", "Relay",
)
