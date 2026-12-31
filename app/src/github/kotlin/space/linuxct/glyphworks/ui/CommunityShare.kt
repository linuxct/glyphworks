package space.linuxct.glyphworks.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.community.CaptchaGate
import space.linuxct.glyphworks.community.CommunityConfig
import space.linuxct.glyphworks.community.CommunityController
import space.linuxct.glyphworks.community.CommunityKind
import space.linuxct.glyphworks.community.GalleryToy
import space.linuxct.glyphworks.community.Outcome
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
    checked: Outcome.Ok<GalleryToy?>? = null,
    captchaDialog: @Composable (siteKey: String, baseUrl: String, onResult: (String?) -> Unit) -> Unit = { k, u, r -> TurnstileDialog(k, u, r) },
) {
    val context = LocalContext.current
    val say = controller.message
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
    var attempt by remember { mutableIntStateOf(0) }
    var lookup by remember(request, checked, attempt) { mutableStateOf<Outcome<GalleryToy?>?>(checked) }
    LaunchedEffect(request, checked, attempt) {
        if (checked == null) lookup = controller.sharedByMe(request.sourceId, request.kind)
    }
    val confirmed = lookup as? Outcome.Ok
    val existing = confirmed?.value
    if (!showCaptcha || gate.pending == null) CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onDone() },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.community_share_confirm_title, request.title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(stringResource(if (request.kind == CommunityKind.ANIMATION) R.string.community_kind_animation else R.string.community_kind_toy), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(R.string.community_share_hint), style = MaterialTheme.typography.bodyMedium)
                when (val status = lookup) {
                    null -> Text(stringResource(R.string.community_checking_submissions))
                    is Outcome.Failed -> {
                        Text(stringResource(controller.failureText(status).res), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.community_retry)) }
                    }
                    is Outcome.Ok -> existing?.let { old ->
                        Text(stringResource(R.string.community_replace_review, old.title), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(ToyBudget.measure(request.toy).label, style = MaterialTheme.typography.labelMedium)
                request.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("share-note")) }
            }
        },
        confirmButton = {
            if (existing != null) {
                TextButton(onClick = { controller.updateMine(existing, request.title, request.toy, request.sourceId) }, enabled = !controller.busy, modifier = Modifier.testTag("share-update")) {
                    Text(stringResource(R.string.community_update))
                }
            } else {
                TextButton(onClick = { controller.shareToy(request.title, request.toy, request.sourceId, request.kind) }, enabled = confirmed != null && !controller.busy, modifier = Modifier.testTag("share-confirm")) {
                    Text(stringResource(R.string.community_upload))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDone, enabled = !controller.busy, modifier = Modifier.testTag("share-cancel")) { Text(stringResource(R.string.community_cancel)) } },
    )
    if (showCaptcha) gate.pending?.let { captchaDialog(config.turnstileSiteKey, config.baseUrl) { gate.answer(it) } }
}
