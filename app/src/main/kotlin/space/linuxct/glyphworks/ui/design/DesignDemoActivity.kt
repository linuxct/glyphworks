package space.linuxct.glyphworks.ui.design

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import space.linuxct.glyphworks.ui.theme.BackdropHost
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.GlyphDialogSurface
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import space.linuxct.glyphworks.ui.theme.Backdrop
import space.linuxct.glyphworks.ui.theme.inlineBackdrop
import space.linuxct.glyphworks.ui.theme.recordBackdrop
import space.linuxct.glyphworks.ui.theme.rememberBackdrop
import space.linuxct.glyphworks.ui.theme.glyphCorner
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ui.CREATE_TAB_INDEX
import space.linuxct.glyphworks.ui.CreateEmptyState
import space.linuxct.glyphworks.ui.DIALOG_VERTICAL_MARGIN
import space.linuxct.glyphworks.ui.FloatingNavBar
import space.linuxct.glyphworks.ui.NewDesignFields
import space.linuxct.glyphworks.ui.dialogCardWidth
import space.linuxct.glyphworks.ui.homeCodename
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class DesignDemoActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        setContent {
            GlyphWorksTheme {
                DesignDemoTour(onClose = ::finish)
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, DesignDemoActivity::class.java)
    }
}

@Composable
private fun DesignDemoTour(onClose: () -> Unit) {
    val home = remember { homeCodename() }
    val sandbox = remember(home) { DemoSandbox(home) }
    val targets = remember { DemoTargets() }
    val ghost = remember { DemoGhost() }

    var index by rememberSaveable { mutableIntStateOf(0) }
    val at = index.coerceIn(DEMO_STEPS.indices)
    val step = DEMO_STEPS[at]

    LaunchedEffect(at, sandbox) {
        if (sandbox.applied != at) {
            sandbox.reset()
            val replay = DemoActor(ghost, targets, instant = true)
            for (earlier in 0 until at) DEMO_STEPS[earlier].act(replay, sandbox)
            sandbox.applied = at
        }
        ghost.hide()
        step.target?.let { target ->
            withTimeoutOrNull(TARGET_TIMEOUT_MS) {
                snapshotFlow { targets.unionOf(target) }.filterNotNull().first()
            }
        }
        step.act(DemoActor(ghost, targets, instant = false), sandbox)
        sandbox.applied = at + 1
        ghost.hide()
    }

    val captionSource = rememberBackdrop()
    Box(Modifier.fillMaxSize()) {
        // The sandbox demonstrates controls; only the tutorial itself is interactive.
        Box(Modifier.fillMaxSize().recordBackdrop(captionSource).clearAndSetSemantics {}) {
            CompositionLocalProvider(LocalDemoTargets provides targets) {
                DemoStageContent(step.stage, sandbox)
            }
        }
        Box(Modifier.fillMaxSize().swallowTouches())
        DemoOverlay(
            backdrop = captionSource,
            caption = step.caption,
            target = step.target,
            targetIndex = step.targetIndex,
            at = at,
            count = DEMO_STEPS.size,
            targets = targets,
            ghost = ghost,
            onBack = { if (at > 0) index = at - 1 },
            onNext = { if (at < DEMO_STEPS.lastIndex) index = at + 1 else onClose() },
            onSkip = onClose,
        )
    }
}

private const val TARGET_TIMEOUT_MS = 800L

@Composable
private fun DemoStageContent(stage: DemoStage, sandbox: DemoSandbox) {
    BackdropHost { backdrop ->
        DemoStagePage(stage, sandbox, backdrop)
        DemoSheet(visible = stage == DemoStage.DIALOG) { DemoNewDesignSheet(sandbox) }
        DemoSheet(visible = stage == DemoStage.SETTINGS) {
            DesignSettingsCard(sandbox.state, onChanged = {}, onClose = {})
        }
    }
}

@Composable
private fun DemoStagePage(stage: DemoStage, sandbox: DemoSandbox, modifier: Modifier) {
    Crossfade(
        modifier = modifier,
        targetState = stage == DemoStage.EDITOR || stage == DemoStage.SETTINGS,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "demoStage",
    ) { editor ->
        if (editor) {
            EditorScaffold(
                state = sandbox.state,
                store = Core.designStore,
                onClose = {},
                demo = true,
            )
        } else {
            DemoCreateStage()
        }
    }
}

@Composable
private fun DemoSheet(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), initialScale = SHEET_ENTER_SCALE),
        exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            scaleOut(MaterialTheme.motionScheme.defaultSpatialSpec(), targetScale = SHEET_ENTER_SCALE),
        label = "demoSheet",
    ) {
        DialogBackdropBlur()
        Box(
            Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = DIALOG_VERTICAL_MARGIN),
            contentAlignment = Alignment.Center,
        ) {
            PageBackdrop(Modifier) { content() }
        }
    }
}

private const val SHEET_ENTER_SCALE = 0.85f

@Composable
private fun DemoCreateStage() {
    // Keep the Surface. It publishes LocalContentColor; on a bare Box the title falls back to
    // black and vanishes in dark mode.
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Text(
                    stringResource(R.string.create_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 8.dp),
                )
                CreateEmptyState(onStart = {}, onImport = {})
            }
            FloatingNavBar(
                selected = CREATE_TAB_INDEX,
                position = { CREATE_TAB_INDEX.toFloat() },
                fabVisible = true,
                onFabClick = {},
                onSelect = {},
                onPillHeight = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun DemoNewDesignSheet(sandbox: DemoSandbox) {
    GlyphDialogSurface(modifier = Modifier.width(dialogCardWidth())) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(
                stringResource(R.string.create_new),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(16.dp))
            Box(Modifier.weight(1f, fill = false)) {
                NewDesignFields(
                    name = sandbox.name,
                    onName = { sandbox.name = it },
                    kind = sandbox.kind,
                    onKind = { sandbox.kind = it },
                    target = sandbox.target,
                    onTarget = { sandbox.target = it },
                )
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {}) { Text(stringResource(R.string.create_cancel)) }
                TextButton(
                    onClick = {},
                    modifier = Modifier.demoTarget(DemoTarget.DIALOG_CREATE),
                ) {
                    Text(stringResource(R.string.create_create))
                }
            }
        }
    }
}

// Consuming on PointerEventPass.Initial is what makes this a swallow, not a fallback.
internal fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

private val SPOTLIGHT_PADDING = 10.dp

private val SPOTLIGHT_RADIUS = 20.dp

private val CAPTION_GAP = 16.dp

private val GHOST_RADIUS = 20.dp

/** A single permitted tap. Its bounds can be smaller than the highlighted group. */
internal class DemoTap(val bounds: Rect, val label: String)

@Composable
internal fun DemoOverlay(
    backdrop: Backdrop,
    caption: Int,
    target: DemoTarget?,
    targetIndex: Int?,
    at: Int,
    count: Int,
    targets: DemoTargets,
    ghost: DemoGhost,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    tap: DemoTap? = null,
    illustration: (@Composable () -> Unit)? = null,
) {
    // Composed after the editor's own BackHandler, so the dispatcher reaches this one first.
    BackHandler(onBack = onSkip)

    val density = LocalDensity.current
    val padPx = with(density) { SPOTLIGHT_PADDING.toPx() }
    val insets = WindowInsets.safeDrawing
    val topInset = insets.getTop(density)
    val bottomInset = insets.getBottom(density)

    val focus = target?.let {
        if (targetIndex != null) targets.boundsOf(it, targetIndex) else targets.unionOf(it)
    }

    val hole = remember { Animatable(Rect.Zero, Rect.VectorConverter) }
    val holeSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Rect>()
    val currentFocus by rememberUpdatedState(focus)
    LaunchedEffect(hole) {
        var placed = false
        snapshotFlow { currentFocus }.collectLatest { rect ->
            if (rect == null) {
                placed = false
                return@collectLatest
            }
            val padded = rect.inflate(padPx)
            if (placed) hole.animateTo(padded, holeSpec) else hole.snapTo(padded)
            placed = true
        }
    }

    val scrim = MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA)
    val ring = MaterialTheme.colorScheme.surface
    val radiusPx = with(density) { SPOTLIGHT_RADIUS.toPx() }
    val ringPx = with(density) { 2.dp.toPx() }
    val ghostPx = with(density) { GHOST_RADIUS.toPx() }

    // Two Canvases on purpose. BlendMode.Clear needs a full-window offscreen layer, so this
    // one must only redraw when the spotlight moves. The ghost gets a plain Canvas above it.
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        drawRect(scrim)
        if (focus != null) {
            val spot = hole.value.normalized()
            drawRoundRect(
                Color.Black,
                topLeft = spot.topLeft,
                size = spot.size,
                cornerRadius = CornerRadius(radiusPx),
                blendMode = BlendMode.Clear,
            )
            drawRoundRect(
                ring,
                topLeft = spot.topLeft,
                size = spot.size,
                cornerRadius = CornerRadius(radiusPx),
                style = Stroke(width = ringPx),
            )
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        ghost.position?.let { drawGhost(it, ghost.press, ghostPx) }
    }

    // Only the measured control advances a hands-on step. The scrim underneath
    // still blocks unrelated editor actions, and Next remains a keyboard alternative.
    if (tap != null && !tap.bounds.isEmpty) {
        val hit = tap.bounds.inflate(padPx)
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier.absoluteOffset { IntOffset(hit.left.roundToInt(), hit.top.roundToInt()) }
                .size(with(density) { hit.width.toDp() }, with(density) { hit.height.toDp() })
                .testTag("demo-target")
                .semantics { contentDescription = tap.label }
                .clip(shape)
                .clickable(role = Role.Button, onClick = onNext)
                .padding(6.dp)
                .border(1.5.dp, MaterialTheme.colorScheme.onSurface, shape),
        )
    }

    Box(Modifier.fillMaxSize()) {
        DemoCaption(
            backdrop = backdrop,
            caption = caption,
            at = at,
            count = count,
            illustration = illustration,
            onBack = onBack,
            onNext = onNext,
            onSkip = onSkip,
            modifier = Modifier.placedAround(focus, topInset, bottomInset),
        )
    }
}

private const val SCRIM_ALPHA = 0.72f

private fun Rect.normalized(): Rect = Rect(
    left = min(left, right),
    top = min(top, bottom),
    right = max(left, right),
    bottom = max(top, bottom),
)

private fun DrawScope.drawGhost(point: Offset, press: Float, radius: Float) {
    drawCircle(GHOST_FILL, radius = radius, center = point)
    drawCircle(
        GHOST_RING,
        radius = radius,
        center = point,
        style = Stroke(width = radius * GHOST_RING_WIDTH_FRACTION),
    )
    if (press > 0f) {
        val pressRadius = radius * GHOST_PRESS_RADIUS_FRACTION
        drawArc(
            GHOST_PRESS_ARC,
            startAngle = -90f,
            sweepAngle = 360f * press.coerceIn(0f, 1f),
            useCenter = false,
            topLeft = Offset(point.x - pressRadius, point.y - pressRadius),
            size = Size(pressRadius * 2f, pressRadius * 2f),
            style = Stroke(width = radius * GHOST_PRESS_WIDTH_FRACTION),
        )
    }
}

private val GHOST_FILL = Color.White.copy(alpha = 0.34f)
private val GHOST_RING = Color.Black.copy(alpha = 0.55f)
private val GHOST_PRESS_ARC = Color.White.copy(alpha = 0.9f)
private const val GHOST_RING_WIDTH_FRACTION = 0.12f
private const val GHOST_PRESS_RADIUS_FRACTION = 1.35f
private const val GHOST_PRESS_WIDTH_FRACTION = 0.16f

@Composable
internal fun DemoCaption(
    backdrop: Backdrop,
    caption: Int,
    at: Int,
    count: Int,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    illustration: (@Composable () -> Unit)? = null,
) {
    val last = at == count - 1
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        val shape = glyphCorner(24.dp, 32.dp)
        Surface(
            modifier = Modifier.widthIn(max = CAPTION_MAX_WIDTH).inlineBackdrop(shape, backdrop),
            shape = shape,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(
                    stringResource(R.string.demo_step_of, at + 1, count),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                key(caption) {
                    Row(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        illustration?.invoke()
                        Text(stringResource(caption), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (!last) TextButton(onClick = onSkip) { Text(stringResource(R.string.demo_skip)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onBack, enabled = at > 0) {
                        Text(stringResource(R.string.demo_back))
                    }
                    TextButton(onClick = onNext) {
                        Text(stringResource(if (last) R.string.demo_done else R.string.demo_next))
                    }
                }
            }
        }
    }
}

private val CAPTION_MAX_WIDTH = 420.dp

private fun Modifier.placedAround(spotlight: Rect?, topInset: Int, bottomInset: Int): Modifier =
    layout { measurable, constraints ->
        val available = constraints.maxHeight
        val safeHeight = (available - topInset - bottomInset).coerceAtLeast(0)
        val gap = CAPTION_GAP.roundToPx()
        val above = spotlight?.let { it.top.roundToInt() - topInset - gap } ?: safeHeight
        val below = spotlight?.let { available - it.bottom.roundToInt() - bottomInset - gap } ?: safeHeight
        // Prefer scrolling the caption to covering the highlighted control. A large canvas
        // can occupy most of the window, so keep at least half the safe area available.
        val limit = maxOf(above, below, safeHeight / 2).coerceAtMost(safeHeight)
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = limit))
        val y = when {
            spotlight == null -> topInset + (safeHeight - placeable.height) / 2
            below >= placeable.height || below > above -> spotlight.bottom.roundToInt() + gap
            else -> spotlight.top.roundToInt() - gap - placeable.height
        }
        val lowest = (available - bottomInset - placeable.height).coerceAtLeast(0)
        layout(placeable.width, available) {
            placeable.place(0, y.coerceIn(min(topInset, lowest), lowest))
        }
    }
