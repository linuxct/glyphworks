package space.linuxct.glyphworks.ui

import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.design.Design
import space.linuxct.glyphworks.toyengine.ToyImport
import space.linuxct.glyphworks.community.*
import space.linuxct.glyphworks.toyengine.CELLS
import space.linuxct.glyphworks.toyengine.ToyBudget
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.ToyStill
import space.linuxct.glyphworks.toyengine.ui.MatrixDisc
import space.linuxct.glyphworks.toyengine.ui.ToyPreviewPanel

/** Production entry: builds the controller from the app's single gallery client. */
@Composable
internal fun CommunityTabImpl(store: ToyStore, active: Boolean, onInstalled: (animation: Boolean) -> Unit, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val gate = remember { CaptchaGate() }
    val controller = remember {
        CommunityController(
            Community.client(context), Community.auth(context), store, scope,
            configured = Community.config.isConfigured, captcha = gate, needsCaptcha = Community.config.usesTurnstile,
            saveDesign = { Core.designStore.save(it) },
        )
    }
    CommunityScreen(controller, store, onInstalled, modifier, gate, Community.config, designs = { Core.designStore.list() }, active = active)
}

/**
 * [captchaDialog] is the Turnstile check, passed in so tests can stand in for the WebView. It is only
 * ever shown when sharing or reporting needs an identity that does not exist yet.
 */
@Composable
fun CommunityScreen(
    controller: CommunityController,
    store: ToyStore,
    onInstalled: (animation: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    gate: CaptchaGate = remember { CaptchaGate() },
    config: CommunityConfig = CommunityConfig(""),
    /** The person's animations (designs), which can be shared as well as their toys. */
    designs: () -> List<Design> = { emptyList() },
    captchaDialog: @Composable (siteKey: String, baseUrl: String, onResult: (String?) -> Unit) -> Unit = { k, u, r -> TurnstileDialog(k, u, r) },
    /** False while this page is only built ahead of time beside the one being looked at. */
    active: Boolean = true,
) {
    val context = LocalContext.current
    var selectedId by remember { mutableStateOf<String?>(null) }
    var reporting by remember { mutableStateOf<GalleryToy?>(null) }
    var naming by remember { mutableStateOf(false) }
    var recovering by remember { mutableStateOf(false) }
    var pickerContent by remember { mutableStateOf<Pair<List<ToyStore.Entry>, List<Design>>?>(null) }
    var managing by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf<GalleryToy?>(null) }
    val loadScope = rememberCoroutineScope()
    var request by remember { mutableStateOf<ShareRequest?>(null) }
    fun pickSource(target: GalleryToy?) {
        managing = false
        replacing = target
        loadScope.launch {
            pickerContent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                (if (target?.kind == CommunityKind.ANIMATION) emptyList() else store.list()) to
                    (if (target?.kind == CommunityKind.TOY) emptyList() else designs())
            }
        }
    }
    var typed by remember { mutableStateOf(controller.query) }
    // always the current copy of the toy, so a file that arrives while the card is open shows up
    val selected = controller.items.firstOrNull { it.id == selectedId }

    // Nothing leaves the phone until the tab has actually been opened, once; after that it stays loaded.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(active) { if (active) opened = true }
    LaunchedEffect(opened) { if (opened) controller.reload() }
    LifecycleResumeEffect(active) { if (active) controller.refreshAccount(); onPauseOrDispose { } }
    LaunchedEffect(typed) { if (typed != controller.query) { delay(400); controller.search(typed) } }
    LaunchedEffect(selectedId, selected?.toy == null) { selected?.let(controller::load) }
    val say = controller.message.takeIf { request == null } // ShareDialogs handles its own result.
    LaunchedEffect(say) {
        say?.let {
            Toast.makeText(context, context.getString(it.res, *it.args.toTypedArray()), Toast.LENGTH_SHORT).show()
            if (it.res == R.string.community_msg_installed) onInstalled(false)
            if (it.res == R.string.community_msg_installed_animation) onInstalled(true)
            controller.message = null
        }
    }

    Column(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AccountRow(controller, onShare = { pickSource(null) }, onMine = { managing = true }, onName = { naming = true }, onRecovery = { recovering = true })
        FilterRow(controller)
        if (!controller.configured) {
            Text(stringResource(R.string.community_not_configured), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("community-unconfigured"))
            return@Column
        }
        OutlinedTextField(
            typed, { typed = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("community-search"),
            label = { Text(stringResource(R.string.community_search)) },
        )
        controller.error?.let { e ->
            Text(stringResource(e.res), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("community-error"))
            OutlinedButton(onClick = controller::reload) { Text(stringResource(R.string.community_retry)) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).testTag("community-list")) {
            if (controller.items.isEmpty() && !controller.loading && controller.error == null) {
                item { Text(stringResource(R.string.community_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(controller.items, key = { it.id }) { t ->
                GalleryCard(t, installed = t.id in controller.installed, onOpen = { selectedId = t.id }, onInstall = { controller.install(t) })
            }
            if (controller.skipped > 0) item { Text(stringResource(R.string.community_skipped, controller.skipped), style = MaterialTheme.typography.bodySmall) }
            if (controller.hasMore) item {
                OutlinedButton(onClick = controller::loadMore, enabled = !controller.loading, modifier = Modifier.testTag("community-more")) { Text(stringResource(R.string.community_load_more)) }
            }
        }
    }

    CompositionLocalProvider(LocalCommunityDialogHidden provides (gate.pending != null)) {
        selected?.takeIf { reporting == null }?.let { t ->
            DetailDialog(
                t, controller,
                installed = t.id in controller.installed,
                mine = controller.ownerId != null && controller.ownerId.equals(t.userId, ignoreCase = true),
                onReport = { reporting = t },
                onClose = { selectedId = null },
            )
        }
        reporting?.let { t -> ReportDialog(t, controller) { reporting = null; selectedId = null } }
        if (naming) UsernameDialog(controller) { naming = false }
        if (recovering) RecoveryDialog(controller, config.baseUrl) { recovering = false }
        if (managing && controller.ownerId != null) SubmissionsDialog(controller, onReplace = ::pickSource, onClose = { managing = false })
        pickerContent?.let { (toys, animations) -> SharePicker(toys, animations, onPick = { r -> pickerContent = null; request = r }) { pickerContent = null } }
        request?.let { r -> ShareDialogs(r, controller, gate, config, onDone = { request = null }, showCaptcha = false, replace = replacing, captchaDialog = captchaDialog) }
    }
    gate.pending?.let { captchaDialog(config.turnstileSiteKey, config.baseUrl) { gate.answer(it) } }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AccountRow(controller: CommunityController, onShare: () -> Unit, onMine: () -> Unit, onName: () -> Unit, onRecovery: () -> Unit) {
    // wraps onto a second line on a narrow screen or with large text, instead of pushing things off the edge
    FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onShare, enabled = controller.configured && !controller.busy, modifier = Modifier.testTag("community-share")) { Text(stringResource(R.string.community_share)) }
        if (controller.configured && controller.ownerId != null) OutlinedButton(onClick = onMine, enabled = !controller.busy) {
            Text(stringResource(R.string.community_submissions))
        }
        // the name you share under: tap to choose or change it
        if (controller.configured) OutlinedButton(onClick = onName, enabled = !controller.busy, modifier = Modifier.testTag("community-username")) {
            Text(controller.username?.let { stringResource(R.string.community_username_is, it) } ?: stringResource(R.string.community_username_choose), maxLines = 1)
        }
        if (controller.configured) TextButton(onClick = onRecovery, enabled = !controller.busy, modifier = Modifier.testTag("community-recovery")) {
            Text(stringResource(R.string.community_recovery_button), maxLines = 1)
        }
        if (controller.account != null) Text(stringResource(R.string.community_verified), style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("community-verified"))
    }
}

/** The owner endpoint returns metadata, not files. Replacements come from the local library. */
@Composable
private fun SubmissionsDialog(controller: CommunityController, onReplace: (GalleryToy) -> Unit, onClose: () -> Unit) {
    var result by remember(controller.ownerId) { mutableStateOf<Outcome<List<GalleryToy>>?>(null) }
    LaunchedEffect(controller.ownerId) { result = controller.mySubmissions() }
    CommunityAlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.community_submissions)) },
        text = {
            when (val r = result) {
                null -> Text(stringResource(R.string.community_loading))
                is Outcome.Failed -> Text(stringResource(controller.failureText(r).res))
                is Outcome.Ok -> if (r.value.isEmpty()) Text(stringResource(R.string.community_empty))
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(r.value) { item ->
                        Column {
                            Text(stringResource(item.moderationStatus.description, item.title))
                            Row {
                                TextButton(onClick = { onReplace(item) }, enabled = !controller.busy) { Text(stringResource(R.string.community_update)) }
                                TextButton(onClick = { controller.deleteMine(item) { result = Outcome.Ok(r.value.filterNot { it.id == item.id }) } }, enabled = !controller.busy) {
                                    Text(stringResource(R.string.community_delete_mine))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.community_close)) } },
    )
}

@Composable
private fun RecoveryDialog(controller: CommunityController, destination: String, onClose: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val code = controller.recoveryCode
    CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onClose() },
        title = { Text(stringResource(R.string.community_recovery_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (code == null) {
                    Text(stringResource(R.string.community_recovery_none), modifier = Modifier.testTag("recovery-none"))
                }
                if (code != null) {
                    DisplayRecoveryCode(code)
                }
                Text(stringResource(R.string.community_recovery_restore_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.community_recovery_restore_hint), style = MaterialTheme.typography.bodySmall)
                if (destination.isNotEmpty()) Text(stringResource(R.string.community_recovery_destination, destination), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(typed, { typed = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("recovery-field"))
                Button(
                    onClick = { controller.restore(typed) { onClose() } },
                    enabled = !controller.busy && RecoveryCode.normalize(typed) != null,
                    modifier = Modifier.testTag("recovery-restore"),
                ) { Text(stringResource(R.string.community_recovery_restore)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, enabled = !controller.busy) { Text(stringResource(R.string.community_close)) } },
    )
}

@Composable
private fun DisplayRecoveryCode(code: String) {
    val context = LocalContext.current
    Text(RecoveryCode.display(code), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("recovery-code"))
    Text(stringResource(R.string.community_recovery_warning), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        val clip = android.content.ClipData.newPlainText("", code)
        // Keep it out of the clipboard preview and history where the system allows.
        if (android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip)
        Toast.makeText(context, R.string.community_recovery_copied, Toast.LENGTH_SHORT).show()
    }, modifier = Modifier.testTag("recovery-copy")) { Text(stringResource(R.string.community_recovery_copy)) }
}

@Composable
private fun UsernameDialog(controller: CommunityController, onClose: () -> Unit) {
    var text by remember { mutableStateOf(controller.username.orEmpty()) }
    val problem = text.isNotEmpty() && ToyGalleryClient.usernameProblem(text.trim()) != null
    CommunityAlertDialog(
        onDismissRequest = { if (!controller.busy) onClose() },
        title = { Text(stringResource(R.string.community_username_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_username_hint), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    text, { text = it.take(24) }, singleLine = true, isError = problem,
                    modifier = Modifier.fillMaxWidth().testTag("username-field"),
                    supportingText = { Text(stringResource(R.string.community_username_rules)) },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { controller.setUsername(text.trim(), onClose) },
                enabled = !controller.busy && text.isNotBlank() && !problem && text.trim() != controller.username,
                modifier = Modifier.testTag("username-save"),
            ) { Text(stringResource(R.string.community_username_save)) }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !controller.busy) { Text(stringResource(R.string.community_cancel)) } },
    )
}

@Composable
private fun FilterRow(controller: CommunityController) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(controller.filter == null, { controller.showOnly(null) }, { Text(stringResource(R.string.community_filter_all)) }, modifier = Modifier.testTag("filter-all"))
        FilterChip(controller.filter == CommunityKind.TOY, { controller.showOnly(CommunityKind.TOY) }, { Text(stringResource(R.string.community_filter_toys)) }, modifier = Modifier.testTag("filter-toys"))
        FilterChip(controller.filter == CommunityKind.ANIMATION, { controller.showOnly(CommunityKind.ANIMATION) }, { Text(stringResource(R.string.community_filter_animations)) }, modifier = Modifier.testTag("filter-animations"))
    }
}

/** Your toys and your animations, to pick one to share. An animation is turned into a toy file on the way. */
@Composable
private fun SharePicker(toys: List<ToyStore.Entry>, animations: List<Design>, onPick: (ShareRequest) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    CommunityAlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.community_share_pick_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (toys.isEmpty() && animations.isEmpty()) Text(stringResource(R.string.community_share_pick_none), modifier = Modifier.testTag("share-none"))
                if (toys.isNotEmpty()) Text(stringResource(R.string.community_share_pick_toys), style = MaterialTheme.typography.titleSmall)
                for (e in toys) OutlinedButton(
                    onClick = { onPick(ShareRequest(e.name.ifBlank { "Toy" }, e.toy)) },
                    modifier = Modifier.fillMaxWidth().testTag("share-${e.id}"),
                ) { Text(e.name.ifBlank { stringResource(R.string.toy_builder_default_name) }, maxLines = 1) }
                if (animations.isNotEmpty()) Text(stringResource(R.string.community_share_pick_animations), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                for (d in animations) OutlinedButton(
                    onClick = {
                        when (val r = ToyImport.fromDesign(d)) {
                            is ToyImport.Result.Ok -> onPick(ShareRequest(
                                d.name.ifBlank { "Animation" }, r.toy,
                                note = r.framesDropped.takeIf { it > 0 }?.let { context.getString(R.string.community_share_dropped, it) },
                                kind = CommunityKind.ANIMATION,
                            ))
                            is ToyImport.Result.Invalid -> Toast.makeText(
                                context, if (r.reason == ToyImport.NO_ARTWORK) R.string.community_share_no_art else R.string.community_share_unreadable, Toast.LENGTH_LONG,
                            ).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("share-design-${d.id}"),
                ) { Text(d.name.ifBlank { stringResource(R.string.pref_custom_unnamed) }, maxLines = 1) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.community_cancel)) } },
    )
}

@Composable
private fun GalleryCard(t: GalleryToy, installed: Boolean, onOpen: () -> Unit, onInstall: () -> Unit) {
    // A still picture from the stored frames. A card never runs someone else's code: that happens in
    // Preview, on its own thread, and a toy made only of code simply shows an empty disc here.
    val thumb = remember(t.id, t.toy) { t.toy?.let { ToyStill.cells(it) } ?: IntArray(CELLS) }
    val by = stringResource(R.string.community_by, t.author.ifBlank { stringResource(R.string.community_anonymous) })
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen).testTag("gallery-${t.id}")) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MatrixDisc(thumb, Modifier.size(64.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(by + dateSuffix(t.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(
                    stringResource(if (t.kind == CommunityKind.ANIMATION) R.string.community_kind_animation else R.string.community_kind_toy) +
                        " \u00b7 " + (t.toy?.let { ToyBudget.measure(it).label } ?: stringResource(R.string.community_loading)),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onInstall, enabled = !installed, modifier = Modifier.testTag("install-${t.id}")) {
                Text(stringResource(if (installed) R.string.community_installed else R.string.community_install))
            }
        }
    }
}

private fun dateSuffix(iso: String): String = runCatching {
    " \u00b7 " + DateUtils.getRelativeTimeSpanString(java.time.Instant.parse(iso).toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
}.getOrDefault("")

@Composable
private fun DetailDialog(t: GalleryToy, controller: CommunityController, installed: Boolean, mine: Boolean, onReport: () -> Unit, onClose: () -> Unit) {
    CommunityAlertDialog(
        onDismissRequest = onClose,
        title = { Text(t.title, maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_by, t.author.ifBlank { stringResource(R.string.community_anonymous) }), style = MaterialTheme.typography.bodySmall)
                val toy = t.toy
                // Opening a card shows a still. Running the toy is Preview's job, started by a tap, on its own thread.
                var previewing by remember(t.id) { mutableStateOf(false) }
                if (toy != null && previewing) ToyPreviewPanel(toy, Modifier.height(300.dp).testTag("community-preview"), interactive = t.kind == CommunityKind.TOY)
                else if (toy != null) {
                    val still = remember(t.id, toy) { ToyStill.cells(toy) ?: IntArray(CELLS) }
                    Column(Modifier.fillMaxWidth().testTag("community-still"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MatrixDisc(still, Modifier.height(240.dp))
                        Button(onClick = { previewing = true }, modifier = Modifier.testTag("detail-preview")) { Text(stringResource(R.string.community_preview)) }
                    }
                }
                else Text(stringResource(R.string.community_loading), modifier = Modifier.testTag("community-loading"))
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { controller.install(t) }, enabled = !installed, modifier = Modifier.testTag("detail-install")) {
                    Text(stringResource(if (installed) R.string.community_installed else R.string.community_install))
                }
                if (mine) TextButton(onClick = { controller.deleteMine(t, onClose) }, modifier = Modifier.testTag("detail-delete")) { Text(stringResource(R.string.community_delete_mine)) }
                else TextButton(onClick = onReport, modifier = Modifier.testTag("detail-report")) { Text(stringResource(R.string.community_report)) }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.community_close)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportDialog(t: GalleryToy, controller: CommunityController, onDone: () -> Unit) {
    var reason by remember { mutableStateOf<String?>(null) }
    CommunityAlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.community_report_title)) },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in ToyGalleryClient.REASONS) FilterChip(
                    selected = reason == r, onClick = { reason = r },
                    label = { Text(stringResource(reasonRes(r))) }, modifier = Modifier.testTag("reason-$r"),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { reason?.let { controller.report(t, it, onDone) } }, enabled = reason != null && !controller.busy, modifier = Modifier.testTag("report-submit")) {
                Text(stringResource(R.string.community_report))
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.community_cancel)) } },
    )
}

private fun reasonRes(r: String) = when (r) {
    "inappropriate" -> R.string.community_reason_inappropriate
    "broken" -> R.string.community_reason_broken
    "spam" -> R.string.community_reason_spam
    else -> R.string.community_reason_other
}
