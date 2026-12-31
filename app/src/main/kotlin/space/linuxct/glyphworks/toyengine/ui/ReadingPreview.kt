package space.linuxct.glyphworks.toyengine.ui

import android.os.BatteryManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.screens.PortToyData
import space.linuxct.glyphworks.toyengine.AndroidReadIndex
import space.linuxct.glyphworks.toyengine.AndroidToyRead
import space.linuxct.glyphworks.toyengine.DemoToyData
import space.linuxct.glyphworks.toyengine.ReadingSample
import space.linuxct.glyphworks.toyengine.ToyData
import space.linuxct.glyphworks.toyengine.editor.ExprKind
import space.linuxct.glyphworks.toyengine.phoneReadings
import java.text.NumberFormat

@Composable
internal fun ReadingPreview(source: String, member: AndroidToyRead.Member?, resultKind: ExprKind) {
    val app = LocalContext.current.applicationContext
    val focus = LocalFocusManager.current
    val reading = phoneReadings[source]
    val description = remember(member) { member?.let(AndroidReadIndex::describe) }
    val argument = if (member?.takesInt == true) source.substringAfterLast('(').removeSuffix(")").toIntOrNull() else null
    val option = argument?.let { description?.arguments?.get(it) }
    val capacity = member?.key == "android.os.BatteryManager.getIntProperty" && argument == BatteryManager.BATTERY_PROPERTY_CAPACITY
    val title = when {
        reading != null -> reading.title
        capacity -> stringResource(R.string.system_source_battery_capacity)
        option == null -> requireNotNull(description).title
        source.startsWith("android.os.BatteryManager.") -> stringResource(R.string.system_source_battery_property, option)
        else -> "${requireNotNull(description).title} · $option"
    }
    val type = stringResource(if (capacity) R.string.system_source_number_percent else kindRes(resultKind))
    val live = rememberPreviewSession()?.takeIf { source in it.requests.keys }
    var loading by remember(source, live) { mutableStateOf(false) }
    var sample by remember(source, live) { mutableStateOf<ReadingSample?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { loading = false; sample = null }
    if (loading) LaunchedEffect(source, live) {
        val next = withContext(Dispatchers.IO) {
            if (reading == null) AndroidToyRead.preview(app, source)
            else PortToyData.preview(Core.ports, source)?.let { ReadingSample.Value(it) } ?: ReadingSample.Unavailable
        }
        // Cancel or pause can arrive before Compose disposes this effect.
        if (loading) {
            sample = next
            loading = false
        }
    }
    // Start the read immediately, but don't flash a busy state for a fast getter.
    var showProgress by remember(source, live, loading) { mutableStateOf(false) }
    if (loading) LaunchedEffect(source, live) {
        delay(150)
        showProgress = true
    }
    val preview = {
        if (loading) loading = false else {
            focus.clearFocus()
            loading = true
        }
    }
    val result = if (live == null) {
        if (loading) sample as? ReadingSample.Value else sample
    } else key(live) {
        val values by live.readings.collectAsStateWithLifecycle()
        values?.let { it[source]?.let(ReadingSample::Value) ?: ReadingSample.Unavailable }
    }
    val value = (result as? ReadingSample.Value)?.value
    val text = when {
        value == null -> null
        capacity && value is Long -> NumberFormat.getPercentInstance().format(value / 100.0)
        value is Boolean -> stringResource(if (value) R.string.toy_true else R.string.toy_false)
        else -> displayValue(value)
    }
    val feedback = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("system-sample")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth.value / LocalDensity.current.fontScale < 320f
        val inline = value !is String && text != null && text.length <= 6
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (stacked) ReadingLabel(title, type, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) ReadingLabel(title, type, Modifier.weight(1f))
                // Reserve the same trailing column in every state, including a refresh.
                // A changing button width must not rewrap the title or move the fallback.
                Row(
                    Modifier.fillMaxWidth(if (stacked) 1f else 0.46f).heightIn(min = 48.dp),
                    horizontalArrangement = if (stacked) Arrangement.Start else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (live != null) {
                        if (inline) Text(checkNotNull(text), feedback, style = MaterialTheme.typography.titleLarge)
                        else if (result == null) Text(stringResource(R.string.system_source_loading))
                    } else if (result == null) {
                        OutlinedButton(onClick = preview, modifier = Modifier.fillMaxWidth().testTag("system-preview")) {
                            if (showProgress) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(stringResource(R.string.toy_builder_cancel), Modifier.padding(start = 8.dp))
                            } else Text(stringResource(R.string.system_source_preview))
                        }
                    } else {
                        if (inline) Text(checkNotNull(text), feedback, style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = preview, modifier = Modifier.testTag("system-preview")) {
                            if (showProgress) Icon(Icons.Outlined.Close, stringResource(R.string.toy_builder_cancel))
                            else Icon(Icons.Outlined.Refresh, stringResource(R.string.system_source_refresh))
                        }
                    }
                }
            }
            if (text != null && !inline) {
                Text(text, feedback, style = MaterialTheme.typography.titleLarge)
            } else if (result != null && text == null) {
                Text(stringResource(if (result == ReadingSample.Denied) R.string.system_source_denied else R.string.system_source_missing),
                    feedback, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            (reading?.detail ?: description?.hint)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ReadingLabel(title: String, type: String, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(type, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** An explicit, local snapshot for the expanded builder preview, never a playback grant. */
internal class PreviewSnapshot(private val values: Map<String, Any>) : ToyData by DemoToyData {
    val count get() = values.size
    override fun read(key: String) = values[key] ?: DemoToyData.read(key)
}

@Composable
internal fun ColumnScope.PreviewReadReview(keys: List<String>, onCancel: () -> Unit, onRead: (PreviewSnapshot) -> Unit) {
    val app = LocalContext.current.applicationContext
    var loading by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { loading = false }
    if (loading) LaunchedEffect(keys) {
        val snapshot = withContext(Dispatchers.IO) {
            PreviewSnapshot(buildMap {
                for (key in keys) {
                    ensureActive()
                    val result = AndroidToyRead.preview(app, key)
                    if (result is ReadingSample.Value) put(key, result.value)
                }
            })
        }
        onRead(snapshot)
    }
    Text(stringResource(R.string.system_source_review), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.system_source_review_body), style = MaterialTheme.typography.bodyMedium)
    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (key in keys) Text(key, style = MaterialTheme.typography.bodyMedium)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        TextButton(onClick = onCancel) { Text(stringResource(R.string.toy_builder_cancel)) }
        Button(onClick = { loading = true }, enabled = !loading, modifier = Modifier.testTag("preview-read-once")) {
            Text(stringResource(if (loading) R.string.system_source_loading else R.string.system_source_read_once))
        }
    }
}
