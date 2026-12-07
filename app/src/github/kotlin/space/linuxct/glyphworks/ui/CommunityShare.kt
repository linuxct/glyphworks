package space.linuxct.glyphworks.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.community.CaptchaGate
import space.linuxct.glyphworks.community.CommunityConfig
import space.linuxct.glyphworks.community.CommunityController
import space.linuxct.glyphworks.community.CommunityKind
import space.linuxct.glyphworks.community.GalleryToy
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.community.ShareRequest

/**
 * Confirms, then shares. Kept apart from the production entry so tests can supply the controller and
 * stand in for the Turnstile web view.
 */
@Composable
internal fun ShareDialogs(
    request: ShareRequest,
    controller: CommunityController,
    gate: CaptchaGate,
    config: CommunityConfig,
    onDone: () -> Unit,
    /** False when the screen showing this already shows the check for every action. */
    showCaptcha: Boolean = true,
    replace: GalleryToy? = null,
    captchaDialog: @Composable (siteKey: String, baseUrl: String, onResult: (String?) -> Unit) -> Unit = { k, u, r -> TurnstileDialog(k, u, r) },
) {
    val context = LocalContext.current
    val say = controller.message
    // already shared once under this name? then replacing it is the better offer than a second copy
    var existing by remember(request, replace) { mutableStateOf(replace) }
    LaunchedEffect(request, replace) { if (replace == null) existing = controller.sharedByMe(request.title, request.kind) }
    LaunchedEffect(say) {
        say?.let {
            Toast.makeText(context, context.getString(it.res, *it.args.toTypedArray()), Toast.LENGTH_LONG).show()
            controller.message = null
            onDone()
        }
    }
    if (!controller.configured) {
        CommunityAlertDialog(
            onDismissRequest = onDone,
            text = { Text(stringResource(R.string.community_not_configured)) },
            confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.toy_ok)) } },
        )
        return
    }
    if (!showCaptcha || gate.pending == null) CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onDone() },
        title = { Text(stringResource(R.string.community_share_confirm_title, request.title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (request.kind == CommunityKind.ANIMATION) R.string.community_kind_animation else R.string.community_kind_toy), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.community_share_hint), style = MaterialTheme.typography.bodyMedium)
                existing?.let { old ->
                    if (replace == null) Text(stringResource(R.string.community_update_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("share-update-hint"))
                    Text(stringResource(R.string.community_replace_review, old.title), style = MaterialTheme.typography.bodyMedium)
                }
                Text(ToyBudget.measure(request.toy).label, style = MaterialTheme.typography.labelMedium)
                request.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("share-note")) }
            }
        },
        confirmButton = {
          Row {
            existing?.let { old ->
                TextButton(onClick = { controller.updateMine(old, request.title, request.toy) }, enabled = !controller.busy, modifier = Modifier.testTag("share-update")) {
                    Text(stringResource(R.string.community_update))
                }
            }
            if (replace == null) TextButton(onClick = { controller.shareToy(request.title, request.toy, request.kind) }, enabled = !controller.busy, modifier = Modifier.testTag("share-confirm")) {
                Text(stringResource(if (existing != null) R.string.community_share_new else R.string.community_share))
            }
          }
        },
        dismissButton = { TextButton(onClick = onDone, enabled = !controller.busy, modifier = Modifier.testTag("share-cancel")) { Text(stringResource(R.string.community_cancel)) } },
    )
    if (showCaptcha) gate.pending?.let { captchaDialog(config.turnstileSiteKey, config.baseUrl) { gate.answer(it) } }
}
