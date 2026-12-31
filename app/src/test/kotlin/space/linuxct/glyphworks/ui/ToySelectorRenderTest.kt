package space.linuxct.glyphworks.ui

import android.Manifest
import android.animation.ValueAnimator
import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.HandlerThread
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.FeedEntry
import space.linuxct.glyphworks.core.FeedKind
import space.linuxct.glyphworks.core.GlyphLink
import space.linuxct.glyphworks.core.NotificationPrefs
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.WeatherPrefs
import space.linuxct.glyphworks.core.ambient.AmbientBackgrounds
import space.linuxct.glyphworks.core.weather.WeatherSnapshot
import space.linuxct.glyphworks.core.weather.WeatherStatus
import space.linuxct.glyphworks.notifications.NotificationAccess
import space.linuxct.glyphworks.ui.theme.GlyphWorksTheme
import space.linuxct.glyphworks.ui.theme.PageBackdrop
import space.linuxct.glyphworks.ui.theme.fullContrastTopAppBarColors
import space.linuxct.glyphworks.ui.theme.recordBackdrop
import space.linuxct.glyphworks.ui.theme.rememberBackdrop
import java.io.File

/** Render the production selector, header and navigation locally, without starting Core/services. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w420dp-h933dp-notnight-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToySelectorRenderTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun froggerPro() = render(13, "froggerpro")

    @Test
    @Config(qualifiers = "w480dp-h1067dp-notnight-420dpi")
    fun froggerProMoreSpace() = render(13, "froggerpro-wide")

    @Test fun metroid() = render(25, "metroid")

    @Test
    @Config(qualifiers = "w420dp-h933dp-night-xxhdpi")
    fun froggerProDark() = render(13, "froggerpro-dark")

    @Test fun batteryMidFan() = render(13, "battery", "battery", "Battery")

    @Test
    @Config(qualifiers = "w420dp-h933dp-night-xxhdpi")
    fun batteryMidFanDark() = render(13, "battery-dark", "battery", "Battery")

    @Test fun requestAtEnd() = render(13, "request", ToyRequest.ID, "Request a toy")

    @Test fun disabledToysLucent() = render(13, "disabled-lucent", "hotspot", disabledFlow = true)

    @Test fun disabledToysClassic() = render(13, "disabled-classic", "hotspot", disabledFlow = true, lucent = false)

    @Test fun disabledCustomEntriesCanBeEnabledByName() {
        val entries = listOf(FeedEntry("toy:a", "Rain", FeedKind.TOY), FeedEntry("design:b", "Waves", FeedKind.DESIGN))
        val enabled = mutableListOf<String>()
        val removed = mutableListOf<String>()
        val archived = entries.map { it.id } + "clock"
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent {
                MaterialTheme {
                    DisabledToysDialog(archived, entries, 13, emptyMap(), enabled::add, removed::add, {})
                }
            }
            for (entry in entries) {
                compose.onNodeWithText(entry.title).assertIsDisplayed()
                compose.onNodeWithContentDescription("Enable ${entry.title}").performClick()
                compose.onNodeWithContentDescription("Remove ${entry.title} from Glyph Toys").performClick()
            }
            assertEquals(entries.map { it.id }, enabled)
            assertEquals(entries.map { it.id }, removed)
            compose.onNodeWithContentDescription("Remove Clock from Glyph Toys").assertDoesNotExist()
        } finally {
            activity.close()
        }
    }

    @Test fun customCardLucent() = manageCustomCard(lucent = true)

    @Test fun customCardClassic() = manageCustomCard(lucent = false)

    private fun manageCustomCard(lucent: Boolean) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            Core.init(activity.get())
            Core.prefs.putBoolean(PrefKeys.LUCENT_ENABLED, lucent)
            Core.prefs.putBoolean(PrefKeys.DISABLED_TOYS_EXPLAINED, true)
            val id = space.linuxct.glyphworks.toyengine.ToyStore.newId()
            val sample = space.linuxct.glyphworks.toyengine.ToySamples.all().first()
            assertTrue(Core.toyStore.save(id, "Studio toy", sample.toy))
            val feedId = space.linuxct.glyphworks.core.FeedIds.toy(id)
            Core.setInFeed(feedId, true)
            compose.waitUntil(5_000) { Core.feed.entries.any { it.id == feedId } }
            val neighbor = SCREEN_DISPLAY_NAMES.keys.last()
            Core.prefs.putString(PrefKeys.CURRENT_SCREEN, neighbor)
            ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
            activity.get().setContent {
                RenderTheme(1f) {
                    ToysTab(androidx.compose.foundation.layout.PaddingValues(0.dp), rememberLazyListState(), true, {})
                }
            }
            fun card() = compose.onNode(hasClickAction() and
                (if (lucent) hasContentDescription("Studio toy") else hasText("Studio toy")))
            card().performClick()
            val play = compose.onNodeWithText("Play on Glyph")
            play.assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { Core.prefs.getString(PrefKeys.CURRENT_SCREEN, "") == feedId }
            val toggle = compose.onNodeWithContentDescription(if (lucent) "Active" else "Disable Studio toy")
            toggle.performClick()
            compose.waitUntil(5_000) { Core.prefs.getString(PrefKeys.CURRENT_SCREEN, "") != feedId }
            play.assertIsNotEnabled()
            assertTrue(Core.isInFeed(feedId))
            compose.onNodeWithContentDescription(if (lucent) "Active" else "Enable Studio toy").performClick()
            play.assertIsDisplayed()
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File("build/reports/selector/custom-${if (lucent) "lucent" else "classic"}.png").let { file ->
                file.parentFile!!.mkdirs()
                file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            compose.onNodeWithText("Remove").performClick()
            compose.waitUntil(5_000) { Core.feed.entries.none { it.id == feedId } }
            card().assertDoesNotExist()
            assertFalse(Core.isInFeed(feedId))
            assertEquals(sample.toy, Core.toyStore.load(id)?.toy)
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }

    @Test fun fluidPreviewAndMaterialSettings() = render(13, "fluid", "fluid", "Fluid Simulation")

    @Test fun weatherPressureSettings() = render(25, "weather-phone3", "weather", "Weather")

    @Test fun aiAppPreviewAndOptIn() = render(13, "ai-app", "ai_app", "AI App")

    @Test fun wifiStatusPreview() = render(13, "wifi-status", "wifi", "Wi-Fi")

    @Test fun cellularWithoutPhonePermission() = render(13, "cellular-no-permission", "cellular", "Cellular")

    @Test fun ambientPhoneStatusSettings() = render(13, "ambient-phone-status")

    @Test
    @Config(qualifiers = "w420dp-h933dp-night-xxhdpi")
    fun ambientSettingsDark() = checkSettings("dark", 13)

    @Test fun ambientSettingsLight() = checkSettings("light", 25)

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xxhdpi", fontScale = 1.6f)
    fun ambientSettingsLargeText() = checkSettings("large", 13, lucent = false)

    private fun checkSettings(name: String, size: Int, lucent: Boolean = true) {
        // Dialog windows get their own density from Android, outside the activity's provider.
        val fontScale = RuntimeEnvironment.getFontScale()
        val fixture = TestHarness(size)
        val prefs = fixture.prefs
        prefs.putBoolean(PrefKeys.LUCENT_ENABLED, lucent)
        prefs.putBoolean(PrefKeys.AMBIENT_AUTO_CYCLE, true)
        fixture.weather.value = WeatherSnapshot(WeatherStatus.READY)
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (lucent) shadowOf(app).grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        if (size == 13) {
            shadowOf(app.getSystemService(NotificationManager::class.java))
                .setNotificationListenerAccessGranted(NotificationAccess.component(app), true)
            fixture.notifications.value = 3
        }
        withSelectorCore(fixture) {
            val activity = Robolectric.buildActivity(ComponentActivity::class.java)
            activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            activity.setup()
            fun capture(page: String) {
                compose.mainClock.advanceTimeBy(400)
                val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
                val output = File("build/reports/selector/settings-$name-$page.png")
                output.parentFile!!.mkdirs()
                output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            fun checkIcon(tag: String) {
                val icon = compose.onNodeWithTag(tag, useUnmergedTree = true)
                    .performScrollTo().assertIsDisplayed().captureToImage().asAndroidBitmap()
                // Ignore the corners outside the disc and the dim grid of unlit cells.
                val lit = (icon.height / 5 until icon.height * 4 / 5).sumOf { y ->
                    (icon.width / 5 until icon.width * 4 / 5).count { x ->
                        android.graphics.Color.red(icon.getPixel(x, y)) > 150
                    }
                }
                assertTrue("$tag should show a lit preview on the $size panel", lit > 10)
            }
            fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            fun back() = compose.onNodeWithText("Back").performClick()
            try {
                activity.get().setContent {
                    RenderTheme(fontScale) {
                        var show by remember { mutableStateOf(true) }
                        if (show) ScreenSettingsDialog("ambient") { show = false }
                    }
                }
                capture("default")
                val row = compose.onNodeWithText("Background displays").fetchSemanticsNode()
                assertEquals(fontScale, row.layoutInfo.density.fontScale, 0.01f)
                compose.onNodeWithText("Rotate every 15 seconds").assertDoesNotExist()
                compose.onNodeWithText("Weather").assertDoesNotExist()
                compose.onNodeWithText("Flashlight").assertDoesNotExist()
                val music = app.getString(R.string.pref_ambient_music)
                compose.onNodeWithText(music).assertIsOn()
                tap(music)
                assertFalse(prefs.getBoolean(PrefKeys.AMBIENT_USE_MUSIC, true))
                tap("Background displays")
                tap("Digital clock")
                assertTrue(AmbientBackgrounds.readSelection(prefs).isEmpty())
                back()
                compose.onNodeWithText("When to show").assertDoesNotExist()
                tap("Background displays")
                tap("Weather")
                tap("Notifications")
                tap("Battery %")
                tap("Digital clock")
                capture("picker")
                assertEquals("text_clock,battery_text,notifications,weather", prefs.getString(PrefKeys.AMBIENT_BACKGROUNDS, ""))
                back()
                compose.onNodeWithText("Rotate every 15 seconds").assertIsOn()
                tap("Rotate every 15 seconds")
                assertFalse(prefs.getBoolean(PrefKeys.AMBIENT_AUTO_CYCLE, true))
                tap("When to show")
                tap("Only show after a shake")
                assertTrue(prefs.getBoolean(PrefKeys.AMBIENT_SHAKE_ACTIVATE, false))
                capture("visibility")
                back()
                tap("Phone status indicators")
                tap("Flashlight")
                compose.onNodeWithText("On changes and while enabled").performClick()
                tap("Airplane mode")
                compose.onNodeWithText("On changes").performClick()
                capture("status")
                for (id in listOf("flashlight", "hotspot", "airplane", "ringer")) checkIcon("status-icon-$id")
                back()
                tap("AI app icons")
                capture("ai")
                for (appName in listOf("ChatGPT", "Claude", "Gemini")) {
                    compose.onNodeWithText(appName).assertExists()
                    checkIcon("ai-icon-${appName.uppercase()}")
                }
                compose.onNodeWithText(activity.get().getString(R.string.pref_ambient_ai_app_disclosure)).assertExists()
                assertFalse(prefs.getBoolean(PrefKeys.AMBIENT_SHOW_AI_APP, false))
                back()
                tap("Shared toy settings")
                tap(app.getString(R.string.screen_visualizer))
                val mediaControl = app.getString(R.string.pref_visualizer_media_control)
                compose.onNodeWithText(mediaControl).assertIsOff()
                tap(mediaControl)
                assertTrue(prefs.getBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, false))
                tap("Mirrored")
                assertEquals(1, prefs.getInt(PrefKeys.VISUALIZER_THEME, -1))
                val speed = compose.onNodeWithContentDescription(app.getString(R.string.pref_visualizer_tuning))
                speed.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
                assertEquals(5, prefs.getInt(PrefKeys.VISUALIZER_TUNING, -1))
                compose.onNodeWithText(mediaControl).performScrollTo().assertIsOn()
                capture("visualizer")
                back()
                tap("Notifications")
                tap("Bell and count")
                assertEquals(NotificationPrefs.BELL, NotificationPrefs.style(prefs))
                val access = compose.onNodeWithText(app.getString(R.string.checklist_granted))
                if (size == 13) access.assertExists() else access.assertDoesNotExist()
                capture("notifications")
                tap("How the count works")
                compose.onNodeWithText(activity.get().getString(R.string.information_notifications_display)).assertExists()
                back()
                tap("Weather")
                capture("consent")
                tap("Enable weather")
                tap("°F")
                tap("Nothing inspired")
                assertTrue(WeatherPrefs.fahrenheit(prefs))
                assertEquals(WeatherPrefs.NOTHING_INSPIRED, WeatherPrefs.iconStyle(prefs))
                val hint = compose.onNodeWithText(app.getString(R.string.information_weather_background_explanation))
                if (lucent) hint.assertDoesNotExist() else hint.assertExists()
                capture("weather")
                back()
                capture("shared")
                tap("Shared toy settings")
                compose.onNodeWithText("Background displays").performScrollTo()
                capture("overview")
                compose.onNodeWithText("OK").performClick()
                compose.onNode(isDialog()).assertDoesNotExist()

                activity.get().setContent { RenderTheme(fontScale) { ScreenSettingsDialog("playback") {} } }
                val permission = app.getString(R.string.information_notification_access)
                val allow = app.getString(R.string.information_notification_allow)
                compose.onNodeWithText(permission).assertIsDisplayed()
                if (size == 13) access.assertIsDisplayed() else compose.onNodeWithText(allow).assertIsDisplayed()
                capture("now-playing")
                tap(permission)
                assertEquals(NotificationAccess.settingsIntent(app).action, shadowOf(app).nextStartedActivity.action)
                activity.pause()
                shadowOf(app.getSystemService(NotificationManager::class.java))
                    .setNotificationListenerAccessGranted(NotificationAccess.component(app), size != 13)
                activity.resume()
                if (size == 13) compose.onNodeWithText(allow).assertIsDisplayed() else access.assertIsDisplayed()
                compose.onNodeWithText(mediaControl).performScrollTo().assertIsDisplayed().assertIsOn()
                tap(mediaControl)
                assertFalse(prefs.getBoolean(PrefKeys.VISUALIZER_MEDIA_CONTROL, true))
                capture("now-playing-return")
            } finally {
                activity.close()
            }
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xxhdpi")
    fun shortViewportWithLargeText() = render(13, "short-large", fontScale = 1.6f)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun lucentFanHasShallowOverlapAndRigidCardsLtr() = checkDeckMotion(LayoutDirection.Ltr)

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xxhdpi")
    fun lucentFanHasShallowOverlapAndRigidCardsRtl() = checkDeckMotion(LayoutDirection.Rtl)

    private fun checkDeckMotion(direction: LayoutDirection) {
        val fixture = TestHarness(13)
        fixture.prefs.putBoolean(PrefKeys.LUCENT_ENABLED, true)
        val prefs = Core::class.java.getDeclaredField("prefs").apply { isAccessible = true }
        prefs.set(null, fixture.prefs)
        val state = ToyDeckState(listOf("clock", "battery", "dino"), "battery")
        val rtl = direction == LayoutDirection.Rtl
        // Asymmetric markers confirm that both side previews remain visible.
        fun marker(firstColumn: Int) = IntArray(13 * 13).apply {
            for (row in 5..7) for (column in firstColumn..firstColumn + 1) this[row * 13 + column] = 4095
        }
        val thumbnails = mapOf("clock" to marker(if (rtl) 4 else 7), "dino" to marker(if (rtl) 7 else 4))
        var coloredBackdrop by mutableStateOf(false)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java)
        activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        try {
            activity.setup()
            activity.get().setContent {
                RenderTheme(1f) {
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        Box(
                            Modifier.fillMaxSize().background(
                                if (coloredBackdrop) Color.Magenta else MaterialTheme.colorScheme.background,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            ToyDeck(state, 13, thumbnails, { _, _ -> }, {}, {})
                        }
                    }
                }
            }
            val root = compose.onRoot()
            val battery = compose.onNodeWithContentDescription("Battery")
            val leftName = if (rtl) "Dino Run" else "Clock"
            val rightName = if (rtl) "Clock" else "Dino Run"
            fun topEdge(name: String): Offset {
                val coordinates = compose.onNodeWithContentDescription(name).fetchSemanticsNode().layoutInfo.coordinates
                return coordinates.localToRoot(Offset(coordinates.size.width.toFloat(), 0f)) -
                    coordinates.localToRoot(Offset.Zero)
            }
            fun projectedWidth() = topEdge("Battery").getDistance()
            val width = projectedWidth()
            assertTrue("Left wing does not fan outward", topEdge(leftName).y < -1f)
            assertTrue("Right wing does not fan outward", topEdge(rightName).y > 1f)
            assertEquals("Wing tilt is not mirrored", -topEdge(leftName).y, topEdge(rightName).y, 1f)
            fun assertBoundedOverlap(left: String, right: String) {
                val leftBounds = compose.onNodeWithContentDescription(left).fetchSemanticsNode().boundsInRoot
                val rightBounds = compose.onNodeWithContentDescription(right).fetchSemanticsNode().boundsInRoot
                val overlap = leftBounds.right - rightBounds.left
                assertTrue("Expected a tight stack with the preview exposed for $left and $right, got $overlap px",
                    overlap > width * 0.18f && overlap < width * 0.32f)
            }
            val center = battery.fetchSemanticsNode().boundsInRoot.center
            assertTrue("Side cards should sit behind and below the front card",
                compose.onNodeWithContentDescription(leftName).fetchSemanticsNode().boundsInRoot.center.y >
                    center.y + width * 0.075f)
            val outerCard = compose.onNodeWithContentDescription("Request a toy").fetchSemanticsNode()
            val outerCoordinates = outerCard.layoutInfo.coordinates
            val outerBottom = outerCoordinates.localToRoot(Offset(
                outerCoordinates.size.width * if (rtl) 0.75f else 0.25f,
                outerCoordinates.size.height - 2f,
            ))
            assertTrue("The visible bottom edge of the outer card is clipped",
                outerCard.boundsInRoot.bottom >= outerBottom.y - 1f)
            val image = root.captureToImage().asAndroidBitmap()
            fun litPixels(xRange: IntRange): Int {
                var count = 0
                for (y in (center.y - width * 0.23f).toInt()..(center.y + width * 0.12f).toInt()) {
                    for (x in xRange) {
                        val pixel = image.getPixel(x, y)
                        if ((pixel shr 16 and 255) > 150 && (pixel shr 8 and 255) > 150 && (pixel and 255) > 150) count++
                    }
                }
                return count
            }
            assertTrue("No lit thumbnail on the left wing",
                litPixels(0..(center.x - width * 0.51f).toInt()) > 10)
            assertTrue("No lit thumbnail on the right wing",
                litPixels((center.x + width * 0.51f).toInt() until image.width) > 10)
            assertBoundedOverlap(leftName, "Battery")
            assertBoundedOverlap("Battery", rightName)
            fun facePoint(name: String): Offset {
                val coords = compose.onNodeWithContentDescription(name).fetchSemanticsNode().layoutInfo.coordinates
                return coords.localToRoot(Offset(coords.size.width / 2f, coords.size.height * 0.11f))
            }
            val frontFace = facePoint("Battery")
            val wingFace = facePoint(leftName)
            fun Bitmap.facePixel(point: Offset) = getPixel(point.x.toInt(), point.y.toInt())
            compose.runOnIdle { coloredBackdrop = true }
            val overTint = root.captureToImage().asAndroidBitmap()
            assertEquals("The front face should stay opaque", image.facePixel(frontFace), overTint.facePixel(frontFace))
            assertTrue("The wing face should show through to its surroundings",
                image.facePixel(wingFace) != overTint.facePixel(wingFace))
            fun redChange(point: Offset) =
                (overTint.facePixel(point) shr 16 and 255) - (image.facePixel(point) shr 16 and 255)
            // Sample the farthest visible wing, where the defocus is strongest.
            val outerX = outerCoordinates.size.width * if (rtl) 0.72f else 0.28f
            fun outerFacePoint(heightFraction: Float) = outerCoordinates.localToRoot(
                Offset(outerX, outerCoordinates.size.height * heightFraction),
            )
            val outerEdgePoint = outerFacePoint(0.009f)
            val outerInterior = outerFacePoint(0.11f).copy(x = outerEdgePoint.x)
            assertTrue("The glass must soften the card face, not only its preview",
                redChange(outerEdgePoint) > redChange(outerInterior) + 6)
            val screenEdge = outerInterior.copy(x = if (rtl) 0f else (image.width - 1).toFloat())
            val edgePixel = overTint.facePixel(screenEdge)
            assertTrue("The blurred card should remain visible up to the viewport edge",
                (edgePixel shr 16 and 255) < 215)
            compose.runOnIdle { coloredBackdrop = false }

            val drag = width * 0.62f
            root.performTouchInput {
                down(center)
                advanceEventTime(32)
                moveBy(Offset(drag, 0f))
            }
            assertTrue("First drag did not move the fan",
                battery.fetchSemanticsNode().boundsInRoot.center.x > center.x + width * 0.25f)
            assertEquals(if (rtl) "dino" else "clock", compose.runOnIdle { state.selectedId })
            assertEquals("Card changed width under the first drag", width, projectedWidth(), 1f)
            assertBoundedOverlap(leftName, "Battery")
            root.performTouchInput {
                advanceEventTime(32)
                moveBy(Offset(-2f * drag, 0f))
            }
            assertTrue("Reversing the drag did not move the fan",
                battery.fetchSemanticsNode().boundsInRoot.center.x < center.x - width * 0.25f)
            assertEquals(if (rtl) "clock" else "dino", compose.runOnIdle { state.selectedId })
            assertEquals("Card changed width under the reverse drag", width, projectedWidth(), 1f)
            assertBoundedOverlap("Battery", rightName)
            root.performTouchInput { up() }
            assertEquals("Card changed width on release", width, projectedWidth(), 1f)
            assertBoundedOverlap("Battery", rightName)
        } finally {
            activity.close()
            prefs.set(null, null)
        }
    }

    private fun render(
        panelSize: Int,
        name: String,
        focus: String = "ambient",
        label: String = "Ambient (background)",
        fontScale: Float = 1f,
        disabledFlow: Boolean = false,
        lucent: Boolean = true,
    ) {
        val fixture = TestHarness(panelSize)
        fixture.prefs.putBoolean(PrefKeys.LUCENT_ENABLED, lucent)
        if (disabledFlow) fixture.prefs.putBoolean(PrefKeys.screenEnabled("flashlight"), false)
        // The initial hardware selection also supplies the initial browsing focus.
        fixture.prefs.putString(PrefKeys.CURRENT_SCREEN, focus)
        withSelectorCore(fixture) { renderSelector(fixture, name, focus, label, fontScale, disabledFlow, lucent) }
    }

    private fun withSelectorCore(fixture: TestHarness, block: () -> Unit) {
        fun coreField(name: String, value: Any?) {
            Core::class.java.getDeclaredField(name).apply { isAccessible = true }.set(null, value)
        }
        coreField("prefs", fixture.prefs)
        coreField("ports", fixture.ports)
        val link = GlyphLink(RuntimeEnvironment.getApplication())
        GlyphLink::class.java.getDeclaredField("size").apply { isAccessible = true }.setInt(link, fixture.size)
        coreField("glyphLink", link)
        ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .invoke(null, 0f)

        try {
            block()
        } finally {
            (GlyphLink::class.java.getDeclaredField("ioThread").apply { isAccessible = true }.get(link) as HandlerThread)
                .quitSafely()
            coreField("glyphLink", null)
            coreField("ports", null)
            coreField("prefs", null)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun renderSelector(
        fixture: TestHarness,
        name: String,
        focus: String,
        label: String,
        fontScale: Float,
        disabledFlow: Boolean,
        lucent: Boolean,
    ) {
        fun newActivity() = Robolectric.buildActivity(ComponentActivity::class.java).apply {
            get().setTheme(android.R.style.Theme_Material_Light_NoActionBar)
            setup()
        }
        var activity = newActivity()
        var probeSettingsBackdrop by mutableStateOf(false)
        try {
            fun attach() = activity.get().setContent {
                RenderTheme(fontScale) {
                    var pillHeight by remember { mutableStateOf(0.dp) }
                    val backdrop = rememberBackdrop()
                    PageBackdrop(Modifier.fillMaxSize()) {
                        Scaffold(
                            modifier = Modifier.fillMaxSize().recordBackdrop(backdrop),
                            containerColor = MaterialTheme.colorScheme.background,
                            topBar = {
                                LargeTopAppBar(
                                    title = { Text(stringResource(R.string.screens_title)) },
                                    colors = fullContrastTopAppBarColors(MaterialTheme.colorScheme.background),
                                )
                            },
                        ) { padding ->
                            ToysTab(
                                innerPadding = remember(padding) { NavOverlayPadding(padding, lucent) { pillHeight } },
                                listState = rememberLazyListState(),
                                visible = true,
                                onDeckGesture = {},
                            )
                        }
                        FloatingNavBar(
                            selected = 0, position = { 0f }, fabVisible = false,
                            onFabClick = {}, onSelect = {}, onPillHeight = { pillHeight = it },
                            backdrop = backdrop, modifier = Modifier.align(Alignment.BottomCenter),
                        )
                        if (probeSettingsBackdrop) Canvas(Modifier.matchParentSize().testTag("settings-backdrop")) {
                            drawRect(Color.Black)
                            for (x in 0 until size.width.toInt() step 8) {
                                drawRect(Color.White, Offset(x.toFloat(), 0f), Size(4f, size.height))
                            }
                        }
                    }
                }
            }
            attach()
            if (disabledFlow) {
                checkDisabledFlow(name, fixture, lucent) { recreate ->
                    if (recreate) activity.recreate() else {
                        activity.close()
                        activity = newActivity()
                    }
                    attach()
                }
                return
            }
            compose.waitForIdle()
            if (fontScale > 1f) compose.onNode(hasScrollAction()).performScrollToKey("deck")
            // Thumbnail work runs on Dispatchers.Default, outside Compose's test clock.
            // Wait for actual lit pixels inside the centered card's disc, not a fixed delay.
            val selectedCard = compose.onNode(isSelected() and hasContentDescription(label))
            compose.waitUntil(timeoutMillis = 10_000) {
                val card = selectedCard.captureToImage().asAndroidBitmap()
                var lit = 0
                for (y in (card.height * 0.30f).toInt() until (card.height * 0.60f).toInt()) {
                    for (x in (card.width * 0.36f).toInt() until (card.width * 0.64f).toInt()) {
                        val pixel = card.getPixel(x, y)
                        if ((pixel shr 16 and 255) > 230 && (pixel shr 8 and 255) > 230 && (pixel and 255) > 230) lit++
                    }
                }
                lit > 10
            }
            val disc = selectedCard.captureToImage().asAndroidBitmap()
            var backing = 0
            for (y in (disc.height * 0.62f).toInt() until (disc.height * 0.68f).toInt()) {
                for (x in (disc.width * 0.36f).toInt() until (disc.width * 0.64f).toInt()) {
                    val pixel = disc.getPixel(x, y)
                    if ((pixel shr 16 and 255) <= 24 && (pixel shr 8 and 255) <= 24 && (pixel and 255) <= 24) backing++
                }
            }
            assertTrue("Matrix lost its black disc backing", backing > 10)
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            val output = File("build/reports/selector/$name.png")
            requireNotNull(output.parentFile).mkdirs()
            output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val edit = compose.onNodeWithText("Edit order")
            edit.assertDoesNotExist()
            val nav = compose.onNodeWithContentDescription("Toys")
            assertTrue("Navigation covers the focused card",
                selectedCard.fetchSemanticsNode().boundsInRoot.bottom <= nav.fetchSemanticsNode().boundsInRoot.top)
            compose.onNodeWithText("Toys").assertDoesNotExist()
            if (focus == ToyRequest.ID) {
                compose.onNodeWithText("Send request").assertIsDisplayed()
                compose.onNodeWithContentDescription("Active").assertDoesNotExist()
                compose.onNodeWithText("Play on Glyph").assertDoesNotExist()
                compose.onNodeWithText("Toy settings").assertDoesNotExist()
                selectedCard.performTouchInput { longClick() }
                edit.assertDoesNotExist()
            }
            if (focus == "fluid") {
                compose.onNodeWithText("Toy settings").performClick()
                compose.onNodeWithText("Material").assertIsDisplayed()
                compose.onNodeWithText("Water").performClick()
                compose.onNode(isSelected() and hasText("Water")).assertIsDisplayed()
            }
            if (focus == "weather") {
                val settings = compose.onNodeWithText("Toy settings")
                val pressure = compose.onNodeWithText(activity.get().getString(R.string.information_weather_show_pressure))
                settings.performClick()
                pressure.assertDoesNotExist()
                compose.onNodeWithText("Enable weather").performScrollTo().performClick()
                pressure.performScrollTo().assertIsDisplayed().performClick()
                assertTrue(WeatherPrefs.showPressure(fixture.prefs))
                compose.onNodeWithText("OK").performClick()
                settings.performClick()
                pressure.performScrollTo().assertIsDisplayed()
                val screenshot = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
                File(output.parentFile, "weather-pressure-settings.png").outputStream().use {
                    screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                pressure.performClick()
                assertFalse(WeatherPrefs.showPressure(fixture.prefs))
            }
            if (focus == "ai_app") {
                compose.onNodeWithText("Toy settings").performClick()
                compose.onNodeWithText("Detect open AI apps").assertIsDisplayed()
                assertEquals(false, fixture.prefs.getBoolean(PrefKeys.AI_APP_TOY_ENABLED, false))
            }
            if (name == "ambient-phone-status") {
                compose.runOnIdle { probeSettingsBackdrop = true }
                compose.onNodeWithText("Toy settings").performClick()
                compose.onNodeWithText("Phone status indicators").performScrollTo().assertIsDisplayed().performClick()
                val flashlight = compose.onNode(hasText("Flashlight") and hasClickAction())
                flashlight.assertIsDisplayed()
                val page = compose.onNodeWithTag("settings-backdrop")
                val card = compose.onNodeWithTag("settings-ambient_status").fetchSemanticsNode()
                val topLeft = card.positionOnScreen - page.fetchSemanticsNode().positionOnScreen
                val left = topLeft.x.toInt()
                val top = topLeft.y.toInt()
                val middle = top + card.size.height / 2
                val center = left + card.size.width / 2
                fun assertBackdrop(blurred: Boolean) {
                    val parent = page.captureToImage().asAndroidBitmap()
                    fun assertStripes(x: Int, y: Int) {
                        fun red(i: Int) = android.graphics.Color.red(parent.getPixel(i, y))
                        val contrast = (x until x + 8).maxOf(::red) - (x until x + 8).minOf(::red)
                        assertTrue("Unexpected stripe contrast $contrast at $x,$y (blurred=$blurred)",
                            if (blurred) contrast < 30 else contrast > 80)
                    }
                    assertStripes(left - 10, middle) // Outside the card, in the dialog margin.
                    assertStripes(left + 1, top + 1) // Outside the card's rounded corner.
                    assertStripes(center, middle)
                }
                assertBackdrop(blurred = true)
                // Sample blank space on either side of the row boundary in the dialog window.
                // An opaque ListItem would paint a second rectangular panel over the card tint.
                val dialog = compose.onNode(isDialog())
                val image = dialog.captureToImage().asAndroidBitmap()
                val row = flashlight.fetchSemanticsNode().boundsInRoot
                val origin = dialog.fetchSemanticsNode().boundsInRoot.topLeft
                val rowY = (row.center.y - origin.y).toInt()
                val right = (row.right - origin.x).toInt()
                assertEquals("The settings row must show the same card tint as its margin",
                    image.getPixel(right + 3, rowY), image.getPixel(right - 3, rowY))
                compose.onNode(hasText("Flashlight") and hasText("Off") and hasClickAction()).performClick()
                compose.onNodeWithText("On changes and while enabled").performClick()
                compose.onNode(hasText("Flashlight") and hasText("On changes and while enabled") and hasClickAction())
                    .assertIsDisplayed()
                compose.onNodeWithText("Back").performClick()
                compose.onNode(hasText("Phone status indicators") and hasText("Flashlight")).assertIsDisplayed()
                compose.onNodeWithText("Background displays").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("OK").performClick()
                dialog.assertDoesNotExist()
                assertBackdrop(blurred = false)
            }
            if (name == "battery") {
                val deckY = selectedCard.fetchSemanticsNode().boundsInRoot.center.y
                compose.onNodeWithContentDescription("Notifications").performClick()
                val notifications = compose.onNode(isSelected() and hasContentDescription("Notifications"))
                assertEquals("Changing toy controls moved the fan", deckY,
                    notifications.fetchSemanticsNode().boundsInRoot.center.y, 1f)
                compose.onNodeWithContentDescription("Battery").performClick()
                compose.runOnIdle { fixture.prefs.putString(PrefKeys.CURRENT_SCREEN, "ambient") }
                val play = compose.onNode(hasText("Play on Glyph") and hasClickAction())
                val playBounds = play.fetchSemanticsNode().boundsInRoot
                val screen = compose.onRoot().captureToImage().asAndroidBitmap()
                val buttonFill = Color(screen.getPixel((playBounds.left + playBounds.width * 0.12f).toInt(), playBounds.center.y.toInt()))
                val pageFill = Color(screen.getPixel(playBounds.left.toInt() / 2, playBounds.center.y.toInt()))
                assertTrue("The light play button needs a distinct fill against the page",
                    (pageFill.luminance() + 0.05f) / (buttonFill.luminance() + 0.05f) >= 3f)
                compose.onNode(isDialog()).assertDoesNotExist()
                assertFalse(fixture.prefs.getBoolean(PrefKeys.DISABLED_TOYS_EXPLAINED, false))
                val rotation = compose.onNodeWithContentDescription("Active")
                rotation.assertIsOn().performClick()
                compose.onNodeWithText("Dismiss").performClick()
                assertTrue(fixture.prefs.getBoolean(PrefKeys.DISABLED_TOYS_EXPLAINED, false))
                rotation.assertIsOff()
                assertEquals("ambient", fixture.prefs.getString(PrefKeys.CURRENT_SCREEN, ""))
                val page = compose.onRoot().fetchSemanticsNode().boundsInRoot
                val orderDialog = compose.onNode(isDialog())
                fun openOrderDialog() {
                    val press = with(compose.density) { Offset(36.dp.toPx(), (-34).dp.toPx()) }
                    val card = selectedCard.fetchSemanticsNode()
                    val expected = card.positionOnScreen + card.boundsInRoot.center - card.boundsInRoot.topLeft + press
                    selectedCard.performTouchInput { longClick(center + press) }
                    edit.assertIsDisplayed()
                    val menu = edit.fetchSemanticsNode()
                    val menuCenter = menu.positionOnScreen + menu.boundsInRoot.center - menu.boundsInRoot.topLeft
                    assertTrue("The Edit order menu did not follow the off-center long press: $expected vs $menuCenter",
                        (expected - menuCenter).getDistance() <= with(compose.density) { 2.dp.toPx() })
                    compose.onNodeWithText("Save order").assertDoesNotExist()
                    edit.performClick()
                }
                openOrderDialog()
                val dialogBounds = orderDialog.fetchSemanticsNode().boundsInRoot
                assertTrue("The order dialog should use most of the screen width", dialogBounds.width > page.width * 0.85f)
                assertTrue("The order dialog should use most of the screen height", dialogBounds.height > page.height * 0.60f)
                val batteryHandle = compose.onNodeWithContentDescription("Reorder Battery")
                val firstHandle = compose.onNodeWithContentDescription("Reorder Ambient (background)")
                val handle = batteryHandle.fetchSemanticsNode().boundsInRoot
                val labelBounds = compose.onNodeWithText("5. Battery").fetchSemanticsNode().boundsInRoot
                val dialogImage = orderDialog.captureToImage().asAndroidBitmap()
                var darkPixels = 0
                var litPixels = 0
                val sampleHeight = handle.height * 0.25f
                for (y in (handle.center.y - dialogBounds.top - sampleHeight).toInt() until
                    (handle.center.y - dialogBounds.top + sampleHeight).toInt()) {
                    for (x in (handle.right - dialogBounds.left).toInt() until (labelBounds.left - dialogBounds.left).toInt()) {
                        val pixel = dialogImage.getPixel(x, y)
                        if ((pixel shr 16 and 255) < 30 && (pixel shr 8 and 255) < 30 && (pixel and 255) < 30) darkPixels++
                        if ((pixel shr 16 and 255) > 235 && (pixel shr 8 and 255) > 235 && (pixel and 255) > 235) litPixels++
                    }
                }
                assertTrue("Missing rendered Glyph preview between handle and name", darkPixels > 10 && litPixels > 10)
                batteryHandle.performTouchInput { click() }
                firstHandle.performTouchInput { click() }
                compose.onNodeWithText("Save order").assertIsNotEnabled()
                fun dragBatteryToFirst() {
                    val distance = firstHandle.fetchSemanticsNode().boundsInRoot.center.y -
                        batteryHandle.fetchSemanticsNode().boundsInRoot.center.y
                    batteryHandle.performTouchInput {
                        swipe(center, center + Offset(0f, distance - height / 4f), durationMillis = 600)
                    }
                }
                val originalOrder = fixture.prefs.getString(PrefKeys.SCREEN_ORDER, "")
                dragBatteryToFirst()
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(originalOrder, fixture.prefs.getString(PrefKeys.SCREEN_ORDER, ""))
                openOrderDialog()
                dragBatteryToFirst()
                compose.onNodeWithText("Save order").performClick()
                assertEquals("battery", fixture.prefs.getString(PrefKeys.SCREEN_ORDER, "").substringBefore(','))
                selectedCard.assertIsDisplayed()
            }
        } finally {
            activity.close()
        }
    }

    private fun checkDisabledFlow(name: String, fixture: TestHarness, lucent: Boolean, restart: (Boolean) -> Unit) {
        fun card(title: String) = hasClickAction() and (if (lucent) hasContentDescription(title) else hasText(title))
        fun setHotspot(enabled: Boolean) = compose.onNodeWithContentDescription(
            if (lucent) "Active" else if (enabled) "Enable Hotspot" else "Disable Hotspot",
        ).performClick()
        fun capture(suffix: String, dialog: Boolean = false) {
            val bitmap = (if (dialog) compose.onNode(isDialog()) else compose.onRoot()).captureToImage().asAndroidBitmap()
            val file = File("build/reports/selector/$name-$suffix.png")
            file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        // Upgrade: Flashlight was already disabled before this version was opened.
        val dismiss = compose.onNodeWithText("Dismiss")
        dismiss.assertIsDisplayed()
        compose.onAllNodes(hasAnyAncestor(isDialog()) and hasClickAction()).assertCountEquals(1)
        capture("explanation", dialog = true)
        restart(true)
        dismiss.assertIsDisplayed().performClick()
        restart(false)
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(isSelected() and card("Hotspot")).assertIsDisplayed()
        compose.runOnIdle { fixture.prefs.putString(PrefKeys.CURRENT_SCREEN, "airplane") }
        setHotspot(false)
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(false, fixture.prefs.getBoolean(PrefKeys.screenEnabled("hotspot"), true))

        restart(false)
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(isSelected() and card("Airplane mode")).assertIsDisplayed()
        compose.onNode(card("Flashlight")).assertDoesNotExist()
        compose.onNode(card("Hotspot")).assertDoesNotExist()
        compose.onNode(card("Now Playing")).performClick()
        compose.onNode(isSelected() and card("Now Playing")).assertIsDisplayed()
        compose.onNode(card("Request a toy")).performClick()
        compose.onNodeWithText("Send request").assertIsDisplayed()
        compose.onNode(card("Disabled toys")).performClick()
        compose.onNodeWithText("Play on Glyph").assertDoesNotExist()
        compose.onNodeWithContentDescription("Active").assertDoesNotExist()
        capture("card")
        compose.onNodeWithText("Toy settings").performClick()
        restart(true)
        val dialog = compose.onNode(isDialog())
        val inDialog = hasAnyAncestor(isDialog())
        val flashlight = compose.onNode(inDialog and hasText("Flashlight"))
        val hotspot = compose.onNode(inDialog and hasText("Hotspot"))
        assertTrue(flashlight.fetchSemanticsNode().boundsInRoot.center.y < hotspot.fetchSemanticsNode().boundsInRoot.center.y)
        // Inspect only the inside of each 36dp Glyph disc to the left of the row label.
        // A label and an empty black preview would otherwise pass every dialog interaction.
        compose.waitUntil(10_000) {
            val bitmap = dialog.captureToImage().asAndroidBitmap()
            val origin = dialog.fetchSemanticsNode().boundsInRoot.topLeft
            val first = flashlight.fetchSemanticsNode().boundsInRoot
            val second = hotspot.fetchSemanticsNode().boundsInRoot
            val cx = (first.left - origin.x - with(compose.density) { 30.dp.toPx() }).toInt()
            val y1 = (first.center.y - origin.y).toInt()
            val y2 = (second.center.y - origin.y).toInt()
            val radius = with(compose.density) { 16.dp.roundToPx() }
            var litFirst = false
            var litSecond = false
            var different = false
            for (dy in -radius..radius) for (dx in -radius..radius) {
                if (dx * dx + dy * dy >= radius * radius) continue
                val a = (bitmap.getPixel(cx + dx, y1 + dy) and 255) > 160
                val b = (bitmap.getPixel(cx + dx, y2 + dy) and 255) > 160
                litFirst = litFirst || a
                litSecond = litSecond || b
                different = different || a != b
                if (different && litFirst && litSecond) return@waitUntil true
            }
            false
        }
        capture("list", dialog = true)
        compose.onNodeWithContentDescription("Enable Flashlight").performClick()
        flashlight.assertDoesNotExist()
        compose.onNodeWithContentDescription("Enable Hotspot").performClick()
        dialog.assertDoesNotExist()
        compose.onNode(card("Disabled toys")).assertDoesNotExist()
        compose.onNode(isSelected() and card("Hotspot")).assertIsDisplayed()
        compose.onNode(card("Flashlight")).assertIsDisplayed()
        assertEquals(true, fixture.prefs.getBoolean(PrefKeys.screenEnabled("hotspot"), false))
        assertEquals("airplane", fixture.prefs.getString(PrefKeys.CURRENT_SCREEN, ""))

        compose.runOnIdle {
            SCREEN_DISPLAY_NAMES.keys.filterNot { it == "hotspot" }.forEach {
                fixture.prefs.putBoolean(PrefKeys.screenEnabled(it), false)
            }
        }
        setHotspot(false)
        assertEquals("The last active toy must stay enabled", true,
            fixture.prefs.getBoolean(PrefKeys.screenEnabled("hotspot"), false))
    }

    @Composable
    private fun RenderTheme(fontScale: Float, content: @Composable () -> Unit) {
        GlyphWorksTheme {
            val deviceFont = remember {
                System.getProperty("selectorHeadlineFont")?.let { FontFamily(Font(File(it))) }
            }
            val base = MaterialTheme.typography
            val typography = if (deviceFont == null) base else base.copy(
                displaySmall = base.displaySmall.copy(fontFamily = deviceFont),
                headlineLarge = base.headlineLarge.copy(fontFamily = deviceFont),
                headlineMedium = base.headlineMedium.copy(fontFamily = deviceFont),
                headlineSmall = base.headlineSmall.copy(fontFamily = deviceFont),
                titleLarge = base.titleLarge.copy(fontFamily = deviceFont),
            )
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme(typography = typography, content = content)
            }
        }
    }
}
