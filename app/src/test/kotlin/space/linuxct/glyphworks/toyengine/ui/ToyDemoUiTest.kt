package space.linuxct.glyphworks.toyengine.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.design.PokemonCodename
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.ui.NewDesignDialog
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyDemoUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    @After fun releaseCore() = resetCoreAfterTest()

    @Test fun tapThroughTheHighlightedControlsAndFly() = walkThrough(dark = true)

    @Test
    @Config(qualifiers = "en-w360dp-h720dp-notnight-xhdpi")
    fun compactScreenAndLightTheme() = walkThrough(dark = false)

    @Test fun tutorialIsAvailableBeforeCreatingAToy() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        try {
            Core.init(app)
            activity.get().setContent {
                GlyphWorksTheme {
                    NewDesignDialog("My toy", PokemonCodename.BELLSPROUT, onDismiss = {},
                        onCreateToy = { fail("Should not create a toy") }, onCreate = { _, _, _ -> fail() })
                }
            }
            val tutorial = compose.onNodeWithText(app.getString(R.string.toy_demo_try))
            tutorial.assertDoesNotExist()
            compose.onNodeWithText(app.getString(R.string.library_type_toy)).performClick()
            tutorial.assertIsDisplayed().performClick()
            assertEquals(ToyDemoActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test fun decliningTheOfferKeepsTheEditorOpenAndNeverAsksAgain() = firstOpen(accept = false)

    @Test fun acceptingTheOfferLaunchesTheTutorialOnlyOnce() = firstOpen(accept = true)

    private fun firstOpen(accept: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        Core.init(app)
        // Each choice starts with a fresh first visit. Retain the flag between the two toys.
        Core.prefs.remove(PrefKeys.TOY_TOUR_PROMPTED)
        val offer = app.getString(R.string.toy_demo_offer_title)
        repeat(2) { visit ->
            val id = ToyStore.newId()
            assertTrue(Core.toyStore.save(id, "Ship $visit", Toy()))
            val before = Core.toyStore.load(id)
            val activity = withDisplay {
                Robolectric.buildActivity(ToyBuilderActivity::class.java, ToyBuilderActivity.intent(app, id)).setup()
            }
            try {
                compose.waitUntil(5000) {
                    ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS)
                    compose.onAllNodesWithTag("toy-title").fetchSemanticsNodes().isNotEmpty()
                }
                compose.mainClock.advanceTimeBy(600)
                if (visit == 0) {
                    compose.onNodeWithText(offer).assertIsDisplayed()
                    if (accept) capture("offer", compose.onNode(isDialog()))
                    val choice = if (accept) R.string.toy_demo_offer_start else R.string.create_tour_skip
                    compose.onNodeWithText(app.getString(choice)).performClick()
                    compose.mainClock.advanceTimeBy(600)
                }
                compose.onNodeWithText(offer).assertDoesNotExist()
                compose.onNodeWithTag("toy-title").assertIsDisplayed()
                val intent = shadowOf(app).nextStartedActivity
                if (accept && visit == 0) assertEquals(ToyDemoActivity::class.java.name, intent.component?.className)
                else assertNull(intent)
            } finally {
                activity.pause().stop().destroy()
            }
            assertEquals(before, Core.toyStore.load(id))
        }
    }

    private fun <T> withDisplay(create: () -> T): T {
        // The real activity reads its display's refresh rate on start. Robolectric
        // normally reuses a non-visual Application context for every activity.
        val key = "robolectric.createActivityContexts"
        val previous = System.setProperty(key, "true")
        return try {
            create()
        } finally {
            if (previous == null) System.clearProperty(key) else System.setProperty(key, previous)
        }
    }

    private fun walkThrough(dark: Boolean) {
        Core.init(RuntimeEnvironment.getApplication())
        Core.prefs.remove(PrefKeys.TOY_TOUR_PROMPTED)
        val activity = withDisplay { Robolectric.buildActivity(ToyDemoActivity::class.java).setup() }
        val app = activity.get().application
        try {
            assertTrue(Core.prefs.getBoolean(PrefKeys.TOY_TOUR_PROMPTED, false))
            fun button(id: Int) = compose.onNodeWithText(app.getString(id))
            for (step in ToyLesson.entries) {
                button(step.caption).assertIsDisplayed()
                compose.mainClock.advanceTimeBy(700)
                capture(if (dark) "dark" else "light", step)
                when {
                    step == ToyLesson.DRAW -> {
                        compose.onNodeWithTag("demo-target").performTouchInput { click() }
                        button(R.string.toy_demo_join).assertIsDisplayed()
                        compose.mainClock.advanceTimeBy(6000)
                        button(R.string.toy_demo_close).assertIsDisplayed()
                        capture(if (dark) "dark-ship" else "light-ship", step)
                        compose.onNodeWithContentDescription(app.getString(R.string.toy_demo_replay)).performClick()
                        button(R.string.toy_demo_join).assertIsDisplayed()
                        // Leaving while the replay is running should still produce the complete toy.
                        button(R.string.demo_next).performClick()
                    }
                    step.tapLabel != null -> compose.onNodeWithTag("demo-target")
                        .assertContentDescriptionEquals(app.getString(step.tapLabel))
                        .assertIsDisplayed().performTouchInput { click() }
                    step == ToyLesson.FLY -> {
                        button(R.string.toy_preview_press).assertIsEnabled().performClick()
                        button(R.string.toy_preview_restart).performClick()
                        button(R.string.demo_back).performClick()
                        button(ToyLesson.OPEN.caption).assertIsDisplayed()
                        button(R.string.demo_next).performClick()
                        button(R.string.demo_done).performClick()
                    }
                    else -> button(R.string.demo_next).performClick()
                }
            }
            compose.runOnIdle { assertTrue(activity.get().isFinishing) }
        } finally {
            activity.pause().stop().destroy()
        }
    }

    private fun capture(theme: String, step: ToyLesson) = capture("$theme-${step.ordinal}", compose.onRoot())

    private fun capture(name: String, node: SemanticsNodeInteraction) {
        val dir = System.getenv("TOY_DEMO_REVIEW")?.let(::File) ?: return
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use {
            node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
