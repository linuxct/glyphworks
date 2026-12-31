package space.linuxct.glyphworks.ai

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.core.ai.ChatMessageItem
import space.linuxct.glyphworks.core.ai.GlyphAiOrchestrator
import space.linuxct.glyphworks.core.ai.GlyphChatClient
import space.linuxct.glyphworks.core.ai.GlyphToolContext
import space.linuxct.glyphworks.core.ai.ToyAiTools
import space.linuxct.glyphworks.core.ai.aiMaxRounds
import space.linuxct.glyphworks.core.ai.aiModel
import space.linuxct.glyphworks.core.ai.aiReasoningEffort
import space.linuxct.glyphworks.toyengine.AndroidReadIndex
import space.linuxct.glyphworks.toyengine.AndroidToyRead
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyDesignBridge
import space.linuxct.glyphworks.toyengine.phoneReadings

internal fun toyAiTools(app: Context, toy: Toy) = ToyAiTools(
    toy, search = { AndroidReadIndex.load(app).search(it) }, discover = { AndroidToyRead.members(app, it) },
)

internal sealed interface ReadAnswer {
    class Selected(val key: String) : ReadAnswer
    class NoMatch(val explanation: String) : ReadAnswer
    data object Failed : ReadAnswer
}

private val instructions by lazy {
    """
    Find one supported scalar reading for the requested value. This picker cannot run code, query
    live values, grant permissions or edit a toy. Prefer an actual Android API for a platform value.
    Use ${ToyAiTools.ANDROID} to discover it: prefix="" and filter="media volume" searches by task;
    use a fully qualified class or getter prefix and a member substring to browse other APIs.
    Check the type, units and hint. If takes_int, append a fixed integer in parentheses to the key,
    using the arguments map (e.g. Media is 3). If continues, search again with the resulting key as
    prefix. Choose a final number, text or boolean, not an object, setter or constant identifying
    the property instead of its actual value. Never invent a path or substitute a different quantity.
    For a derived or non-Android value these are GlyphWorks keys, not Android namespaces:
    ${phoneReadings.entries.joinToString("\n") { (key, reading) -> "$key: ${reading.title}. ${reading.detail}" }}
    Call ${ToyAiTools.SELECT} with the complete key once you find a match. Correct any validation
    errors. After acceptance reply briefly. If there is no suitable read, do not select anything;
    explain the limit or ask for clarification in one plain-text sentence in the user's language.
    """.trimIndent()
}

/** No transcript or editor bridge. Only a successful tool result can prefill the local draft. */
internal suspend fun findToyReading(app: Context, client: GlyphChatClient, prefs: Prefs, question: String): ReadAnswer {
    val scratch = Toy()
    var selected: String? = null
    val result = GlyphAiOrchestrator(
        client = client,
        tools = toyAiTools(app, scratch).pickerTools { selected = it },
        model = prefs.aiModel(),
        maxRounds = prefs.aiMaxRounds(),
        reasoningEffort = prefs.aiReasoningEffort().wire,
    ).runTurn(
        instructions = instructions,
        history = emptyList(),
        message = ChatMessageItem.user(question),
        context = GlyphToolContext(design = ToyDesignBridge.toDesign(scratch, "art"), toy = scratch),
    )
    currentCoroutineContext().ensureActive()
    return when (result) {
        is GlyphAiOrchestrator.TurnResult.Failure -> ReadAnswer.Failed
        is GlyphAiOrchestrator.TurnResult.Success -> selected?.let { ReadAnswer.Selected(it) }
            ?: ReadAnswer.NoMatch(result.text.take(500))
    }
}
