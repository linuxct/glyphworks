package space.linuxct.glyphworks.ui

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.FeedOrdering
import space.linuxct.glyphworks.core.FeedKind
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.screens.ToyScreen
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ui.rememberPreviewData
import space.linuxct.glyphworks.toyengine.ui.rememberPreviewSession
import space.linuxct.glyphworks.toyengine.ui.rememberPreviewSources
import space.linuxct.glyphworks.screens.ScreenRegistry
import space.linuxct.glyphworks.review.reviewPromptWhenIdle
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.lucent

private val INTERACTIVE_PREVIEWS = ScreenRegistry.create().filter { it.interactive }.map { it.id }.toSet()
private val LucentToySectionGap = 24.dp
private val LucentDeckSectionPadding = (LucentToySectionGap - LucentToyDeckTopInset).coerceAtLeast(0.dp)

@Composable
internal fun ToysTab(
    innerPadding: PaddingValues,
    listState: LazyListState,
    visible: Boolean,
    onDeckGesture: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lucent = MaterialTheme.lucent
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val descriptionStyle = MaterialTheme.typography.bodyMedium
    // Android's nonlinear font scaling and font metrics can exceed lineHeight * 2.
    // Measure two actual lines so large text neither truncates early nor moves the deck.
    val descriptionHeight = with(density) {
        textMeasurer.measure("Ag\nAg", style = descriptionStyle, maxLines = 2).size.height.toDp()
    }
    val titleStyle = MaterialTheme.typography.headlineSmall
    val titleHeight = with(density) { textMeasurer.measure("Ag", style = titleStyle).size.height.toDp() }
    val identityHeight = if (lucent) with(density) {
        textMeasurer.measure("Ag\nAg", style = titleStyle).size.height.toDp() +
            textMeasurer.measure("Ag", style = descriptionStyle).size.height.toDp() + 2.dp
    } else 0.dp
    val actionStyle = MaterialTheme.typography.labelLarge
    val playLabels = listOf(
        stringResource(R.string.toys_play),
        stringResource(R.string.toys_active),
        stringResource(R.string.toys_request_send),
    )
    // All primary labels occupy the same action slot.
    val playLabelWidth = with(density) {
        playLabels.maxOf { label ->
            textMeasurer.measure(label, style = actionStyle).size.width
        }.toDp()
    }
    // What exists to show: the built-in toys, then the toys and designs the person added to the feed.
    val feedEntries = rememberFeedEntries()
    val roster = remember(feedEntries) { ToyRoster.ids(feedEntries) }
    fun loadDeck(focus: String, retained: Collection<String>): ToyDeckState {
        // the same rule as the key's rotation, so the deck and the key always agree
        val order = FeedOrdering.arrange(
            saved = Core.prefs.getString(PrefKeys.SCREEN_ORDER, PrefKeys.SCREEN_ORDER_DEF).split(','),
            builtIn = SCREEN_DISPLAY_NAMES.keys.toList(),
            feed = feedEntries.map { it.id },
        )
        val disabled = order.filterNot { Core.prefs.getBoolean(PrefKeys.screenEnabled(it), true) }.toSet()
        return ToyDeckState(order, focus, disabled, retained)
    }
    val saver = remember {
        listSaver<ToyDeckState, String>(
            save = { listOf(it.selectedId) + it.retainedIds },
            restore = { loadDeck(it.first(), it.drop(1)) },
        )
    }
    // The card you are on, and the toys switched off during this visit that are still shown, so rebuilding
    // the deck (a toy was added to or removed from the feed) never moves you or hides a card under your finger.
    var savedFocus by rememberSaveable { mutableStateOf(Core.prefs.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)) }
    var savedRetained by remember { mutableStateOf<Collection<String>>(emptyList()) }
    val deck = rememberSaveable(roster, saver = saver) { loadDeck(savedFocus, savedRetained) }
    LaunchedEffect(deck.selectedId) { savedFocus = deck.selectedId }
    LaunchedEffect(deck.retainedIds) { savedRetained = deck.retainedIds }
    val requestSelected = deck.selectedId == ToyRequest.ID
    val disabledSelected = deck.selectedId == DisabledToys.ID
    DisposableEffect(deck) {
        // Create → Show on matrix can also re-enable the Custom toy.
        val ids = deck.order.associateBy(PrefKeys::screenEnabled)
        val listener: (String) -> Unit = { key ->
            ids[key]?.let { deck.setEnabled(it, Core.prefs.getBoolean(key, true)) }
        }
        Core.prefs.addChangeListener(listener)
        ids.keys.forEach(listener)
        onDispose { Core.prefs.removeChangeListener(listener); deck.stop(); onDeckGesture(false) }
    }
    LaunchedEffect(visible) { if (!visible) { deck.stop(); onDeckGesture(false) } }

    var dialogId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingOrder by rememberSaveable { mutableStateOf(false) }
    var explainingDisabled by rememberSaveable { mutableStateOf(false) }
    val access = rememberToyAccess()
    val modalOpen = dialogId != null || editingOrder || explainingDisabled || access.visible
    fun playSelected() {
        val id = deck.selectedId
        when {
            requestSelected -> openToyRequest(context)
            FeedIds.kindOf(id) == FeedKind.TOY -> access.request(FeedIds.rawId(id)) { selectToy(id) }
            else -> selectToy(id)
        }
    }
    var revision by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableStateOf(false) }
    var motion by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    LifecycleResumeEffect(visible) {
        resumed = true
        if (visible) revision++
        motion = ValueAnimator.areAnimatorsEnabled()
        onPauseOrDispose { resumed = false; deck.stop(); onDeckGesture(false) }
    }
    val canExplain = visible && resumed && !modalOpen && deck.disabledOrder.isNotEmpty()
    LaunchedEffect(canExplain) {
        if (canExplain && !Core.prefs.getBoolean(PrefKeys.DISABLED_TOYS_EXPLAINED, false)) {
            explainingDisabled = true
            Core.prefs.putBoolean(PrefKeys.DISABLED_TOYS_EXPLAINED, true)
        }
    }
    var design by remember { mutableStateOf<Design?>(null) }
    LaunchedEffect(revision) {
        design = withContext(Dispatchers.IO) { Core.ports.design.selected() }
    }
    val panelSize = Core.glyphLink.size
    val requestFrame = remember(panelSize) { mutableStateOf(ToyRequest.previewFrame(panelSize)) }
    val disabledFrame = remember(panelSize) { mutableStateOf(DisabledToys.previewFrame(panelSize)) }
    val player = rememberToyPlayer(
        deck.selectedId, panelSize, revision, design,
        visible && resumed && !modalOpen && !requestSelected && !disabledSelected, motion,
    )
    var thumbnails by remember { mutableStateOf<Map<String, IntArray>>(emptyMap()) }
    LaunchedEffect(panelSize, revision, design, roster) {
        val cellularAvailable = context.canPreviewCellular()
        thumbnails = withContext(Dispatchers.Default) {
            roster.associateWith { id ->
                ToyPreview.thumbnail(id, panelSize, Core.prefs, design, cellularAvailable, Core::createFeedScreen)
            } + mapOf(ToyRequest.ID to requestFrame.value, DisabledToys.ID to disabledFrame.value)
        }
    }
    val currentToy by rememberPref(PrefKeys.CURRENT_SCREEN) {
        it.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)
    }
    val enabled = deck.isEnabled(deck.selectedId)
    fun persistOrder(order: List<String>) {
        Core.prefs.putString(PrefKeys.SCREEN_ORDER, order.joinToString(","))
    }
    fun toggle(id: String, checked: Boolean) {
        if (!ToyRoster.isKnown(id, feedEntries)) return
        if (!checked && deck.order.none { it != id && Core.prefs.getBoolean(PrefKeys.screenEnabled(it), true) }) {
            Toast.makeText(context, R.string.toys_keep_one, Toast.LENGTH_SHORT).show()
            return
        }
        if (checked && FeedIds.kindOf(id) == FeedKind.TOY) {
            access.request(FeedIds.rawId(id)) { Core.prefs.putBoolean(PrefKeys.screenEnabled(id), true) }
        } else Core.prefs.putBoolean(PrefKeys.screenEnabled(id), checked)
    }
    fun secondaryAction(id: String) {
        if (FeedIds.isFeed(id)) Core.setInFeed(id, false) else dialogId = id
    }
    val reviewIdle = Modifier.reviewPromptWhenIdle(
        available = visible && resumed && !modalOpen && !listState.isScrollInProgress,
        activityKey = deck.position,
    )
    BoxWithConstraints(Modifier.fillMaxSize().then(reviewIdle)) {
        val available = maxHeight - innerPadding.calculateTopPadding() - innerPadding.calculateBottomPadding()
        val stageHeight = if (lucent) {
            // Give the fan and its controls room first. Compact windows can scroll without
            // cutting down the artwork or shrinking text beyond these normal-size bounds.
            // Reserve the actions and section spacing, including the gap above the fan.
            val controlsBudget = 76.dp + LucentToySectionGap + LucentDeckSectionPadding
            val stageBudget = available - LucentToyDeckHeight - identityHeight - controlsBudget
            minOf(available * 0.43f, stageBudget).coerceIn(168.dp, 310.dp)
        } else (available * 0.43f).coerceIn(190.dp, 310.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 4.dp,
                bottom = innerPadding.calculateBottomPadding() + 16.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item("stage") {
                ToyStage(
                    when {
                        requestSelected -> requestFrame
                        disabledSelected -> disabledFrame
                        else -> player.frame
                    }, panelSize,
                    Modifier.fillMaxWidth().height(stageHeight),
                    onInteract = if (ToyRoster.isInteractive(deck.selectedId)) ({ player.interact() }) else null,
                )
            }
            if (lucent) {
                item("lucent-controls") {
                    LucentToyControls(
                        id = deck.selectedId,
                        active = currentToy == deck.selectedId && enabled,
                        inRotation = enabled,
                        playLabelWidth = playLabelWidth,
                        onPlay = { playSelected() },
                        onSecondary = ::secondaryAction,
                        onToggle = { toggle(deck.selectedId, it) },
                    )
                }
            }
            if (!lucent) item("caption") {
                Column(
                    Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 16.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(titleHeight), contentAlignment = Alignment.Center) {
                        Text(
                            deckTitle(deck.selectedId, feedEntries),
                            style = titleStyle,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    Box(
                        Modifier.fillMaxWidth().padding(top = 6.dp).height(descriptionHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(toyDescription(deck.selectedId)),
                            style = descriptionStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (!lucent) item("actions") {
                ToyActions(
                    hasSecondary = hasToyAction(deck.selectedId),
                    settingsOnly = disabledSelected,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                ) {
                    if (!disabledSelected) TextButton(
                        onClick = { playSelected() },
                        enabled = requestSelected || enabled,
                    ) {
                        Icon(
                            when {
                                requestSelected -> Icons.Outlined.Email
                                currentToy == deck.selectedId && enabled -> Icons.Outlined.Check
                                else -> Icons.Outlined.PlayArrow
                            },
                            null, Modifier.size(18.dp),
                        )
                        Text(stringResource(
                            when {
                                requestSelected -> R.string.toys_request_send
                                currentToy == deck.selectedId && enabled -> R.string.toys_active
                                else -> R.string.toys_play
                            },
                        ), Modifier.padding(start = 8.dp).widthIn(min = playLabelWidth), textAlign = TextAlign.Center)
                    }
                    ToySecondaryAction(deck.selectedId, ::secondaryAction)
                }
            }
            item("deck") {
                ToyDeck(
                    deck, panelSize, thumbnails, ::toggle, { editingOrder = true }, onDeckGesture,
                    modifier = if (lucent) Modifier.padding(top = LucentDeckSectionPadding) else Modifier,
                )
            }
            if (!lucent && !disabledSelected) item("hint") {
                Text(
                    stringResource(when {
                        requestSelected -> R.string.toys_request_hint
                        else -> R.string.toys_deck_hint
                    }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
    dialogId?.let { id ->
        if (id == DisabledToys.ID) {
            if (deck.disabledOrder.isEmpty()) {
                LaunchedEffect(Unit) { dialogId = null }
            } else if (!access.visible) {
                DisabledToysDialog(deck.disabledOrder, feedEntries, panelSize, thumbnails,
                    onEnable = { toggle(it, true) }, onRemove = { Core.setInFeed(it, false) }, onDismiss = { dialogId = null })
            }
        } else ScreenSettingsDialog(id) { dialogId = null; revision++ }
    }
    if (editingOrder) {
        ToyOrderDialog(deck.visibleOrder, panelSize, thumbnails, onDismiss = { editingOrder = false }) { order ->
            if (deck.applyOrder(order)) persistOrder(deck.order)
        }
    }
    if (explainingDisabled) DisabledToysExplanation { explainingDisabled = false }
}

@Composable
private fun LucentToyControls(
    id: String,
    active: Boolean,
    inRotation: Boolean,
    playLabelWidth: Dp,
    onPlay: () -> Unit,
    onSecondary: (String) -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val request = id == ToyRequest.ID
    val regular = !request && id != DisabledToys.ID
    val hasSecondary = hasToyAction(id)
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val feedNow = rememberFeedEntries()
    val identities = remember(resources, configuration, feedNow) {
        (ToyRoster.ids(feedNow) + ToyRequest.ID + DisabledToys.ID).map { toy ->
            Triple(deckTitle(resources, toy, feedNow), resources.getString(toyDescription(toy)),
                hasToyAction(toy))
        }
    }
    val textMeasurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.headlineSmall
    val descriptionStyle = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val measureIdentityHeight = remember(identities, textMeasurer, titleStyle, descriptionStyle, density) {
        // Cache the tallest identity at the measured width. Changing focus must not
        // remeasure the roster or move the fan under the finger.
        var lastWidth = -1
        var lastNarrowWidth = -1
        var height = 0
        val measure: (Int, Int) -> Int = { width, narrowWidth ->
            if (width != lastWidth || narrowWidth != lastNarrowWidth) {
                lastWidth = width
                lastNarrowWidth = narrowWidth
                height = identities.maxOf { (name, description, hasAction) ->
                    val limits = Constraints(maxWidth = if (hasAction) narrowWidth else width)
                    textMeasurer.measure(name, titleStyle, constraints = limits).size.height +
                        textMeasurer.measure(description, descriptionStyle, constraints = limits).size.height
                } + with(density) { 2.dp.roundToPx() }
            }
            height
        }
        measure
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(LucentToySectionGap),
    ) {
        // Reserve the same space for every toy, whether or not it has Settings.
        Layout(
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        deckTitle(id, feedNow),
                        style = titleStyle,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(toyDescription(id)),
                        style = descriptionStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ActionSlot(hasSecondary) { ToySecondaryAction(id, onSecondary) }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val width = constraints.maxWidth
            val settings = measurables[1].measure(loose)
            val gap = 8.dp.roundToPx()
            val beside = width - settings.width - gap >= width * 0.56f
            val narrowWidth = if (beside) width - settings.width - gap else width
            val identity = measurables[0].measure(loose.copy(maxWidth = if (hasSecondary) narrowWidth else width))
            val identityHeight = maxOf(measureIdentityHeight(width, narrowWidth), identity.height)
            val height = if (beside) maxOf(identityHeight, settings.height) else identityHeight + settings.height
            layout(width, height) {
                identity.placeRelative(0, 0)
                if (hasSecondary) settings.placeRelative(width - settings.width, if (beside) 0 else identityHeight)
            }
        }
        val playWidth = playLabelWidth + 74.dp
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                ActionSlot(active && regular) {
                    Row(
                        Modifier.widthIn(min = playWidth).heightIn(min = 48.dp).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.toys_active), style = MaterialTheme.typography.labelLarge)
                    }
                }
                ActionSlot(!active && regular) {
                    val colors = MaterialTheme.colorScheme
                    FilledTonalButton(
                        onClick = onPlay, enabled = !active && regular && inRotation,
                        modifier = Modifier.widthIn(min = playWidth),
                        colors = if (colors.background.luminance() > 0.5f) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary,
                            )
                        } else ButtonDefaults.filledTonalButtonColors(),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.toys_play), Modifier.padding(start = 8.dp))
                    }
                }
                ActionSlot(request) {
                    FilledTonalButton(onClick = onPlay, enabled = request, modifier = Modifier.widthIn(min = playWidth)) {
                        Icon(Icons.Outlined.Email, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.toys_request_send), Modifier.padding(start = 8.dp))
                    }
                }
                ActionSlot(regular) {
                    val label = stringResource(R.string.toys_rotation_active)
                    val interaction = if (!regular) Modifier else Modifier.toggleable(
                        value = inRotation,
                        role = Role.Switch,
                        interactionSource = null,
                        indication = null,
                        onValueChange = onToggle,
                    ).semantics { contentDescription = label }
                    Row(
                        modifier = interaction,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, Modifier.weight(1f, fill = false).clearAndSetSemantics {},
                            style = MaterialTheme.typography.labelLarge)
                        GlyphSwitch(checked = inRotation, onCheckedChange = null)
                    }
                }
            },
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val activeMark = measurables[0].measure(loose)
            val play = measurables[1].measure(loose)
            val send = measurables[2].measure(loose)
            val rotation = measurables[3].measure(loose)
            val primary = when {
                request -> send
                active -> activeMark
                else -> play
            }
            val primaryWidth = maxOf(activeMark.width, play.width, send.width)
            val primaryHeight = maxOf(48.dp.roundToPx(), activeMark.height, play.height, send.height)
            val width = constraints.maxWidth
            val gap = 24.dp.roundToPx()
            val groupWidth = primaryWidth + gap + rotation.width
            val beside = groupWidth <= width
            val rowGap = 2.dp.roundToPx()
            val height = if (beside) maxOf(primaryHeight, rotation.height) else primaryHeight + rowGap + rotation.height
            layout(width, height) {
                val primaryX = if (beside && regular) (width - groupWidth + primaryWidth - primary.width) / 2
                else (width - primary.width) / 2
                val primaryY = ((if (beside) height else primaryHeight) - primary.height) / 2
                if (regular || request) primary.placeRelative(primaryX, primaryY)
                if (regular) {
                    val x = if (beside) (width - groupWidth) / 2 + primaryWidth + gap else (width - rotation.width) / 2
                    val y = if (beside) (height - rotation.height) / 2 else primaryHeight + rowGap
                    rotation.placeRelative(x, y)
                }
            }
        }
    }
}

/** Inactive actions still determine the row size, but are neither placed nor exposed. */
@Composable
private fun ActionSlot(visible: Boolean, content: @Composable () -> Unit) {
    Box(if (visible) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() }) { content() }
}

private fun openToyRequest(context: Context) {
    val intent = Intent(Intent.ACTION_SENDTO, ToyRequest.mailtoUri.toUri()).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(ToyRequest.EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, ToyRequest.SUBJECT)
        putExtra(Intent.EXTRA_TEXT, ToyRequest.BODY)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.toys_request_no_email, Toast.LENGTH_SHORT).show()
    }
}

private fun hasToyAction(id: String) = FeedIds.isFeed(id) || id == DisabledToys.ID || id in CONFIGURABLE

@Composable
private fun ToySecondaryAction(id: String, onClick: (String) -> Unit) {
    val remove = FeedIds.isFeed(id)
    TextButton(onClick = { onClick(id) }, enabled = hasToyAction(id)) {
        Icon(if (remove) Icons.Outlined.RemoveCircleOutline else Icons.Outlined.Settings, null, Modifier.size(18.dp))
        Text(stringResource(if (remove) R.string.toys_remove_action else R.string.toys_settings), Modifier.padding(start = 6.dp))
    }
}

/** Measure both actions even when the secondary one is absent. Unplaced actions have no hit target or semantics. */
@Composable
private fun ToyActions(hasSecondary: Boolean, settingsOnly: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        if (settingsOnly) {
            val settings = measurables.single().measure(loose)
            return@Layout layout(constraints.maxWidth, settings.height) {
                settings.placeRelative((constraints.maxWidth - settings.width) / 2, 0)
            }
        }
        val play = measurables[0].measure(loose)
        val settings = measurables[1].measure(loose)
        val gap = 10.dp.roundToPx()
        val rowWidth = play.width + gap + settings.width
        val horizontal = rowWidth <= constraints.maxWidth
        val height = if (horizontal) maxOf(play.height, settings.height)
            else play.height + 6.dp.roundToPx() + settings.height
        layout(constraints.maxWidth, height) {
            if (horizontal && hasSecondary) {
                val left = (constraints.maxWidth - rowWidth) / 2
                play.placeRelative(left, (height - play.height) / 2)
                settings.placeRelative(left + play.width + gap, (height - settings.height) / 2)
            } else {
                play.placeRelative((constraints.maxWidth - play.width) / 2, if (horizontal) (height - play.height) / 2 else 0)
                if (hasSecondary) settings.placeRelative((constraints.maxWidth - settings.width) / 2, play.height + 6.dp.roundToPx())
            }
        }
    }
}

@Stable
private class ToyPlayerState(size: Int) {
    val frame = mutableStateOf(IntArray(size * size))
    var engine: ToyPreview? = null
    fun interact() {
        engine?.let { it.interact(); frame.value = it.frame }
    }
}

@Composable
private fun rememberToyPlayer(
    id: String,
    size: Int,
    revision: Int,
    design: Design?,
    running: Boolean,
    motion: Boolean,
): ToyPlayerState {
    val context = LocalContext.current
    // Only the foreground stage subscribes. Cards and off-screen thumbnails stay offline.
    val custom = running && FeedIds.kindOf(id) == FeedKind.TOY
    var selected by remember(id, revision, custom) { mutableStateOf<Toy?>(null) }
    if (custom) LaunchedEffect(id, revision) {
        selected = withContext(Dispatchers.IO) { Core.toyStore.load(FeedIds.rawId(id))?.toy }
    }
    val toy = selected
    val sources = if (toy != null) rememberPreviewSources(FeedIds.rawId(id), toy) else null
    val data = rememberPreviewData(rememberPreviewSession(sources))
    val state = remember(size, id, sources) { ToyPlayerState(size) }
    LaunchedEffect(id, size, revision, design, running, motion, toy, data) {
        if (!running || (custom && toy == null)) return@LaunchedEffect
        val engine = ToyPreview(size, Core.prefs, design, cellularAvailable = id == "cellular" && context.canPreviewCellular()) { feed ->
            if (toy != null) ToyScreen(feed, data) { toy } else Core.createFeedScreen(feed)
        }
        state.engine = engine
        try {
            engine.select(id)
            engine.advance(700)
            state.frame.value = engine.frame
            if (motion) {
                var previous = System.nanoTime()
                while (isActive) {
                    delay(50)
                    val now = System.nanoTime()
                    engine.advance(((now - previous) / 1_000_000).coerceIn(1, 150))
                    previous = now
                    val frame = engine.frame
                    if (!state.frame.value.contentEquals(frame)) state.frame.value = frame
                }
            } else {
                // Keep tap interaction available without advancing an automatic animation.
                kotlinx.coroutines.awaitCancellation()
            }
        } finally {
            state.engine = null
            engine.close()
        }
    }
    return state
}

internal fun toyCardTitle(id: String): Int = when (id) {
    ToyRequest.ID -> R.string.toys_request_title
    DisabledToys.ID -> R.string.toys_disabled_title
    else -> SCREEN_DISPLAY_NAMES.getValue(id)
}

private fun toyDescription(id: String): Int = when (id) {
    ToyRequest.ID -> R.string.toys_request_description
    DisabledToys.ID -> R.string.toys_disabled_description
    "ambient" -> R.string.toys_desc_ambient
    "clock" -> R.string.toys_desc_clock
    "eyes" -> R.string.toys_desc_eyes
    "speed" -> R.string.toys_desc_speed
    "battery" -> R.string.toys_desc_battery
    "notifications" -> R.string.toys_desc_notifications
    "playback" -> R.string.toys_desc_playback
    "weather" -> R.string.toys_desc_weather
    "solar" -> R.string.toys_desc_solar
    "moon" -> R.string.toys_desc_moon
    "dice" -> R.string.toys_desc_dice
    "coin" -> R.string.toys_desc_coin
    "dino" -> R.string.toys_desc_dino
    "bottle" -> R.string.toys_desc_bottle
    "counter" -> R.string.toys_desc_counter
    "breathing" -> R.string.toys_desc_breathing
    "timer" -> R.string.toys_desc_timer
    "compass" -> R.string.toys_desc_compass
    "level" -> R.string.toys_desc_level
    "fluid" -> R.string.toys_desc_fluid
    "ai_app" -> R.string.toys_desc_ai_app
    "visualizer" -> R.string.toys_desc_visualizer
    "cellular" -> R.string.toys_desc_cellular
    "wifi" -> R.string.toys_desc_wifi
    "ringer" -> R.string.toys_desc_ringer
    "airplane" -> R.string.toys_desc_airplane
    "flashlight" -> R.string.toys_desc_flashlight
    "hotspot" -> R.string.toys_desc_hotspot
    else -> if (FeedIds.kindOf(id) == FeedKind.TOY) R.string.toys_desc_feed_toy else R.string.toys_desc_custom
}
