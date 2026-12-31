package space.linuxct.glyphworks.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.automation.ToyCommandReceiver
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog
import space.linuxct.glyphworks.ui.theme.GlyphRadioButton

private enum class Controls(
    val label: Int,
    val summary: Int,
    val icon: ImageVector,
    val service: Boolean,
    val commands: Boolean,
) {
    GLYPHWORKS(R.string.controls_glyphworks, R.string.controls_glyphworks_summary, Icons.Outlined.Key, true, false),
    SHARED(R.string.controls_shared, R.string.controls_shared_summary, Icons.Outlined.Hub, true, true),
    TASKER(R.string.controls_tasker, R.string.controls_tasker_summary, Icons.Outlined.Bolt, false, true),
    NEITHER(R.string.controls_neither, R.string.controls_neither_summary, Icons.Outlined.Block, false, false);

    fun applyTo(context: Context, prefs: Prefs) {
        // Revoke queued broadcasts before disabling the component. Grant access only once it's enabled.
        if (!commands) prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, false)
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, ToyCommandReceiver::class.java),
            if (commands) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        prefs.putBoolean(PrefKeys.USE_ACCESSIBILITY_SERVICE, service)
        prefs.remove(PrefKeys.EXTERNAL_KEY_OWNERSHIP)
        if (commands) prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, true)
    }
}

@Composable
internal fun AutomationSettings(prefs: Prefs = Core.prefs, onboarding: Boolean = false) {
    val context = LocalContext.current
    val commands by rememberPref(PrefKeys.EXTERNAL_CONTROL_ENABLED, prefs) {
        it.getBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, PrefKeys.EXTERNAL_CONTROL_ENABLED_DEF)
    }
    val service by rememberPref(PrefKeys.USE_ACCESSIBILITY_SERVICE, prefs, PrefKeys::wantsAccessibility)
    val current = Controls.entries.first { it.service == service && it.commands == commands }
    var pending by rememberSaveable { mutableStateOf<Controls?>(null) }
    val title = stringResource(R.string.toy_controls)
    if (onboarding) {
        TextButton(onClick = { pending = if (service) Controls.TASKER else current }) {
            Text(stringResource(if (service) R.string.use_tasker_instead else R.string.change_controls))
        }
    } else {
        SetupRow(title, stringResource(current.label), good = null, leading = Icons.Outlined.AccountTree) {
            pending = current
        }
    }
    val selected = pending ?: return
    val links = LocalUriHandler.current
    GlyphAlertDialog(
        modifier = settingsDialogModifier,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = { pending = null },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    for (mode in Controls.entries) {
                        val checked = mode == selected
                        Row(
                            Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton) { pending = mode }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrefIcon(mode.icon)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(mode.label), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(mode.summary), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            GlyphRadioButton(selected = checked, onClick = null)
                        }
                    }
                }
                SettingsDivider()
                SettingsLink(stringResource(R.string.tasker_setup_guide), icon = Icons.AutoMirrored.Outlined.OpenInNew) {
                    links.openUri("https://github.com/linuxct/glyphworks/blob/main/docs/AUTOMATION.md")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selected != current, onClick = {
                pending = null
                selected.applyTo(context, prefs)
                if (!onboarding && selected.service && !current.service && !isEssentialKeyServiceEnabled(context)) {
                    context.startActivity(Intent(context, DisclosureActivity::class.java))
                }
            }) { Text(stringResource(R.string.controls_apply)) }
        },
        dismissButton = {
            TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun externalControlGuidance(): String {
    val commands by rememberPref(PrefKeys.EXTERNAL_CONTROL_ENABLED) {
        it.getBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, PrefKeys.EXTERNAL_CONTROL_ENABLED_DEF)
    }
    return stringResource(if (commands) R.string.external_mapper_guidance else R.string.controls_neither_summary)
}
