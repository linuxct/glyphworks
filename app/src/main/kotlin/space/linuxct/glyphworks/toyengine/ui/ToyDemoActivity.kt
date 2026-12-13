package space.linuxct.glyphworks.toyengine.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.toyengine.ToyScene
import space.linuxct.glyphworks.ui.design.*
import space.linuxct.glyphworks.ui.requestPeakRefreshRateWhileVisible
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.ui.theme.recordBackdrop
import space.linuxct.glyphworks.ui.theme.rememberBackdrop

class ToyDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Core.init(this)
        Core.prefs.putBoolean(PrefKeys.TOY_TOUR_PROMPTED, true)
        requestPeakRefreshRateWhileVisible()
        enableEdgeToEdge()
        setContent { GlyphWorksTheme { ToyDemoTour(onClose = ::finish) } }
    }

    companion object {
        fun intent(context: Context) = Intent(context, ToyDemoActivity::class.java)
    }
}

@Composable
private fun ToyDemoTour(onClose: () -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val lessons = ToyLesson.entries
    val lesson = lessons[at]
    val targets = remember { DemoTargets() }
    val ghost = remember(lesson) { DemoGhost() }
    val backdrop = rememberBackdrop()
    val back = { if (lesson.ordinal > 0) at = lesson.ordinal - 1 }
    var points by remember(lesson) { mutableIntStateOf(if (lesson == ToyLesson.DRAW) 1 else shipOutline.size) }
    val holder = remember(lesson, points) { lessonEditor(lesson, points) }
    var drawing by remember(lesson) { mutableStateOf(false) }

    if (lesson == ToyLesson.FLY) {
        BackHandler(onBack = onClose)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.safeDrawingPadding().padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.toy_preview_title), style = MaterialTheme.typography.titleLarge)
                Box(Modifier.weight(1f).fillMaxWidth().recordBackdrop(backdrop), contentAlignment = Alignment.Center) {
                    ToyPreviewPanel(holder.state.toy, Modifier.widthIn(max = 440.dp))
                }
                DemoCaption(backdrop, lesson.caption, at, lessons.size, onBack = back, onNext = onClose, onSkip = onClose)
            }
        }
        return
    }

    // Act out only the repetitive part. Each new corner appears in the actual editor
    // and in the caption's matrix, even when the drawer covers the corner preview.
    if (drawing) {
        LaunchedEffect(ghost) {
            val actor = DemoActor(ghost, targets, instant = false)
            snapshotFlow { targets.boundsOf(DemoTarget.TOY_POINT, 1) }.first { it != null && !it.isEmpty }
            while (points < shipOutline.size) {
                actor.beat(1000)
                actor.tap(DemoTarget.TOY_POINT, 1)
                actor.hide()
                points++
            }
            drawing = false
        }
    }

    val startDrawing = lesson == ToyLesson.DRAW && points == 1 && !drawing
    val caption = when {
        lesson != ToyLesson.DRAW -> lesson.caption
        drawing -> R.string.toy_demo_join
        startDrawing -> lesson.caption
        else -> R.string.toy_demo_close
    }
    val control = when (lesson.target) {
        DemoTarget.TOY_HOOK -> targets.boundsOf(DemoTarget.TOY_ADD, checkNotNull(lesson.index))
        DemoTarget.TOY_POINT -> if (startDrawing) targets.boundsOf(DemoTarget.TOY_POINT, 1) else null
        else -> lesson.target?.let { targets.boundsOf(it, lesson.index ?: 0) }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().recordBackdrop(backdrop).clearAndSetSemantics {}) {
            CompositionLocalProvider(LocalDemoTargets provides targets) {
                ToyEditorScreen(holder, stringResource(R.string.toy_demo_name), onClose = {}, onShow = {}, toyId = "")
            }
        }
        Box(Modifier.fillMaxSize().swallowTouches())
        DemoOverlay(
            backdrop = backdrop,
            caption = caption,
            target = lesson.target,
            targetIndex = lesson.index,
            at = at,
            count = lessons.size,
            targets = targets,
            ghost = ghost,
            onBack = back,
            onNext = {
                if (startDrawing) {
                    points = 2
                    drawing = true
                } else at = lesson.ordinal + 1
            },
            onSkip = onClose,
            tap = if (control != null && lesson.tapLabel != null) DemoTap(control, stringResource(lesson.tapLabel)) else null,
            illustration = if (lesson == ToyLesson.DRAW) {
                {
                    ShipPreview(points) {
                        points = 1
                        drawing = true
                    }
                }
            } else null,
        )
    }
}

@Composable
private fun ShipPreview(points: Int, onReplay: () -> Unit) {
    val cells = remember(points) {
        ToyScene().apply { poly(*shipOutline.take(points).toTypedArray()) }.render()
    }
    val replay = if (points == shipOutline.size) {
        val label = stringResource(R.string.toy_demo_replay)
        Modifier.semantics { contentDescription = label }.clickable(onClick = onReplay)
    } else Modifier
    MatrixDisc(cells, Modifier.size(88.dp).then(replay))
}

/** Keep the real action drawer in the spotlight's window and follow the newest point. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToyDemoDrawer(holder: EditorHolder) {
    val scroll = rememberScrollState()
    if (holder.selection is Selection.Edit) {
        LaunchedEffect(scroll) {
            snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) }
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
        Surface(
            Modifier.fillMaxWidth().fillMaxHeight(.82f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BottomSheetDefaults.DragHandle()
                ToyDrawer(holder, Modifier.fillMaxSize(), scroll)
            }
        }
    }
}
