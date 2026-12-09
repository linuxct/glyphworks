package space.linuxct.glyphworks.toyengine.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.toyengine.*
import space.linuxct.glyphworks.ui.design.MATRIX_DISC_COLOR
import space.linuxct.glyphworks.ui.design.drawMatrix

/** The real Android monotonic clock behind the engine's injectable one. */
val AndroidToyClock = ToyClock { SystemClock.elapsedRealtime() }

/** A running toy on its own game-loop thread. Close it to end the thread. */
class ToySession(toy: Toy) {
    private val runtime: ToyRuntime? = runCatching { ToyRuntime(toy, AndroidToyClock, sensors = DemoSensors(AndroidToyClock)) }.getOrNull()
    private val loop: ToyGameLoop? = runtime?.let { ToyGameLoop(it, AndroidToyClock, "toy-preview") }
    var frame by mutableStateOf(ToyGameLoop.Frame(IntArray(CELLS), false, emptyList()))
        private set

    init {
        loop?.onFrame = { frame = it }
        loop?.start()
    }

    fun press() { loop?.press() }
    fun close() { loop?.close() }
}

/** Percent cells to the panel's 12-bit scale that [drawMatrix] expects. */
fun panelCells(percent: IntArray): IntArray = IntArray(percent.size) { percent[it] * MAX_BRIGHTNESS / 100 }

@Composable
fun MatrixDisc(cells: IntArray, modifier: Modifier = Modifier) {
    val panel = remember(cells) { panelCells(cells) }
    Canvas(modifier.aspectRatio(1f)) {
        val radius = minOf(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(MATRIX_DISC_COLOR, radius, center)
        drawMatrix(center, radius, GRID, panel)
    }
}

/**
 * The toy running live on a circular 13x13 disc, with a button standing in for the Essential Key.
 * It restarts a moment after the last edit so typing never thrashes it.
 */
@Composable
fun ToyPreviewPanel(toy: Toy, modifier: Modifier = Modifier, interactive: Boolean = true) {
    var settled by remember { mutableStateOf(toy) }
    var restarts by remember { mutableStateOf(0) }
    LaunchedEffect(toy) { delay(300); settled = toy }
    var session by remember { mutableStateOf<ToySession?>(null) }
    LifecycleResumeEffect(settled, restarts) {
        val running = ToySession(settled)
        session = running
        onPauseOrDispose {
            running.close()
            session = null
        }
    }
    val running = session ?: return
    val frame = running.frame

    Column(modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
            MatrixDisc(frame.cells, Modifier.fillMaxHeight().padding(4.dp))
        }
        if (frame.stopped) Text(stringResource(R.string.toy_preview_stopped), style = MaterialTheme.typography.labelMedium)
        frame.errors.firstOrNull()?.let {
            Text(stringResource(R.string.toy_preview_errors) + ": " + it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (interactive) Button(onClick = { running.press() }) { Text(stringResource(R.string.toy_preview_press)) }
            OutlinedButton(onClick = { restarts++ }) { Text(stringResource(R.string.toy_preview_restart)) }
        }
    }
}
