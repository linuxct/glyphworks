package space.linuxct.glyphworks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.ai.AiGate
import space.linuxct.glyphworks.ai.ReadAnswer
import space.linuxct.glyphworks.ai.aiGate
import space.linuxct.glyphworks.ui.design.GlyphAiConsentDialog
import space.linuxct.glyphworks.ui.design.GlyphAiSignInDialog
import space.linuxct.glyphworks.ui.design.glyphAiViewModel
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog

@Composable
internal fun ReadAssistantAction(query: String, onSelected: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val ask = { focus.clearFocus(); open = true }
    val label = stringResource(R.string.ai_read_action)
    val action = Modifier.testTag("ask-reading")
    if (LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 340) {
        IconButton(onClick = ask, modifier = action) { Icon(Icons.Outlined.ChatBubbleOutline, label) }
    } else {
        TextButton(onClick = ask, modifier = action) {
            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(18.dp))
            Text(label, Modifier.padding(start = 8.dp))
        }
    }
    if (!open) return
    val ai = glyphAiViewModel()
    val auth by ai.state.collectAsStateWithLifecycle()
    val close = { open = false }
    when (aiGate(auth.consented, auth.signedIn)) {
        AiGate.CONSENT -> GlyphAiConsentDialog(onAccept = ai::acceptConsent, onDismiss = close)
        AiGate.SIGN_IN -> GlyphAiSignInDialog(forToy = true, onDismiss = close)
        AiGate.CHAT -> ReadQuestionDialog(
            initial = query,
            find = ai::findReading,
            onDismiss = close,
            onSelected = { open = false; onSelected(it) },
        )
    }
}

@Composable
internal fun ReadQuestionDialog(
    initial: String,
    find: suspend (String) -> ReadAnswer,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.ai_read_error)
    val none = stringResource(R.string.ai_read_none)
    if (pending) LaunchedEffect(Unit) {
        val result = find(text.trim())
        pending = false
        when (result) {
            is ReadAnswer.Selected -> onSelected(result.key)
            is ReadAnswer.NoMatch -> error = result.explanation.ifBlank { none }
            ReadAnswer.Failed -> error = failed
        }
    }
    GlyphAlertDialog(
        onDismissRequest = onDismiss,
        modifier = settingsDialogModifier,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(R.string.ai_read_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = null }, readOnly = pending,
                    label = { Text(stringResource(R.string.ai_read_question)) },
                    placeholder = { Text(stringResource(R.string.ai_read_example)) },
                    minLines = 2, maxLines = 5,
                    modifier = Modifier.fillMaxWidth().testTag("reading-question"),
                )
                if (pending) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.ai_read_working), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                } else if (error != null) {
                    Text(error.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                } else {
                    Text(stringResource(R.string.ai_read_notice), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            if (!pending) Button(onClick = { pending = true }, enabled = text.isNotBlank(), modifier = Modifier.testTag("find-reading")) {
                Text(stringResource(if (error == null) R.string.ai_read_find else R.string.ai_retry))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ai_cancel)) } },
    )
}
