package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyAccess
import space.linuxct.glyphworks.toyengine.ToyRequests
import space.linuxct.glyphworks.toyengine.ToySources
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.ui.ToyEditorHost
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyAccessDialogTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun `approval applies only to the reviewed URLs and methods`() = checkReview("light")

    @Test @Config(qualifiers = "en-w360dp-h640dp-night-xxhdpi", fontScale = 1.6f)
    fun `the last query is reachable with large text`() = checkReview("dark-large")

    @Test fun `a downloaded query needs review after a user adds their own query in code`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            Core.init(activity.get())
            val imported = "android.os.PowerManager.isPowerSaveMode"
            val local = "android.media.AudioManager.getStreamVolume(3)"
            val toy = Toy(code = "def on_start():\n saver=system_read(\"$imported\",False)")
            val id = ToyStore.newId()
            assertTrue(Core.toyStore.save(id, "Downloaded", toy))
            val entry = requireNotNull(Core.toyStore.load(id))
            activity.get().setContent {
                GlyphWorksTheme { ToyEditorHost(Core.toyStore, entry, onSaved = {}, onClose = {}) }
            }
            val mixed = toy.copy(code = toy.code + "\n volume=system_read(\"$local\",-1)")
            val requests = ToyRequests.from(mixed)
            compose.onNodeWithTag("view-code").performClick()
            compose.onNodeWithTag("code-field").performTextReplacement(mixed.code)
            assertNull(ToyAccess.permitted(Core.prefs, id, requests))
            compose.onNodeWithTag("code-apply").performClick()
            compose.waitForIdle()
            assertEquals(setOf(local), ToyAccess.permitted(Core.prefs, id, requests)?.keys)
            compose.onNodeWithTag("show-on-matrix").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText(imported).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(imported).assertIsDisplayed()
            compose.onNodeWithText(local).assertDoesNotExist()
            compose.onNodeWithText("Cancel").performClick()
            assertFalse(ToyAccess.allowed(Core.prefs, id, requests))
            assertNull(Core.feed.playing)
            compose.onNodeWithTag("show-on-matrix").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("Allow access").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Allow access").performClick()
            compose.waitUntil(5000) { Core.feed.playing?.id == FeedIds.toy(id) }
            assertTrue(ToyAccess.allowed(Core.prefs, id, requests))
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }

    @Test fun `applying a block grants the chosen API and not the draft`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            Core.init(activity.get())
            val id = ToyStore.newId()
            val toy = Toy(code = "def on_tick():\n level=0")
            assertTrue(Core.toyStore.save(id, "SDK", toy))
            val entry = requireNotNull(Core.toyStore.load(id))
            activity.get().setContent {
                GlyphWorksTheme { ToyEditorHost(Core.toyStore, entry, onSaved = {}, onClose = {}) }
            }
            val key = "android.os.Build\$VERSION.SDK_INT"
            val requests = ToyRequests.from(Toy(code = "def on_tick():\n level=system_read(\"$key\",-1)"))
            compose.onNodeWithTag("node-1").performClick()
            compose.onNodeWithText("Number").performClick()
            compose.onNodeWithText("System data").performClick()
            compose.onNodeWithTag("system-search").performTextReplacement(key)
            compose.waitUntil(5000) { compose.onAllNodesWithText("Preview value").fetchSemanticsNodes().isNotEmpty() }
            assertFalse(ToyAccess.allowed(Core.prefs, id, requests))
            compose.onNodeWithTag("value-apply").performClick()
            compose.waitForIdle()
            assertTrue(ToyAccess.allowed(Core.prefs, id, requests))
            compose.onNodeWithText("System data").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("35").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Preview value").assertDoesNotExist()
            compose.onNodeWithTag("value-back").performClick()
            compose.runOnIdle { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
            compose.onNodeWithTag("show-on-matrix").performClick()
            compose.waitUntil(5000) { Core.feed.playing?.id == FeedIds.toy(id) }
            compose.onNodeWithText("Allow access").assertDoesNotExist()
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }

    @Test fun `a pending key selection shows the same review after resume and cancel leaves the old toy active`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            Core.init(activity.get())
            val id = ToyStore.newId()
            val query = "android.os.Build.MODEL"
            val toy = Toy(code = "def on_tick():\n model=system_read(\"$query\",\"?\")")
            assertTrue(Core.toyStore.save(id, "Model", toy))
            val feedId = FeedIds.toy(id)
            Core.setInFeed(feedId, true)
            compose.waitUntil(5000) { Core.feed.entries.any { it.id == feedId } }
            activity.get().setContent { GlyphWorksTheme { PendingToyAccess() } }
            compose.waitForIdle()
            activity.pause()
            Core.scheduler.run { Core.screenManager.selectScreen(feedId) }
            compose.waitUntil(5000) { Core.toyActivation.pending.value != null }
            activity.resume()
            compose.waitUntil(5000) { compose.onAllNodesWithText(query).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Cancel").performClick()
            assertNull(Core.toyActivation.pending.value)
            assertNotEquals(feedId, Core.prefs.getString(PrefKeys.CURRENT_SCREEN, ""))
            Core.scheduler.run { Core.screenManager.selectScreen(feedId) }
            compose.waitUntil(5000) { compose.onAllNodesWithText(query).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Allow access").performClick()
            compose.waitUntil(5000) { Core.prefs.getString(PrefKeys.CURRENT_SCREEN, "") == feedId }
            assertNull(Core.toyActivation.pending.value)
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }

    private fun checkReview(name: String) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        try {
            val context = activity.get()
            context.setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            activity.setup()
            Core.init(context)
            Core.prefs.putBoolean(PrefKeys.LUCENT_ENABLED, true)
            val key = "android.os.PowerManager.isPowerSaveMode"
            val toy = Toy(code = "def on_tick():\n a=web_json(\"${ToySources.RATE_URL}\",\"rates.EUR\",-1)\n b=system_read(\"$key\",False)")
            val entry = ToyStore.Entry(ToyStore.newId(), "USD to EUR", toy)
            var plays = 0
            lateinit var gate: ToyAccessGate
            context.setContent {
                GlyphWorksTheme {
                    gate = rememberToyAccess()
                    TextButton(onClick = { gate.request(entry) { plays++ } }) { Text("Play") }
                }
            }
            fun granted() = ToyAccess.allowed(Core.prefs, entry.id, ToyRequests.from(toy))
            fun tap(label: String) = compose.onNodeWithText(label).performClick()
            tap("Play")
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithText(ToySources.RATE_URL).assertIsDisplayed()
            val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            val output = File("build/reports/selector/toy-access-$name.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            compose.onNodeWithText(key).performScrollTo().assertIsDisplayed()
            tap("Cancel")
            assertFalse(granted())
            assertEquals(0, plays)
            tap("Play")
            tap("Allow access")
            assertTrue(granted())
            assertEquals(1, plays)
            tap("Play")
            assertEquals(2, plays)
            compose.runOnIdle { gate.request(entry.copy(toy = toy.copy(code = toy.code.replace("EUR", "GBP")))) { plays++ } }
            compose.onNodeWithText(ToySources.RATE_URL.replace("EUR", "GBP")).performScrollTo().assertIsDisplayed()
            tap("Cancel")
            compose.runOnIdle { gate.manage(entry) }
            tap("Revoke access")
            assertFalse(granted())
            assertEquals(2, plays)
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }
}
