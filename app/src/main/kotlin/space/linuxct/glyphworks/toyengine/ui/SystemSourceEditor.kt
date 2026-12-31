package space.linuxct.glyphworks.toyengine.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.toyengine.AndroidReadIndex
import space.linuxct.glyphworks.toyengine.AndroidToyRead
import space.linuxct.glyphworks.toyengine.AndroidToyRead.Member
import space.linuxct.glyphworks.toyengine.ToySources
import space.linuxct.glyphworks.toyengine.editor.ExprKind
import space.linuxct.glyphworks.toyengine.phoneReadings
import space.linuxct.glyphworks.ui.ReadAssistantAction

private const val REFERENCE = "https://developer.android.com/reference/"
private const val PAGE_SIZE = 4

/** The same lookup drives completion, the fallback type and Apply. Never invoke a getter here. */
internal class ReadScope(val owner: String, val prefix: String, val members: List<Member>?, val selected: Member?)

@Composable
private fun rememberMembers(prefix: String): List<Member>? = key(prefix) {
    val app = LocalContext.current.applicationContext
    val members by produceState<List<Member>?>(null, app) {
        value = withContext(Dispatchers.Default) { AndroidToyRead.members(app, prefix) }
    }
    members
}

@Composable
internal fun rememberReadScope(source: String): ReadScope? {
    if (source.length > 192) return null
    val owner = ToySources.owner(source) ?: return null
    if (owner != source && source.getOrNull(owner.length) != '.') return null
    val prefix = if (source == owner) owner else source.substringBeforeLast('.')
    val members = rememberMembers(prefix)
    val match = remember(source, members) {
        if (members != null && ToySources.validKey(source)) AndroidToyRead.match(source, members) else null
    }
    return if (match?.continues == true) ReadScope(owner, source, rememberMembers(source), null)
        else ReadScope(owner, prefix, members, match)
}

@Composable
internal fun SystemSourceEditor(
    source: String,
    scope: ReadScope?,
    resultKind: ExprKind,
    back: () -> Unit,
    onSourceChange: (String) -> Unit,
    modifier: Modifier,
    fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val reading = phoneReadings[source]
    val member = scope?.selected
    val searching = reading == null && member == null
    val prefix = scope?.prefix
    val scoped = scope?.members
    // An existing Android path opens before its metadata arrives. Don't briefly
    // render it as a search query (different label, icon, text inset and wrapping).
    val resolvingPath = scope != null && scoped == null && ToySources.validKey(source)
    val term = if (prefix == null) source.trim() else source.removePrefix(prefix).removePrefix(".").trim()
    val pick: (String) -> Unit = { path ->
        focus.clearFocus()
        onSourceChange(path)
        list.requestScrollToItem(0)
    }
    val reference = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) PhoneReadingsActivity.selectedKey(result.data)?.let(pick)
    }
    val index by produceState<AndroidReadIndex?>(null, app, searching && prefix == null) {
        if (value == null && searching && prefix == null) value = withContext(Dispatchers.Default) { AndroidReadIndex.load(app) }
    }
    val words = remember(term) { term.split(' ').filter(String::isNotEmpty) }
    val results = remember(searching, scoped, prefix, term, index) {
        when {
            !searching -> emptyList()
            prefix == null -> index?.search(term)
            term.isEmpty() -> scoped
            else -> scoped?.filter { member ->
                val name = member.key.substringAfterLast('.')
                words.all { name.contains(it, ignoreCase = true) }
            }?.sortedBy { it.key.length }
        }
    }
    val readings = remember(searching, prefix, term) {
        if (!searching || prefix != null) emptyList() else phoneReadings.entries.filter { (key, value) -> value.matches(key, words) }
    }
    var apiLimit by rememberSaveable(prefix, term) { mutableIntStateOf(PAGE_SIZE) }
    var readingLimit by rememberSaveable(term) { mutableIntStateOf(PAGE_SIZE) }
    ValueHeader(ExprKind.SYSTEM_READ, back) { ReadAssistantAction(source, pick) }
    LazyColumn(modifier.testTag("system-list"), state = list, contentPadding = PaddingValues(vertical = 12.dp)) {
        item("input") {
            val lookup = if (resolvingPath) Modifier.testTag("system-loading").semantics {
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            } else Modifier
            Column(lookup, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = source,
                    onValueChange = { text ->
                        onSourceChange(text.replace('\n', ' '))
                        list.requestScrollToItem(0)
                    },
                    label = {
                        Text(stringResource(when {
                            searching && !resolvingPath -> R.string.system_source_search
                            reading != null -> R.string.system_source_reading
                            source.startsWith("java.time.") -> R.string.system_source_java
                            else -> R.string.system_source_api
                        }))
                    },
                    placeholder = { Text(stringResource(R.string.system_source_example)) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    leadingIcon = if (searching && !resolvingPath) ({ Icon(Icons.Outlined.Search, null) }) else null,
                    trailingIcon = if (source.isNotEmpty()) ({
                        IconButton(onClick = { pick("") }, modifier = Modifier.testTag("system-clear")) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.system_source_clear))
                        }
                    }) else null,
                    maxLines = 5,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().testTag("system-search"),
                )
                if (!searching) {
                    ReadingPreview(source, member, resultKind)
                    fallback()
                    reading?.androidKey?.let { path ->
                        if (rememberReadScope(path)?.selected != null) {
                            val labelId = if (path.startsWith("java.time.")) R.string.system_source_switch_time else R.string.system_source_switch_api
                            ResultRow("system-alternative", stringResource(labelId), path) { pick(path) }
                        }
                    }
                }
                if (!searching || term.isEmpty()) {
                    ReferenceLinks(scope?.owner, selected = !searching) {
                        reference.launch(PhoneReadingsActivity.intent(context, source.takeIf { reading != null }))
                    }
                }
            }
        }
        if (!searching || resolvingPath) return@LazyColumn
        if (results == null) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth().testTag("system-loading")) }
        } else if (results.isNotEmpty()) {
            groupTitle(if (prefix?.startsWith("java.time.") == true) R.string.system_source_java else R.string.system_source_apis)
            items(minOf(results.size, apiLimit), key = { results[it].signature }) { i -> ApiResult(results[i], pick) }
            if (results.size > apiLimit) pagination("system", { apiLimit += PAGE_SIZE }, { apiLimit = Int.MAX_VALUE })
        }
        if (readings.isNotEmpty()) {
            groupTitle(R.string.system_source_readings)
            items(minOf(readings.size, readingLimit), key = { readings[it].key }) { i ->
                val (name, info) = readings[i]
                val detail = if (name.startsWith("weather.")) "$name · Open-Meteo" else name
                ResultRow("system-$name", info.title, detail) { pick(name) }
            }
            if (readings.size > readingLimit) pagination("readings", { readingLimit += PAGE_SIZE }, { readingLimit = Int.MAX_VALUE })
        } else if (results != null && results.isEmpty()) {
            item { Detail(stringResource(if (prefix != null && term.isEmpty()) R.string.system_source_no_members else R.string.system_source_no_matches)) }
        }
        if (term.isNotEmpty()) {
            item { ReferenceLinks(scope?.owner) { reference.launch(PhoneReadingsActivity.intent(context, null)) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReferenceLinks(owner: String?, selected: Boolean = false, openReference: () -> Unit) {
    val links = LocalUriHandler.current
    var failed by remember(owner) { mutableStateOf(false) }
    fun open(path: String) {
        failed = try {
            links.openUri(REFERENCE + path)
            false
        } catch (_: IllegalArgumentException) {
            true
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!selected) TextButton(onClick = { open("classes") }, modifier = Modifier.testTag("system-docs"),
            contentPadding = PaddingValues(vertical = 8.dp)) {
            Text(stringResource(R.string.system_source_reference))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(start = 4.dp).size(18.dp))
        }
        if (owner != null) TextButton(
            onClick = { open(owner.replace('.', '/').replace('$', '.')) },
            modifier = Modifier.testTag("system-class-docs"),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            val name = owner.substringAfterLast('.').replace('$', '.')
            Text(if (selected) stringResource(R.string.system_source_class_reference, name) else name, Modifier.weight(1f, fill = false))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(start = 4.dp).size(18.dp))
        }
        if (!selected || owner == null) TextButton(onClick = openReference,
            modifier = Modifier.testTag("system-readings-docs"), contentPadding = PaddingValues(vertical = 8.dp)) {
            Text(stringResource(R.string.system_source_readings_reference), Modifier.weight(1f, fill = false))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp))
        }
    }
    if (failed) Text(stringResource(R.string.system_source_open_failed), color = MaterialTheme.colorScheme.error)
}

private fun LazyListScope.groupTitle(title: Int) {
    item {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() })
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.pagination(tag: String, more: () -> Unit, all: () -> Unit) {
    item {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = more, modifier = Modifier.testTag("$tag-more")) { Text(stringResource(R.string.toy_more)) }
            TextButton(onClick = all, modifier = Modifier.testTag("$tag-show-all")) { Text(stringResource(R.string.toy_show_all)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiResult(member: Member, onPick: (String) -> Unit) {
    val info = remember(member) { AndroidReadIndex.describe(member) }
    var argument by rememberSaveable { mutableStateOf<String?>(null) }
    val suffix = if (member.continues) "." else ""
    val signature = member.signature
    val owner = ToySources.owner(member.key)!!
    val compact = signature.substring(owner.lastIndexOf('.') + 1).replace('$', '.')
    val summary = if (owner.startsWith("java.time.")) signature else compact
    ResultRow("system-$signature", info.title, "$summary · ${member.type}", member.continues || member.takesInt) {
        if (member.takesInt) argument = if (argument == null) "" else null
        else onPick(member.key + suffix)
    }
    val input = argument ?: return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in info.arguments) {
            TextButton(onClick = { onPick("${member.key}($value)$suffix") }, modifier = Modifier.testTag("system-arg-$value")) {
                Text(stringResource(R.string.system_source_argument_choice, label, value))
            }
        }
    }
    val path = "${member.key}($input)"
    val valid = input.toIntOrNull() != null && ToySources.validKey(path)
    OutlinedTextField(
        value = input, onValueChange = { argument = it },
        label = { Text(stringResource(R.string.system_source_argument, member.key.substringAfterLast('.'))) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = input.isNotEmpty() && !valid,
        supportingText = if (input.isNotEmpty() && !valid) ({ Text(stringResource(R.string.system_source_argument_error)) }) else null,
        trailingIcon = {
            TextButton(onClick = { onPick(path + suffix) }, enabled = valid, modifier = Modifier.testTag("system-argument-use")) {
                Text(stringResource(R.string.system_source_use))
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("system-argument"),
    )
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ResultRow(tag: String, label: String, detail: String, expands: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Detail(detail)
        }
        if (expands) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}
