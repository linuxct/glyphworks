package space.linuxct.glyphworks.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ai.AiGate
import space.linuxct.glyphworks.ai.GlyphApplyResult
import space.linuxct.glyphworks.ai.GlyphEditorBridge
import space.linuxct.glyphworks.ai.ToyEditorBridge
import space.linuxct.glyphworks.ai.aiGate
import space.linuxct.glyphworks.core.ai.GlyphToolContext
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ui.EditorHolder
import space.linuxct.glyphworks.ui.design.EditorState
import space.linuxct.glyphworks.ui.design.GlyphAiChatSheet
import space.linuxct.glyphworks.ui.design.LocalDemoTargets
import space.linuxct.glyphworks.ui.design.GlyphAiConsentDialog
import space.linuxct.glyphworks.ui.design.GlyphAiSignInDialog
import space.linuxct.glyphworks.ui.design.glyphAiViewModel

/**
 * The whole assistant in one composable, so `main` never names [GlyphEditorBridge],
 * [GlyphApplyResult], [AiGate] or [GlyphToolContext]. It fits in the app bar's `Row`
 * because `MotionDialog` renders in its own window. [onEdit] is the editor's ordinary
 * change callback, so an assistant's change gets every guarantee an edit gets.
 */
@Composable
internal fun RowScope.AssistantActionImpl(state: EditorState, onEdit: () -> Unit) {
    // `rememberSaveable`: a sign-in leaves for the browser and comes back minutes later,
    // quite possibly after a rotation.
    var aiOpen by rememberSaveable { mutableStateOf(false) }

    // Registered, not injected: a turn started before a rotation must apply to the editor
    // that exists after it. `clearEditor` is identity-checked for the frame where both do.
    val bridge = remember(state) {
        object : GlyphEditorBridge {
            override fun snapshot(): GlyphToolContext = GlyphToolContext(
                design = state.composed(),
                openVariant = state.codename,
                selectedFrameIndex = state.selectedIndex,
            )

            override fun apply(design: Design): GlyphApplyResult {
                // No `recordUndo`: the way back from a turn is the revert banner, which is
                // what `previous` feeds. See `EditorState.replaceDesign`.
                val previous = state.replaceDesign(design)
                    // Model-facing, not user-facing: it returns as a failed tool result.
                    ?: return GlyphApplyResult.Refused(
                        "The editor could not open that document, so nothing was changed.",
                    )
                onEdit()
                return GlyphApplyResult.Applied(previous)
            }
        }
    }
    AssistantButton(bridge, state.design.id, null, aiOpen, { aiOpen = true }, { aiOpen = false })
}

@Composable
internal fun ToyAssistantAction(
    id: String,
    title: String,
    holder: EditorHolder,
    hasDraft: () -> Boolean,
    open: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val currentTitle by rememberUpdatedState(title)
    val dirty by rememberUpdatedState(hasDraft)
    val bridge = remember(id, holder) { ToyEditorBridge(id, { currentTitle }, holder) { dirty() } }
    val toy = remember(holder, holder.rev) { holder.state.toy }
    AssistantButton(bridge, bridge.chatId, toy, open, onOpen, onDismiss)
}

@Composable
private fun AssistantButton(
    bridge: GlyphEditorBridge,
    chatId: String,
    toy: Toy?,
    open: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (LocalDemoTargets.current != null) {
        // A walkthrough must never register its throwaway document as the live editor.
        IconButton(onClick = {}) { Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null) }
        return
    }
    val ai = glyphAiViewModel()
    val aiState by ai.state.collectAsStateWithLifecycle()
    DisposableEffect(bridge) {
        ai.setEditor(bridge)
        onDispose { ai.clearEditor(bridge) }
    }
    IconButton(onClick = onOpen, modifier = Modifier.testTag("assistant-action")) {
        Icon(
            Icons.Outlined.ChatBubbleOutline,
            contentDescription = stringResource(if (toy != null) R.string.ai_toy_action else R.string.ai_action),
        )
    }
    when (aiGate(consented = aiState.consented, signedIn = aiState.signedIn)) {
        AiGate.CONSENT -> if (open) GlyphAiConsentDialog(onAccept = { ai.acceptConsent() }, onDismiss = onDismiss)
        AiGate.SIGN_IN -> if (open) GlyphAiSignInDialog(forToy = toy != null, onDismiss = onDismiss)
        AiGate.CHAT -> GlyphAiChatSheet(designId = chatId, toy = toy, open = open, onDismiss = onDismiss)
    }
}
