package space.linuxct.glyphworks.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.automation.ToyCommandReceiver
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.ui.theme.GlyphAlertDialog

private fun setExternalControl(context: Context, prefs: Prefs, enabled: Boolean) {
    // Revoke access to already queued commands as well as future manifest deliveries.
    if (!enabled) {
        prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, false)
        prefs.remove(PrefKeys.EXTERNAL_KEY_OWNERSHIP)
    }
    context.packageManager.setComponentEnabledSetting(
        ComponentName(context, ToyCommandReceiver::class.java),
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
    if (enabled) prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, true)
}

internal fun requestGlyphWorksService(prefs: Prefs) {
    prefs.remove(PrefKeys.EXTERNAL_KEY_OWNERSHIP)
    prefs.putBoolean(PrefKeys.USE_ACCESSIBILITY_SERVICE, true)
}

@Composable
internal fun AutomationSettings(prefs: Prefs = Core.prefs) {
    val context = LocalContext.current
    val allowed by rememberPref(PrefKeys.EXTERNAL_CONTROL_ENABLED, prefs) {
        it.getBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, PrefKeys.EXTERNAL_CONTROL_ENABLED_DEF)
    }
    val wantsService by rememberPref(PrefKeys.USE_ACCESSIBILITY_SERVICE, prefs, PrefKeys::wantsAccessibility)
    val links = LocalUriHandler.current
    SectionHeader(stringResource(R.string.automation_section))
    SectionCard {
        item {
            SwitchRow(stringResource(R.string.automation_allow), stringResource(R.string.automation_allow_summary), allowed) {
                setExternalControl(context, prefs, it)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (wantsService) {
                    UseTaskerInstead(prefs)
                } else {
                    Text(stringResource(R.string.external_mapper_guidance), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = {
                        requestGlyphWorksService(prefs)
                        context.startActivity(Intent(context, DisclosureActivity::class.java))
                    }) { Text(stringResource(R.string.use_glyphworks_service)) }
                }
                if (allowed) TextButton(onClick = {
                    links.openUri("https://github.com/linuxct/glyphworks/blob/main/docs/AUTOMATION.md")
                }) { Text(stringResource(R.string.tasker_setup_guide)) }
            }
        }
    }
}

@Composable
internal fun UseTaskerInstead(prefs: Prefs = Core.prefs) {
    val context = LocalContext.current
    var confirming by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.use_tasker_instead)) }
    if (confirming) GlyphAlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.external_mapper_title)) },
        text = { Text(stringResource(R.string.external_mapper_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                setExternalControl(context, prefs, true)
                prefs.remove(PrefKeys.EXTERNAL_KEY_OWNERSHIP)
                prefs.putBoolean(PrefKeys.USE_ACCESSIBILITY_SERVICE, false)
                confirming = false
            }) { Text(stringResource(R.string.external_mapper_confirm_action)) }
        },
        dismissButton = {
            TextButton(onClick = { confirming = false }) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
