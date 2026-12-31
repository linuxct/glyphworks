package space.linuxct.glyphworks.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.WeatherPrefs
import space.linuxct.glyphworks.toyengine.Toy
import space.linuxct.glyphworks.toyengine.ToyAccess
import space.linuxct.glyphworks.toyengine.ToyRequests
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog

internal fun usesToyAccess(toy: Toy): Boolean {
    if ("system_read" !in toy.code && "web_json" !in toy.code) return false
    val sources = ToyRequests.from(toy)
    return sources.needsConsent || sources.needsWeather || sources.needsCellular
}

internal class ToyAccessGate(private val context: Context, private val scope: CoroutineScope) {
    class Review(val entry: ToyStore.Entry, val sources: ToyRequests, val permitted: ToyRequests?, val after: (() -> Unit)?) {
        val granted = permitted === sources
        val queries = if (granted) sources.customKeys else sources.customKeys.filterNot { it in permitted?.keys.orEmpty() }
    }
    var review by mutableStateOf<Review?>(null)
        private set
    val visible get() = review != null

    fun request(id: String, after: () -> Unit) {
        scope.launch {
            val entry = withContext(Dispatchers.IO) { Core.toyStore.load(id) } ?: return@launch
            request(entry, after)
        }
    }

    fun request(entry: ToyStore.Entry, after: () -> Unit) = show(entry, after)
    fun manage(entry: ToyStore.Entry) = show(entry, null)

    private fun show(entry: ToyStore.Entry, after: (() -> Unit)?) {
        val sources = ToyRequests.from(entry.toy)
        val permitted = ToyAccess.permitted(Core.prefs, entry.id, sources)
        val setup = sources.needsWeather && (!Core.prefs.getBoolean(WeatherPrefs.ENABLED, false) || !locationGranted(context)) ||
            sources.needsCellular && context.hasCellularHardware() && !context.canPreviewCellular()
        if (after != null && !setup && (!sources.needsConsent || permitted === sources)) after()
        else review = Review(entry, sources, permitted, after)
    }

    fun dismiss() { review = null }

    fun confirm() {
        val current = review ?: return
        dismiss()
        if (current.sources.needsConsent && (!current.granted || current.after == null)) {
            update(current, revoke = current.granted)
        }
        current.after?.invoke()
    }

    fun revoke() {
        val current = review ?: return
        dismiss()
        update(current, revoke = true)
    }

    private fun update(current: Review, revoke: Boolean) {
        val id = current.entry.id
        if (revoke) ToyAccess.revoke(Core.prefs, id)
        else ToyAccess.allow(Core.prefs, id, current.sources)
        Core.scheduler.run {
            if (Core.screenManager.currentScreen().id == FeedIds.toy(id)) Core.screenManager.refreshCurrentScreen()
        }
    }
}

/** Only a resumed activity may respond to a key or automation request. */
@Composable
internal fun PendingToyAccess() {
    val activation = Core.toyActivation
    val current by activation.pending.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val request = current ?: return
    key(request) {
        val gate = rememberToyAccess(onCancel = { activation.dismiss(request) })
        LaunchedEffect(request) {
            gate.request(request.entry) {
                if (activation.dismiss(request)) {
                    val id = FeedIds.toy(request.entry.id)
                    if (request.once) Core.playNow(id) else selectToy(id)
                }
            }
        }
    }
}

@Composable
internal fun rememberToyAccess(onCancel: () -> Unit = {}): ToyAccessGate {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = remember(context, scope) { ToyAccessGate(context, scope) }
    gate.review?.let { review ->
        val sources = review.sources
        val action = when {
            sources.needsConsent && !review.granted -> R.string.toy_data_allow
            sources.needsConsent && review.after == null -> R.string.toy_data_revoke
            else -> android.R.string.ok
        }
        val cancel = { gate.dismiss(); onCancel() }
        GlyphAlertDialog(
            onDismissRequest = cancel,
            modifier = settingsDialogModifier,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            title = {
                Text(review.entry.name.ifBlank { stringResource(R.string.toy_data_access) },
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (sources.needsConsent) {
                        Text(stringResource(when {
                            review.granted -> R.string.toy_data_enabled
                            review.after != null -> R.string.toy_data_before_play
                            else -> R.string.toy_data_request
                        }))
                        if (sources.feeds.isNotEmpty()) {
                            SettingsSection(stringResource(R.string.toy_data_online))
                            for ((url, paths) in sources.feeds) {
                                Text(url, style = MaterialTheme.typography.bodyMedium)
                                SettingsHint(paths.joinToString())
                            }
                            SettingsHint(stringResource(R.string.toy_data_privacy))
                        }
                        if (review.queries.isNotEmpty()) {
                            SettingsSection(stringResource(R.string.toy_data_phone))
                            for (key in review.queries) {
                                Text(key, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                            }
                            SettingsHint(stringResource(R.string.toy_data_trust))
                        }
                    }
                    if (review.after == null && !review.granted && review.permitted != null) {
                        SettingsSection(stringResource(R.string.toy_data_already_allowed))
                        for (query in review.permitted.keys) Text(query, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = gate::revoke) { Text(stringResource(R.string.toy_data_revoke)) }
                    }
                    if (sources.needsWeather) WeatherSettings(showDisplayOptions = false)
                    if (sources.needsCellular) CellularStatusPermission()
                }
            },
            confirmButton = { TextButton(onClick = gate::confirm) { Text(stringResource(action)) } },
            dismissButton = {
                if (sources.needsConsent && action != android.R.string.ok) {
                    TextButton(onClick = cancel) { Text(stringResource(android.R.string.cancel)) }
                }
            },
        )
    }
    return gate
}
