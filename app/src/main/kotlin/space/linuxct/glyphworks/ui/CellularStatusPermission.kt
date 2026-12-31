package space.linuxct.glyphworks.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R

internal fun Context.hasCellularHardware(): Boolean =
    packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

internal fun Context.canPreviewCellular(): Boolean = hasCellularHardware() &&
    checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun CellularStatusPermission() {
    val context = LocalContext.current
    if (!remember(context) { context.hasCellularHardware() }) return
    val permission = Manifest.permission.READ_PHONE_STATE
    var granted by remember(context) { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
        Core.phoneStatus.refreshCellularPermission()
    }
    LifecycleResumeEffect(context) {
        granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        Core.phoneStatus.refreshCellularPermission()
        onPauseOrDispose {}
    }

    val title = stringResource(R.string.phone_status_cellular_permission)
    if (granted || denied) {
        SettingsLink(
            title,
            stringResource(if (granted) R.string.checklist_granted else R.string.information_app_permissions),
            icon = Icons.AutoMirrored.Outlined.OpenInNew,
        ) { openInformationSettings(context, appPermissionSettingsIntent(context)) }
    } else {
        SettingsLink(title, stringResource(R.string.checklist_tap_to_grant)) { request.launch(permission) }
    }
    if (!granted) SettingsHint(stringResource(R.string.phone_status_cellular_permission_needed))
}
