package space.linuxct.glyphworks.ai

import android.app.Application
import android.content.ContextWrapper
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.core.ai.*

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ToyReadFinderTest {
    private val app = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getSystemService(name: String): Any = error("Lookup requested live data: $name")
    }
    private val prefs = FakePrefs()
    private val question = "How loud is my alarm?"

    private fun ask(reply: (ChatRequest) -> ChatStreamResult): ReadAnswer = runBlocking {
        findToyReading(app, object : GlyphChatClient {
            override suspend fun respond(request: ChatRequest, onTextDelta: ((String) -> Unit)?) = reply(request)
        }, prefs, question)
    }

    private fun call(name: String, args: String) = ChatStreamResult.Ok(ChatResponse("out", null,
        listOf(ChatFunctionCall("id-$name", name, args))))
    private fun select(key: String) = call(ToyAiTools.SELECT, buildJsonObject { put("key", key) }.toString())
    private fun done(text: String) = ChatStreamResult.Ok(ChatResponse("out", text, emptyList()))

    @Test fun lookupFindsTheAlarmArgumentWithoutExposingTheToyOrEditTools() {
        var round = 0
        val answer = ask { request ->
            val names = request.tools.map { it.jsonObject.getValue("name").jsonPrimitive.content }
            assertEquals(setOf(ToyAiTools.ANDROID, ToyAiTools.SELECT), names.toSet())
            when (round++) {
                0 -> {
                    assertEquals(listOf(ChatMessageItem.user(question)), request.input)
                    call(ToyAiTools.ANDROID, """{"prefix":"","filter":"alarm volume"}""")
                }
                1 -> {
                    val payload = (request.input.last() as ChatFunctionCallOutputItem).output
                    val member = Json.parseToJsonElement(payload).jsonObject.getValue("members").jsonArray.first().jsonObject
                    val alarm = member.getValue("arguments").jsonObject.entries.single { it.value.jsonPrimitive.content == "Alarm" }
                    select("${member.getValue("key").jsonPrimitive.content}(${alarm.key})")
                }
                else -> done("Review your selection.")
            }
        }
        assertEquals("android.media.AudioManager.getStreamVolume(4)", (answer as ReadAnswer.Selected).key)
    }

    @Test fun acceptsAFieldAChainAndADerivedReadingButNeverParsesFreeTextAsAKey() {
        for (key in listOf("android.os.Build.MODEL", "android.telephony.TelephonyManager.getSignalStrength.getLevel", "weather.temperature_c")) {
            val answer = ask { if (it.input.size == 1) select(key) else done("OK") }
            assertEquals(key, (answer as ReadAnswer.Selected).key)
        }
        for (key in listOf("android.os.Build.NOT_REAL", "android.media.AudioManager.setStreamVolume(3)",
            "android.media.AudioManager.getStreamVolume", "android.telephony.TelephonyManager.getSignalStrength", "weather.secret")) {
            val answer = ask { if (it.input.size == 1) select(key) else done("android.os.Build.MODEL") }
            assertTrue(key, answer is ReadAnswer.NoMatch)
        }
    }

    @Test fun failedTurnDoesNotExposeAnIntermediateChoice() {
        val answer = ask { if (it.input.size == 1) select("wifi.bars") else throw java.io.IOException("offline") }
        assertEquals(ReadAnswer.Failed, answer)
    }
}
