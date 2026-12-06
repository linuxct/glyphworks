package space.linuxct.glyphworks.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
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
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        Core.phoneStatus.refreshCellularPermission()
    }
    LifecycleResumeEffect(context) {
        granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        Core.phoneStatus.refreshCellularPermission()
        onPauseOrDispose {}
    }

    val appPermissions = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
    SetupRow(
        title = stringResource(R.string.phone_status_cellular_permission),
        subtitle = stringResource(if (granted) R.string.checklist_granted else R.string.phone_status_cellular_permission_needed),
        good = granted,
    ) {
        if (granted) openInformationSettings(context, appPermissions) else request.launch(permission)
    }
    if (!granted) {
        // Recovers a permanently denied permission, which no longer opens the system prompt.
        TextButton(onClick = { openInformationSettings(context, appPermissions) }) {
            Text(stringResource(R.string.information_app_permissions))
        }
    }
}
