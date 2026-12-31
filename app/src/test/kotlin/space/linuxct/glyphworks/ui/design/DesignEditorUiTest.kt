package space.linuxct.glyphworks.ui.design

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.design.DesignKind
import space.linuxct.glyphworks.core.design.MarqueePlan
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.ui.CreateEmptyState
import space.linuxct.glyphworks.ui.NewDesignDialog
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import space.linuxct.glyphworks.ui.theme.recordBackdrop
import space.linuxct.glyphworks.ui.theme.rememberBackdrop
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w320dp-h568dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesignEditorUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val folder = TemporaryFolder()
    private val home = PokemonCodename.BELLSPROUT

    private fun host(
        scale: Float,
        dark: Boolean = false,
        content: @Composable () -> Unit,
        check: (ComponentActivity) -> Unit,
    ) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                        PageBackdrop(Modifier.fillMaxSize()) { content() }
                    }
                }
            }
            check(activity.get())
        } finally {
            activity.close()
        }
    }

    private fun capture(name: String, node: SemanticsNodeInteraction = compose.onRoot()) {
        val bitmap = node.captureToImage().asAndroidBitmap()
        val file = File("build/reports/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun smallScreenKeepsNameAndBothSizesAcrossTypeChanges() {
        var imported = false
        var created: Pair<DesignKind, Set<PokemonCodename>>? = null
        host(scale = 1.5f, content = {
            var open by remember { mutableStateOf(false) }
            CreateEmptyState(onStart = { open = true }, onImport = { imported = true })
            if (open) NewDesignDialog("Orbit", home, onDismiss = { open = false },
                onCreateToy = { error("Not creating a toy") },
                onCreate = { name, kind, sizes ->
                    assertEquals("Night train", name)
                    created = kind to sizes
                })
        }) { activity ->
            capture("library/empty-large")
            compose.onNodeWithText(activity.getString(R.string.create_import)).assertIsDisplayed().performClick()
            assertTrue(imported)
            compose.onNodeWithText(activity.getString(R.string.create_empty_action)).performClick()
            fun choose(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
            choose("Both sizes")
            choose("Toy")
            val field = compose.onNode(hasSetTextAction())
            field.performTextReplacement("x".repeat(ToyStore.MAX_NAME + 1))
            val create = compose.onNodeWithText("Create")
            create.assertIsNotEnabled()
            field.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            field.performTextReplacement("Night train")
            choose("Dynamic")
            capture("library/new-design-large", compose.onNode(isDialog()))
            create.assertIsDisplayed().assertIsEnabled().performClick()
            assertEquals(DesignKind.DYNAMIC to PokemonCodename.entries.toSet(), created)
        }
    }

    @Test fun longMarqueeCanBeShortenedOrSpedUpWithoutLosingArtwork() {
        val state = EditorState(demoDesign(home, "Night train"), home)
        state.beginStroke()
        state.paint(6, 6)
        state.endStroke()
        val before = state.copyOfSelectedCells()
        val phrase = "the quick brown fox jumps over the lazy dog and keeps on going"
        val tooLong = marqueePlanFor(state, phrase) as MarqueePlan.TooLong
        var generated = false
        host(scale = 1.5f, dark = true, content = {
            var open by remember { mutableStateOf(true) }
            if (open) MarqueeDialog(state, onDismiss = { open = false }, onGenerated = { generated = true })
        }) { activity ->
            val field = compose.onNode(hasSetTextAction())
            field.performTextReplacement(phrase)
            field.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
            val generate = compose.onNodeWithText(activity.getString(R.string.marquee_generate))
            generate.assertIsNotEnabled()
            val trim = compose.onNodeWithText(activity.getString(R.string.marquee_trim, tooLong.prefix))
            trim.performScrollTo().assertIsDisplayed()
            capture("design/marquee-large", compose.onNode(isDialog()))
            trim.performClick()
            field.assertTextContains(tooLong.prefix)
            generate.assertIsEnabled()
            field.performTextReplacement(phrase)
            compose.onNodeWithText(activity.getString(R.string.marquee_faster))
                .performScrollTo().assertIsDisplayed().performClick()
            field.assertTextContains(phrase)
            compose.onNodeWithText(activity.resources.getQuantityString(R.plurals.marquee_replaces, 1, 1))
                .performScrollTo().assertIsDisplayed()
            generate.assertIsDisplayed().performClick()
            compose.onNode(isDialog()).assertDoesNotExist()
            assertTrue(generated)
            assertTrue(state.undo())
            assertTrue(before.contentEquals(state.copyOfSelectedCells()))
        }
    }

    @Test fun backCollapsesPreviewAndFrameNumberSelectsItsArtwork() {
        val state = EditorState(demoDesign(home, "A very long animation title in a compact toolbar"), home)
        val store = DesignStore(folder.root)
        var closed = false
        host(scale = 1.3f, content = {
            CompositionLocalProvider(LocalDemoTargets provides remember { DemoTargets() }) {
                EditorScaffold(state, store, onClose = { closed = true }, demo = true)
            }
        }) { activity ->
            fun action(id: Int) = compose.onNodeWithContentDescription(activity.getString(id))
            action(R.string.editor_preview_expand).performClick()
            action(R.string.editor_preview_collapse).assertIsDisplayed()
            compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
            action(R.string.editor_preview_expand).assertIsDisplayed()
            assertFalse(closed)
            action(R.string.editor_preview_hide).performClick()
            action(R.string.editor_fill).performClick()
            action(R.string.editor_frame_add).performClick()
            compose.runOnIdle { assertEquals(1, state.selectedIndex) }
            val first = compose.onNodeWithContentDescription(activity.getString(R.string.editor_frame_thumb, 1))
            // Below the disc, on the number, not in the original 52dp image hit area.
            first.performTouchInput { click(Offset(center.x, 64.dp.toPx())) }
            first.assertIsSelected()
            val duration = state.selected.durationMs
            action(R.string.editor_duration_longer).performClick()
            compose.runOnIdle {
                assertTrue(state.frames.first().durationMs > duration)
                assertEquals(duration, state.frames.last().durationMs)
                assertEquals(2, state.frames.size)
            }
            capture("design/timeline-large")
        }
    }

    @Test fun longCaptionKeepsNavigationReachableAndDoneIsTheOnlyExitAtTheEnd() {
        val state = EditorState(demoDesign(home, "Orbit"), home)
        val store = DesignStore(folder.root)
        val firstStep = DEMO_STEPS.indexOfFirst { it.target == DemoTarget.TOP_BAR }
        var closed = false
        host(scale = 1.8f, dark = true, content = {
            val backdrop = rememberBackdrop()
            val targets = remember { DemoTargets() }
            var at by remember { mutableStateOf(firstStep) }
            val step = DEMO_STEPS[at]
            Box(Modifier.fillMaxSize().recordBackdrop(backdrop).clearAndSetSemantics {}) {
                CompositionLocalProvider(LocalDemoTargets provides targets) {
                    EditorScaffold(state, store, onClose = {}, demo = true)
                }
            }
            DemoOverlay(backdrop, step.caption, step.target, step.targetIndex, at, DEMO_STEPS.size,
                targets, remember { DemoGhost() }, onBack = { at-- },
                onNext = { if (at == DEMO_STEPS.lastIndex) closed = true else at++ },
                onSkip = { closed = true })
        }) { activity ->
            compose.onNodeWithText(activity.getString(R.string.demo_cap_top_bar)).assertIsDisplayed()
            capture("design/tutorial-large")
            val next = compose.onNodeWithText(activity.getString(R.string.demo_next))
            repeat(DEMO_STEPS.lastIndex - firstStep) {
                next.assertIsDisplayed().performClick()
            }
            compose.onNodeWithText(activity.getString(R.string.demo_skip)).assertDoesNotExist()
            compose.onNodeWithText(activity.getString(R.string.demo_done)).assertIsDisplayed().performClick()
            assertTrue(closed)
        }
    }
}
