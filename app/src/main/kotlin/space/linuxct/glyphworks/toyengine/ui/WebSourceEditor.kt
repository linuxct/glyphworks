package space.linuxct.glyphworks.toyengine.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.ToySources
import space.linuxct.glyphworks.toyengine.net.JsonLoad
import java.net.URI

private const val PAGE_SIZE = 4

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WebSourceEditor(
    url: String,
    path: String,
    onUrlChange: (String) -> Unit,
    onPathChange: (String) -> Unit,
    load: suspend (String) -> JsonLoad,
    onFieldSelected: (String, Any) -> Unit,
) {
    val focus = LocalFocusManager.current
    val host = remember(url) { if (ToySources.validUrl(url)) URI(url).host else null }
    val urlError = host == null && url.isNotBlank()
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)
    OutlinedTextField(
        value = url, onValueChange = onUrlChange, singleLine = true, keyboardOptions = keyboard,
        label = { Text(stringResource(R.string.toy_web_url)) }, isError = urlError,
        supportingText = when {
            urlError -> ({ Text(stringResource(R.string.web_source_invalid_url)) })
            host != null -> ({ Text(stringResource(R.string.web_source_contact, host)) })
            else -> null
        },
        modifier = Modifier.fillMaxWidth().testTag("web-url"),
    )

    // Neither the request nor its response survives a URL edit, dismissal or recreation.
    var loading by remember(url) { mutableStateOf(false) }
    var result by remember(url) { mutableStateOf<JsonLoad?>(null) }
    var expanded by remember(url) { mutableStateOf(false) }
    val fields = result as? JsonLoad.Fields
    val canBrowse = fields != null && fields.values.isNotEmpty()
    if (loading) {
        LaunchedEffect(url) {
            result = withContext(Dispatchers.IO) { load(url) }
            loading = false
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.web_source_loading),
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            TextButton(onClick = { loading = false }, modifier = Modifier.testTag("web-cancel")) {
                Text(stringResource(R.string.toy_builder_cancel))
            }
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    focus.clearFocus()
                    result = null
                    expanded = true
                    loading = true
                },
                enabled = host != null,
                modifier = Modifier.testTag("web-load"),
            ) {
                Text(stringResource(if (canBrowse) R.string.web_source_reload else R.string.web_source_load))
            }
            if (canBrowse) TextButton(
                onClick = { expanded = !expanded }, modifier = Modifier.testTag("web-toggle"),
            ) {
                Text(stringResource(if (expanded) R.string.web_source_hide else R.string.web_source_show))
            }
        }
        val response = result
        if (response != null && !canBrowse) Text(
            loadError(response), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("web-error"),
        )
    }
    if (expanded && fields != null && canBrowse) {
        FieldBrowser(fields, path) { key, value ->
            focus.clearFocus()
            expanded = false
            onFieldSelected(key, value)
        }
    }

    val pathError = remember(path) { path.isNotBlank() && !ToySources.validPath(path) }
    // Automatic previews use only the exact approved field. Discovering any other
    // fields still requires an explicit Load fields request.
    val live = rememberPreviewSession()
    val approved = live?.fields(url)?.takeIf { live.requests.feeds[url]?.contains(path) == true }
    val current = if (approved != null) key(approved) {
        approved.collectAsStateWithLifecycle().value
    } else null
    val sample = fields?.values?.get(path) ?: current?.get(path)
    OutlinedTextField(
        value = path, onValueChange = onPathChange, singleLine = true, keyboardOptions = keyboard,
        label = { Text(stringResource(R.string.toy_web_path)) }, isError = pathError,
        supportingText = {
            Text(when {
                pathError -> stringResource(R.string.web_source_invalid_path)
                sample != null -> stringResource(R.string.web_source_sample, displayValue(sample))
                approved != null && current == null -> stringResource(R.string.system_source_loading)
                approved != null -> stringResource(R.string.system_source_missing)
                else -> stringResource(R.string.toy_web_path_hint)
            })
        },
        modifier = Modifier.fillMaxWidth().testTag("web-path"),
    )
}

@Composable
private fun loadError(result: JsonLoad): String = when (result) {
    is JsonLoad.Fields -> stringResource(R.string.web_source_unsupported)
    is JsonLoad.HttpError -> stringResource(
        if (result.code in 300..399) R.string.web_source_redirect else R.string.web_source_http, result.code,
    )
    JsonLoad.Failure.URL -> stringResource(R.string.web_source_invalid_url)
    JsonLoad.Failure.NETWORK -> stringResource(R.string.web_source_network)
    JsonLoad.Failure.TIMEOUT -> stringResource(R.string.web_source_timeout)
    JsonLoad.Failure.TOO_LARGE -> stringResource(R.string.web_source_too_large)
    JsonLoad.Failure.FORMAT -> stringResource(R.string.web_source_format)
    JsonLoad.Failure.EMPTY -> stringResource(R.string.web_source_empty)
}

// Keep JSON strings distinguishable from numbers, booleans and empty values.
internal fun displayValue(value: Any) = if (value is String) JsonPrimitive(value).toString() else value.toString()

@Composable
private fun FieldBrowser(fields: JsonLoad.Fields, path: String, onPick: (String, Any) -> Unit) {
    var query by remember(fields) { mutableStateOf("") }
    val matches = remember(fields, query) {
        val entries = fields.values.entries
        if (query.isBlank()) entries else entries.filter { it.key.contains(query, ignoreCase = true) }
    }
    var start by remember(fields, query) { mutableIntStateOf(0) }
    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        label = { Text(stringResource(R.string.web_source_search)) },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth().testTag("web-search"),
    )
    if (matches.isEmpty()) {
        Text(stringResource(R.string.web_source_no_match), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        if (matches.size > PAGE_SIZE) Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = { start -= PAGE_SIZE }, enabled = start > 0, modifier = Modifier.testTag("web-previous"),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.web_source_previous))
            }
            Text(
                stringResource(R.string.web_source_range, start + 1, minOf(start + PAGE_SIZE, matches.size), matches.size),
                style = MaterialTheme.typography.labelLarge,
            )
            IconButton(
                onClick = { start += PAGE_SIZE }, enabled = start + PAGE_SIZE < matches.size,
                modifier = Modifier.testTag("web-next"),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.web_source_next))
            }
        }
        Column(Modifier.selectableGroup()) {
            matches.asSequence().drop(start).take(PAGE_SIZE).forEachIndexed { index, (key, value) ->
                Row(
                    Modifier.fillMaxWidth().testTag("web-field-$index")
                        .selectable(selected = path == key, role = Role.RadioButton, onClick = { onPick(key, value) })
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(key, style = MaterialTheme.typography.titleSmall)
                        Text(
                            displayValue(value), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (path == key) Icon(Icons.Filled.Check, contentDescription = null)
                }
            }
        }
    }
}
