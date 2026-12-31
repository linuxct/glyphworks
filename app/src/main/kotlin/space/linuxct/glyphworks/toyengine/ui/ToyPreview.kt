package space.linuxct.glyphworks.toyengine.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.toyengine.CELLS
import space.linuxct.glyphworks.toyengine.DemoSensors
import space.linuxct.glyphworks.toyengine.DemoToyData
import space.linuxct.glyphworks.toyengine.GRID
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyClock
import space.linuxct.glyphworks.toyengine.ToyData
import space.linuxct.glyphworks.toyengine.ToyGameLoop
import space.linuxct.glyphworks.toyengine.ToyParseException
import space.linuxct.glyphworks.toyengine.ToyParser
import space.linuxct.glyphworks.toyengine.ToyRuntime
import space.linuxct.glyphworks.ui.design.FloatingPreviewChrome
import space.linuxct.glyphworks.ui.design.FloatingPreviewDisc
import space.linuxct.glyphworks.ui.design.MATRIX_DISC_COLOR
import space.linuxct.glyphworks.ui.design.drawMatrix
import space.linuxct.glyphworks.ui.design.floatingPreviewDiameter
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.GlyphDialogSurface
import java.util.concurrent.atomic.AtomicBoolean

/** The real Android monotonic clock behind the engine's injectable one. */
val AndroidToyClock = ToyClock { SystemClock.elapsedRealtime() }

private val BLANK_PREVIEW_CELLS = IntArray(CELLS)

/** A running toy on its own game-loop thread. Close it to end the thread. */
class ToySession(toy: Toy, data: ToyData = DemoToyData) {
    internal var androidKeys: List<String> = emptyList()
        private set
    private val loop: ToyGameLoop?
    private val closed = AtomicBoolean()
    var frame by mutableStateOf(ToyGameLoop.Frame(IntArray(CELLS), false, emptyList()))
        private set

    init {
        val runtime = try {
            val parser = ToyParser(toy.code)
            val program = parser.parseProgram()
            androidKeys = parser.requests.customKeys
            ToyRuntime(toy, AndroidToyClock, program, sensors = DemoSensors(AndroidToyClock), data = data)
        } catch (e: ToyParseException) {
            frame = ToyGameLoop.Frame(frame.cells, stopped = true, errors = listOf(e.message.orEmpty()))
            null
        }
        loop = runtime?.let { ToyGameLoop(it, AndroidToyClock, "toy-preview") }
        loop?.onFrame = { update ->
            if (!closed.get()) {
                frame = update
                if (update.stopped) close()
            }
        }
        loop?.start()
    }

    fun press() {
        if (!closed.get()) loop?.press()
    }

    fun close() {
        if (closed.compareAndSet(false, true)) loop?.close()
    }
}

/** Percent cells to the panel's 12-bit scale that [drawMatrix] expects. */
fun panelCells(percent: IntArray): IntArray = IntArray(percent.size) { percent[it] * MAX_BRIGHTNESS / 100 }

@Composable
fun MatrixDisc(cells: IntArray, modifier: Modifier = Modifier) {
    val panel = remember(cells) { panelCells(cells) }
    PanelDisc(panel, modifier)
}

@Composable
private fun PanelDisc(panel: IntArray, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(1f)) {
        val radius = minOf(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(MATRIX_DISC_COLOR, radius, center)
        drawMatrix(center, radius, GRID, panel)
    }
}

/** Both preview surfaces run the same debounced, foreground-only toy session. */
@Composable
private fun LiveToyPreview(toy: Toy, data: ToyData = DemoToyData, content: @Composable (ToySession?, () -> Unit) -> Unit) {
    var settled by remember { mutableStateOf(toy) }
    var restarts by remember { mutableIntStateOf(0) }
    LaunchedEffect(toy) {
        if (toy != settled) {
            delay(300)
            settled = toy
        }
    }
    var session by remember { mutableStateOf<ToySession?>(null) }
    val current = settled == toy
    LifecycleResumeEffect(settled, restarts, data, current) {
        val running = if (current) ToySession(settled, data) else null
        session = running
        onPauseOrDispose {
            running?.close()
            session = null
        }
    }
    content(if (current) session else null) {
        settled = toy
        restarts++
    }
}

/** Mounting the corner starts the preview. Expanding it doesn't restart the toy. */
@Composable
internal fun ToyCornerPreview(toy: Toy, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val live = rememberPreviewSession()
    var snapshot by remember(toy.code, expanded, live) { mutableStateOf<PreviewSnapshot?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { snapshot = null }
    val approved = rememberPreviewData(live)
    val approvedKeys = live?.requests?.keys
    val data = remember(approved, snapshot) {
        val once = snapshot
        if (once == null) approved ?: DemoToyData
        else if (approved == null) once
        else object : ToyData by approved {
            override fun read(key: String) = if (key in approvedKeys.orEmpty()) approved.read(key) else once.read(key)
        }
    }
    LiveToyPreview(toy, data) { session, onRestart ->
        val frame = session?.frame
        val cells = frame?.cells
        val panel = remember(cells) { cells?.let(::panelCells) ?: BLANK_PREVIEW_CELLS }
        FloatingPreviewChrome(
            diameter = floatingPreviewDiameter(DpSize.Unspecified, expanded = false),
            label = stringResource(R.string.toy_preview_expand),
            onToggle = { expanded = true },
            modifier = modifier,
            discModifier = Modifier.testTag("toy-corner-preview"),
        ) {
            PanelDisc(panel)
        }
        if (expanded) {
            ToyPreviewDialog(panel, frame, session, onRestart, snapshot, approvedKeys,
                onRead = { snapshot = it }, onDismiss = { expanded = false })
        }
    }
}

@Composable
private fun ToyPreviewDialog(
    panel: IntArray,
    frame: ToyGameLoop.Frame?,
    session: ToySession?,
    onRestart: () -> Unit,
    snapshot: PreviewSnapshot?,
    approved: Set<String>?,
    onRead: (PreviewSnapshot) -> Unit,
    onDismiss: () -> Unit,
) {
    val keys = session?.androidKeys.orEmpty().filterNot { it in approved.orEmpty() }
    var reviewing by remember(keys) { mutableStateOf(false) }
    Dialog(
        onDismissRequest = { if (reviewing) reviewing = false else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        DialogBackdropBlur()
        GlyphDialogSurface(
            Modifier.padding(horizontal = 12.dp, vertical = 16.dp)
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .testTag("toy-preview-dialog"),
        ) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (reviewing) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        PreviewReadReview(keys, onCancel = { reviewing = false }) {
                            reviewing = false
                            onRead(it)
                        }
                    }
                    return@Column
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.toy_preview_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.toy_preview_close))
                    }
                }
                BoxWithConstraints(Modifier.weight(1f, fill = false).padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
                    val diameter = floatingPreviewDiameter(DpSize(maxWidth, maxHeight), expanded = true)
                    FloatingPreviewDisc(Modifier.size(diameter), expansion = 1f) { PanelDisc(panel) }
                }
                ToyPreviewFeedback(frame)
                if (approved != null && keys.isEmpty()) {
                    Text(stringResource(R.string.system_source_approved),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (keys.isNotEmpty()) {
                    val status = when {
                        snapshot == null && approved != null -> R.string.system_source_some_pending
                        snapshot == null -> R.string.system_source_using_fallback
                        snapshot.count == 0 -> R.string.system_source_no_sample
                        snapshot.count < keys.size -> R.string.system_source_partial
                        else -> R.string.system_source_using_sample
                    }
                    Text(stringResource(status), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { reviewing = true }, modifier = Modifier.testTag("preview-phone-values")) {
                        Text(stringResource(R.string.system_source_review))
                    }
                }
                ToyPreviewControls(session, frame, onRestart)
            }
        }
    }
}

/** In-place preview for the community detail card. */
@Composable
fun ToyPreviewPanel(toy: Toy, modifier: Modifier = Modifier, interactive: Boolean = true) {
    LiveToyPreview(toy) { session, onRestart ->
        val running = session ?: return@LiveToyPreview
        val frame = running.frame
        Column(
            modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
                MatrixDisc(frame.cells, Modifier.fillMaxHeight().padding(4.dp))
            }
            ToyPreviewFeedback(frame)
            ToyPreviewControls(running, frame, onRestart, interactive)
        }
    }
}

@Composable
private fun ToyPreviewFeedback(frame: ToyGameLoop.Frame?) {
    if (frame == null) return
    if (frame.stopped) {
        Text(
            stringResource(R.string.toy_preview_stopped),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelMedium,
        )
    }
    frame.errors.firstOrNull()?.let { error ->
        Text(
            stringResource(R.string.toy_preview_errors, error),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToyPreviewControls(
    session: ToySession?,
    frame: ToyGameLoop.Frame?,
    onRestart: () -> Unit,
    interactive: Boolean = true,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        if (interactive) {
            Button(onClick = { session?.press() }, enabled = frame?.stopped == false) {
                Text(stringResource(R.string.toy_preview_press))
            }
        }
        OutlinedButton(onClick = onRestart) { Text(stringResource(R.string.toy_preview_restart)) }
    }
}
