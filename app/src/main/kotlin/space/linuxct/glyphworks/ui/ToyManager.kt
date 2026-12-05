package space.linuxct.glyphworks.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.FeedOrdering
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.ui.theme.DialogBackdropBlur
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.dialogSurface

/** One toy the person can have in their rotation or not. [mine] is a toy or animation they made or installed. */
internal data class ManagerRow(val id: String, val title: String, val mine: Boolean, val kind: Kind = Kind.BUILT_IN) {
    enum class Kind { BUILT_IN, TOY, ANIMATION }
}

/**
 * Which toys sit in which part of the manager. In the rotation first (in the order they play), then
 * what the person made, then the built-in toys, each narrowed by whatever they typed. Pure, so the
 * rules can be tested without a screen.
 */
internal class ToyManagerModel(
    private val rows: List<ManagerRow>,
    private val isOn: (String) -> Boolean,
    private val order: List<String>,
) {
    private fun matches(r: ManagerRow, query: String) = query.isBlank() || r.title.contains(query.trim(), ignoreCase = true)

    fun inRotation(query: String = ""): List<ManagerRow> {
        val byId = rows.associateBy { it.id }
        val ordered = order.mapNotNull { byId[it] }
        return (ordered + rows.filter { r -> ordered.none { it.id == r.id } }).filter { isOn(it.id) && matches(it, query) }
    }

    /** What the person made that is not in the rotation. */
    fun yours(query: String = ""): List<ManagerRow> = rows.filter { it.mine && !isOn(it.id) && matches(it, query) }.sortedBy { it.title.lowercase() }

    fun builtIn(query: String = ""): List<ManagerRow> = rows.filter { !it.mine && !isOn(it.id) && matches(it, query) }.sortedBy { it.title.lowercase() }

    fun onCount(): Int = rows.count { isOn(it.id) }

    /** There must always be something to show on the matrix. */
    fun canTurnOff(id: String): Boolean = !isOn(id) || onCount() > 1

    /** The toy to move to when [id] is turned off while it is on the matrix: the next one playing. */
    fun successorOf(id: String): String? {
        val playing = inRotation().map { it.id }
        val i = playing.indexOf(id)
        if (i < 0) return playing.firstOrNull()
        return playing.getOrNull(i + 1) ?: playing.firstOrNull { it != id }
    }
}

/**
 * The saved order with [shown] (the toys that are on, in their new order) put back into the slots the
 * toys that are on had; toys that are off stay exactly where they were.
 */
internal fun mergeOrder(full: List<String>, shown: List<String>): List<String> {
    val on = shown.toHashSet()
    val next = shown.iterator()
    return full.map { if (it in on && next.hasNext()) next.next() else it }
}

internal interface ToyManagerBackend {
    /** Moves [id] one place earlier (-1) or later (+1) in the order the toys play. */
    fun move(id: String, by: Int, model: ToyManagerModel)
    /** Everything that could be in the rotation. Reads files: off the main thread. */
    suspend fun load(): List<ManagerRow>
    fun isOn(id: String): Boolean
    fun order(): List<String>

    /** Puts [id] in or out of the rotation. */
    fun setOn(id: String, on: Boolean, model: ToyManagerModel)
}

/** The app's real rotation: switches for built-in toys, the feed for the person's own toys and animations. */
internal class CoreToyManagerBackend(private val context: Context) : ToyManagerBackend {
    override suspend fun load(): List<ManagerRow> = withContext(Dispatchers.IO) {
        val builtIn = SCREEN_DISPLAY_NAMES.map { (id, res) -> ManagerRow(id, context.getString(res), false) }
        // a store that cannot be read costs its own rows, never the whole list
        val toys = runCatching { Core.toyStore.list() }.getOrDefault(emptyList()).map { ManagerRow(FeedIds.toy(it.id), it.name.ifBlank { context.getString(R.string.toy_builder_default_name) }, true, ManagerRow.Kind.TOY) }
        val designs = runCatching { Core.designStore.list() }.getOrDefault(emptyList()).map { ManagerRow(FeedIds.design(it.id), it.name.ifBlank { context.getString(R.string.pref_custom_unnamed) }, true, ManagerRow.Kind.ANIMATION) }
        builtIn + toys + designs
    }

    override fun isOn(id: String): Boolean =
        Core.prefs.getBoolean(PrefKeys.screenEnabled(id), true) && (!FeedIds.isFeed(id) || Core.isInFeed(id))

    override fun order(): List<String> = FeedOrdering.arrange(
        saved = Core.prefs.getString(PrefKeys.SCREEN_ORDER, PrefKeys.SCREEN_ORDER_DEF).split(','),
        builtIn = SCREEN_DISPLAY_NAMES.keys.toList(),
        feed = Core.feedIds(),
    )

    override fun move(id: String, by: Int, model: ToyManagerModel) {
        val shown = model.inRotation().map { it.id }.toMutableList()
        val i = shown.indexOf(id); val j = i + by
        if (i < 0 || j !in shown.indices) return
        shown.add(j, shown.removeAt(i))
        Core.prefs.putString(PrefKeys.SCREEN_ORDER, mergeOrder(order(), shown).joinToString(","))
    }

    override fun setOn(id: String, on: Boolean, model: ToyManagerModel) {
        val next = if (!on) model.successorOf(id) else null
        if (FeedIds.isFeed(id)) {
            Core.setInFeed(id, on)
            if (on) Core.prefs.putBoolean(PrefKeys.screenEnabled(id), true)
        } else {
            Core.prefs.putBoolean(PrefKeys.screenEnabled(id), on)
        }
        // keep the matrix and the switches in agreement when the toy that is showing leaves the rotation
        if (!on && next != null && Core.prefs.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF) == id) {
            Core.scheduler.run { Core.screenManager.selectScreen(next) }
        }
    }
}

/**
 * Pick what is in your rotation without swiping through everything else: what is playing first, then
 * your own toys and animations, then the built-in ones, with a search box. One switch each.
 */
@Composable
internal fun ToyManagerDialog(backend: ToyManagerBackend, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<ManagerRow>?>(null) }
    var query by remember { mutableStateOf("") }
    var rev by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { rows = backend.load() }
    val keepOne = stringResource(R.string.toys_keep_one)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp).fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = dialogSurface(),
        title = { Text(stringResource(R.string.toys_manage_title)) },
        text = {
            DialogBackdropBlur()
            val loaded = rows
            if (loaded == null) { Text(stringResource(R.string.toys_manage_loading)); return@AlertDialog }
            @Suppress("UNUSED_VARIABLE") val tick = rev
            val model = ToyManagerModel(loaded, backend::isOn, backend.order())
            fun toggle(r: ManagerRow, on: Boolean) {
                if (!on && !model.canTurnOff(r.id)) { Toast.makeText(context, keepOne, Toast.LENGTH_SHORT).show(); return }
                backend.setOn(r.id, on, model); rev++
            }
            val playing = model.inRotation(query); val yours = model.yours(query); val builtIn = model.builtIn(query)
            Column(Modifier.fillMaxHeight(0.85f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    query, { query = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("manager-search"),
                    label = { Text(stringResource(R.string.toys_manage_search)) },
                )
                LazyColumn(Modifier.weight(1f).testTag("manager-list")) {
                    if (playing.isNotEmpty()) item("h-in") { Header(stringResource(R.string.toys_manage_in, playing.size)) }
                    items(playing, key = { "in-" + it.id }) { r ->
                        val at = playing.indexOf(r)
                        Row(r, true, onMove = if (query.isBlank()) ({ by -> backend.move(r.id, by, model); rev++ }) else null, first = at == 0, last = at == playing.lastIndex) { on -> toggle(r, on) }
                    }
                    if (yours.isNotEmpty()) item("h-yours") { Header(stringResource(R.string.toys_manage_yours)) }
                    items(yours, key = { "y-" + it.id }) { Row(it, false) { on -> toggle(it, on) } }
                    if (builtIn.isNotEmpty()) item("h-built") { Header(stringResource(R.string.toys_manage_builtin)) }
                    items(builtIn, key = { "b-" + it.id }) { Row(it, false) { on -> toggle(it, on) } }
                    if (playing.isEmpty() && yours.isEmpty() && builtIn.isEmpty()) item("none") { Text(stringResource(R.string.toys_manage_none), Modifier.padding(16.dp).testTag("manager-none")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("manager-done")) { Text(stringResource(R.string.toy_done)) } },
    )
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp))
}

@Composable
private fun Row(r: ManagerRow, on: Boolean, onMove: ((Int) -> Unit)? = null, first: Boolean = false, last: Boolean = false, onChange: (Boolean) -> Unit) {
    val kind = when (r.kind) {
        ManagerRow.Kind.TOY -> stringResource(R.string.toys_manage_kind_toy)
        ManagerRow.Kind.ANIMATION -> stringResource(R.string.toys_manage_kind_animation)
        ManagerRow.Kind.BUILT_IN -> null
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Switch) { onChange(!on) }.testTag("manager-row-${r.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            kind?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (onMove != null) {
            IconButton(onClick = { onMove(-1) }, enabled = !first, modifier = Modifier.testTag("manager-up-${r.id}")) { Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.toys_manage_up)) }
            IconButton(onClick = { onMove(1) }, enabled = !last, modifier = Modifier.testTag("manager-down-${r.id}")) { Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.toys_manage_down)) }
        }
        GlyphSwitch(checked = on, onCheckedChange = null, modifier = Modifier.testTag("manager-switch-${r.id}"))
    }
}
