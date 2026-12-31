package space.linuxct.glyphworks.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ai.ChatStore
import space.linuxct.glyphworks.ai.GlyphAiSession
import space.linuxct.glyphworks.ai.ReadAnswer
import space.linuxct.glyphworks.ai.liveChatIds
import space.linuxct.glyphworks.ai.readAttachment
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.ai.ChatMessage
import space.linuxct.glyphworks.core.ai.ChatRole
import space.linuxct.glyphworks.core.ai.ChatToolNote
import space.linuxct.glyphworks.core.ai.ChatTranscript
import space.linuxct.glyphworks.core.ai.ToyAiTools
import space.linuxct.glyphworks.resetCoreAfterTest
import space.linuxct.glyphworks.ui.design.GlyphAiChatSheet
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.editor.ToyEditorState
import space.linuxct.glyphworks.toyengine.ui.EditorHolder
import space.linuxct.glyphworks.toyengine.ui.ToyEditorScreen
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w420dp-h933dp-night-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToyAssistantUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    // Robolectric replaces the Application and filesDir between tests, but not process singletons.
    @Before @After fun resetSession() {
        val type = GlyphAiSession::class.java
        val instance = type.getDeclaredField("instance").apply { isAccessible = true }
        val session = instance.get(null) ?: return
        val scope = type.getDeclaredField("scope").apply { isAccessible = true }
        (scope.get(session) as CoroutineScope).cancel()
        instance.set(null, null)
    }

    @Test fun finderPreservesTheQuestionOnFailureAndOnlyReturnsAConfirmedSuggestion() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val message = "How loud is my alarm?"
        val requests = mutableListOf<String>()
        val picked = mutableListOf<String>()
        val selected = "android.media.AudioManager.getStreamVolume(4)"
        val open = mutableStateOf(false)
        try {
            activity.get().setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    androidx.compose.material3.TextButton(onClick = { open.value = true }) { androidx.compose.material3.Text("Ask assistant") }
                    if (open.value) ReadQuestionDialog("alarm", { text ->
                        requests.add(text)
                        if (requests.size == 1) ReadAnswer.Failed else ReadAnswer.Selected(selected)
                    }, onDismiss = { error("Unexpected dismissal") }, onSelected = { picked.add(it) })
                }
            }
            compose.onNodeWithText("Ask assistant").performClick()
            val field = compose.onNodeWithTag("reading-question")
            field.assertTextContains("alarm").performTextReplacement(message)
            capture("find-reading", compose.onNode(isDialog()))
            assertTrue(requests.isEmpty())
            compose.onNodeWithTag("find-reading").performClick()
            awaitText(activity.get().getString(R.string.ai_retry))
            assertTrue(picked.isEmpty())
            field.assertTextContains(message)
            compose.onNodeWithTag("find-reading").performClick()
            compose.waitForIdle()
            assertEquals(listOf(message, message), requests)
            assertEquals(listOf(selected), picked)
        } finally {
            activity.close()
        }
    }

    @Test fun cancellingAnInflightLookupNeverInsertsALateAnswer() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val answer = CompletableDeferred<ReadAnswer>()
        val selected = mutableListOf<String>()
        val open = mutableStateOf(false)
        try {
            activity.get().setContent {
                MaterialTheme {
                    androidx.compose.material3.TextButton(onClick = { open.value = true }) { androidx.compose.material3.Text("Ask assistant") }
                    if (open.value) ReadQuestionDialog("Wi-Fi", { answer.await() }, { open.value = false }, { selected.add(it) })
                }
            }
            compose.onNodeWithText("Ask assistant").performClick()
            compose.onNodeWithTag("find-reading").performClick()
            awaitText(activity.get().getString(R.string.ai_read_working))
            compose.onNodeWithText(activity.get().getString(R.string.ai_cancel)).performClick()
            compose.onNode(isDialog()).assertDoesNotExist()
            answer.complete(ReadAnswer.Selected("wifi.bars"))
            compose.waitForIdle()
            assertTrue(selected.isEmpty())
        } finally {
            activity.close()
        }
    }

    @Test fun chatButtonOpensTheDisclosureBeforeConnecting() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val id = ToyStore.newId()
        val holder = EditorHolder(ToyEditorState(Toy(code = "def on_start():\n p=poly((6,3),(3,8),(9,8),(6,3))")))
        try {
            activity.get().setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    ToyEditorScreen(holder, "Triangle", onClose = {}, toyId = id, onShow = {})
                }
            }
            compose.onNodeWithTag("assistant-action").assertIsDisplayed()
            val play = compose.onNodeWithTag("show-on-matrix").getUnclippedBoundsInRoot()
            val assistant = compose.onNodeWithContentDescription(app.getString(R.string.ai_toy_action))
                .getUnclippedBoundsInRoot()
            val eye = compose.onNodeWithContentDescription(app.getString(R.string.editor_preview_hide))
                .getUnclippedBoundsInRoot()
            assertEquals(play.top, assistant.top)
            assertEquals(eye.top, assistant.top)
            assertTrue(play.right <= eye.left && eye.right <= assistant.left)
            capture("builder", compose.onRoot())
            compose.onNodeWithTag("assistant-action").performClick()
            compose.onNodeWithText(app.getString(R.string.ai_consent_title)).assertIsDisplayed()
            compose.onNodeWithText(app.getString(R.string.ai_consent_decline)).performClick()
            compose.onNodeWithTag("assistant-action").assertIsDisplayed()
        } finally {
            activity.pause().stop().destroy()
        }
    }

    @Test
    @Config(qualifiers = "en-w320dp-h520dp-notnight-xhdpi", fontScale = 1.8f)
    fun disclosureAndSignInActionsFitOnASmallPhone() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val holder = EditorHolder(ToyEditorState(Toy(code = "def on_start():\n p=point(3,4)")))
        val id = ToyStore.newId()
        try {
            activity.get().setContent {
                MaterialTheme {
                    ToyEditorScreen(holder, "Dot", onClose = {}, toyId = id)
                }
            }
            compose.onNodeWithTag("assistant-action").performClick()
            compose.onNodeWithText(app.getString(R.string.ai_consent_body)).assertIsDisplayed()
            capture("consent-start", compose.onNode(isDialog()))
            compose.onNodeWithText(app.getString(R.string.ai_consent_storage)).performScrollTo().assertIsDisplayed()
            val accept = compose.onNodeWithText(app.getString(R.string.ai_consent_accept))
            accept.performScrollTo().assertIsDisplayed()
            for (idRes in listOf(R.string.ai_consent_accept, R.string.ai_consent_decline)) {
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(app.getString(idRes), useUnmergedTree = true)
                    .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertEquals("Each action should fit on its own line", 1, layouts.single().lineCount)
            }
            capture("consent-actions", compose.onNode(isDialog()))
            accept.performClick()
            awaitText(app.getString(R.string.ai_sign_in))
            compose.onAllNodes(isDialog()).assertCountEquals(1)
            compose.onNodeWithText(app.getString(R.string.ai_sign_in)).performScrollTo().assertIsDisplayed()
            capture("sign-in", compose.onNode(isDialog()))
            compose.onNodeWithText(app.getString(R.string.tut_close)).performClick()
            compose.onNodeWithTag("assistant-action").assertIsDisplayed()
        } finally {
            activity.close()
        }
    }

    @Test
    @Config(qualifiers = "en-w320dp-h460dp-notnight-xhdpi", fontScale = 1.6f)
    fun smallChatStartsAtTheFirstPromptAndKeepsDraftAndPhotosReachable() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val id = FeedIds.toy(ToyStore.newId())
        val toy = Toy(code = "def on_start():\n p=point(3,4)")
        try {
            activity.get().setContent {
                MaterialTheme { GlyphAiChatSheet(id, toy, onDismiss = {}) }
            }
            val title = app.getString(R.string.ai_toy_empty_title)
            awaitText(title)
            compose.onNodeWithText(title).assertIsDisplayed()
            capture("chat-start", compose.onNode(isDialog()))
            val suggestion = app.getString(R.string.ai_toy_example_help)
            compose.onNodeWithText(suggestion).performScrollTo().assertIsDisplayed().performClick()
            val input = compose.onNode(hasSetTextAction()).assertTextContains(suggestion)
            val draft = "$suggestion\nExplain how to move the dot.\nHow can I change its speed?"
            input.performTextReplacement(draft)
            val session = GlyphAiSession.of(app)
            val file = File(app.cacheDir, "photo.png")
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            val colors = listOf(Color.WHITE, Color.DKGRAY, Color.LTGRAY, Color.BLACK)
            colors.forEachIndexed { index, color ->
                bitmap.eraseColor(color)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                session.attached(checkNotNull(readAttachment(app, Uri.fromFile(file), index.toLong())))
            }
            val attach = compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_attach))
            attach.assertIsNotEnabled()
            val photo = compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_remove_photo, 4))
                .assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            assertTrue(photo.getUnclippedBoundsInRoot().bottom <= input.getUnclippedBoundsInRoot().top)
            input.assertIsDisplayed().assertTextContains(draft)
            compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_send)).assertIsDisplayed().assertIsEnabled()
            capture("chat-photos", compose.onNode(isDialog()))
            photo.performClick()
            attach.assertIsEnabled()
            assertEquals(listOf(0L, 1L, 2L), session.chat.value.attachments.map { it.id })
            input.assertTextContains(draft)
        } finally {
            activity.close()
        }
    }

    @Test
    @Config(qualifiers = "en-w360dp-h580dp-night-xhdpi", fontScale = 1.5f)
    fun cancelResetPreservesTheDraftAndHistoryWithoutASecondDialog() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val toyId = ToyStore.newId()
        val id = FeedIds.toy(toyId)
        val reply = "Review Toy data access, then try changing the media volume."
        val draft = "Can it show a bar instead?"
        val toy = Toy(code = "def on_tick():\n show_number(system_read(\"android.media.AudioManager.getStreamVolume(3)\",-1),0)")
        try {
            Core.init(app)
            assertTrue(Core.toyStore.save(toyId, "Media volume", toy))
            val store = ChatStore(app) { liveChatIds(Core.designStore, Core.toyStore) }
            assertTrue(store.save(ChatTranscript(designId = id, messages = listOf(
                ChatMessage(role = ChatRole.ASSISTANT, text = reply, atMs = 1L, tools = listOf(
                    ChatToolNote(name = ToyAiTools.ANDROID, ok = true),
                    ChatToolNote(name = ToyAiTools.CHECK, ok = true),
                    ChatToolNote(name = ToyAiTools.APPLY, ok = true, changedDesign = true),
                )),
            ))))
            // AndroidViewModelFactory can retain an earlier test's Application. Open the
            // process session with the same filesDir as the saved toy, before composing.
            val chat = GlyphAiSession.of(app).chat
            val open = mutableStateOf(true)
            activity.get().setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    GlyphAiChatSheet(id, toy, open = open.value, onDismiss = { open.value = false })
                }
            }
            awaitText(reply)
            assertEquals(id, chat.value.designId)
            compose.onNodeWithText(reply).assertIsDisplayed()
            compose.onNodeWithText(app.getString(R.string.ai_toy_android)).assertIsDisplayed()
            capture("android-reads", compose.onNode(isDialog()))
            compose.onNode(hasSetTextAction()).performTextInput(draft)
            compose.onNodeWithContentDescription(app.getString(R.string.tut_close)).performClick()
            compose.onNode(isDialog()).assertDoesNotExist()
            compose.runOnIdle { open.value = true }
            compose.onNode(hasSetTextAction()).assertTextContains(draft)
            fun askToReset() {
                compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_menu)).performClick()
                compose.onNodeWithText(app.getString(R.string.ai_chat_reset)).performClick()
                compose.onNodeWithText(app.getString(R.string.ai_chat_reset_title)).assertIsDisplayed()
                compose.onAllNodes(isDialog()).assertCountEquals(1)
            }
            askToReset()
            compose.onNodeWithText(app.getString(R.string.ai_chat_reset_confirm)).performScrollTo().assertIsDisplayed()
            capture("reset", WindowInspector.getGlobalWindowViews().last { it.isShown }.captureMenuPixels())
            compose.onNodeWithText(app.getString(R.string.ai_cancel)).performClick()
            compose.onNode(hasSetTextAction()).assertTextContains(draft)
            compose.onNodeWithText(reply).assertIsDisplayed()
            askToReset()
            compose.onNodeWithText(app.getString(R.string.ai_chat_reset_confirm)).performClick()
            compose.onNodeWithText(reply).assertDoesNotExist()
            compose.onNodeWithText(app.getString(R.string.ai_toy_empty_title)).assertIsDisplayed()
        } finally {
            activity.close()
            resetCoreAfterTest()
        }
    }

    @Test fun suggestionsAreEditableAndTheToyCanBeTriedInsideChat() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = activity.get().application
        val id = FeedIds.toy(ToyStore.newId())
        val toy = Toy(code = "def on_start():\n p=poly((6,3),(3,8),(9,8),(6,3))")
        try {
            activity.get().setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    GlyphAiChatSheet(id, toy, onDismiss = {})
                }
            }
            val title = app.getString(R.string.ai_toy_empty_title)
            awaitText(title)
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithTag("toy-corner-preview").assertIsDisplayed()
            compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_send)).assertIsNotEnabled()
            capture("chat", compose.onNode(isDialog()))
            val suggestion = app.getString(R.string.ai_toy_example_moon)
            compose.onNodeWithText(suggestion).performClick()
            compose.onNode(hasSetTextAction()).assertTextContains(suggestion)
            compose.onNodeWithContentDescription(app.getString(R.string.ai_chat_send)).assertIsEnabled()
            compose.onNodeWithTag("toy-corner-preview").performClick()
            compose.onNodeWithTag("toy-preview-dialog").assertIsDisplayed()
        } finally {
            activity.pause().stop().destroy()
        }
    }

    // Transcript restoration and consent persistence switch from IO back to the main looper.
    private fun awaitText(text: String) {
        compose.waitUntil(5000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS)
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun capture(name: String, node: SemanticsNodeInteraction) =
        capture(name, node.captureToImage().asAndroidBitmap())

    private fun capture(name: String, bitmap: Bitmap) {
        val dir = System.getenv("TOY_ASSISTANT_REVIEW")?.let(::File) ?: File("build/reports/assistant")
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
