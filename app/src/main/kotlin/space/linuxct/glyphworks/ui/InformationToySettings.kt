package space.linuxct.glyphworks.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.NotificationPrefs
import space.linuxct.glyphworks.core.WeatherPrefs
import space.linuxct.glyphworks.core.weather.WeatherCondition
import space.linuxct.glyphworks.core.weather.WeatherSnapshot
import space.linuxct.glyphworks.core.weather.WeatherStatus
import space.linuxct.glyphworks.notifications.NotificationAccess
import space.linuxct.glyphworks.notifications.NotificationSource
import space.linuxct.glyphworks.screens.NotificationsRenderer
import space.linuxct.glyphworks.screens.WeatherRenderer
import space.linuxct.glyphworks.ui.theme.GlyphSegmentedRow
import space.linuxct.glyphworks.ui.theme.glyphSegmentedColors
import space.linuxct.glyphworks.ui.theme.glyphSegmentedIcon
import space.linuxct.glyphworks.ui.theme.glyphSegmentedShape

/** Polls only in a resumed settings UI; all reads return cached data without fetching. */
@Composable
internal fun rememberInformationRefresh(): Int {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        NotificationSource.refreshAccess(context)
        // BaseApp reconciles weather on activity resume; opening display options only reads the cache.
        val job = scope.launch {
            while (isActive) {
                tick++
                delay(1_000L)
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    return tick
}

internal fun locationGranted(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun backgroundLocationGranted(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun openInformationSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.information_settings_unavailable, Toast.LENGTH_SHORT).show()
    }
}

@Composable
internal fun PlaybackSettings() {
    val context = LocalContext.current
    var granted by remember(context) { mutableStateOf(NotificationAccess.isGranted(context)) }
    LifecycleResumeEffect(context) {
        granted = NotificationAccess.isGranted(context)
        onPauseOrDispose { }
    }
    NotificationAccessLink(granted)
    SettingsHint(stringResource(R.string.playback_explanation))
    SettingsDivider()
    MediaPressSetting(stringResource(R.string.playback_media_control_hint))
}

@Composable
private fun NotificationAccessLink(granted: Boolean, connecting: Boolean = false) {
    val context = LocalContext.current
    SettingsLink(
        stringResource(R.string.information_notification_access),
        stringResource(when {
            !granted -> R.string.information_notification_allow
            connecting -> R.string.information_notification_connecting
            else -> R.string.checklist_granted
        }),
        icon = Icons.AutoMirrored.Outlined.OpenInNew,
    ) { openInformationSettings(context, NotificationAccess.settingsIntent(context)) }
}

@Composable
internal fun NotificationsSettings() {
    val context = LocalContext.current
    val style by rememberPref(NotificationPrefs.STYLE) { NotificationPrefs.style(it) }
    val tick = rememberInformationRefresh()
    val granted = remember(tick) { NotificationAccess.isGranted(context) }
    val count = remember(tick) { Core.ports.notifications.count() }
    val size = Core.glyphLink.size
    val frames = remember(size) {
        NotificationPrefs.styles.associateWith { NotificationsRenderer.renderFrame(size, 3, it) }
    }
    NotificationAccessLink(granted, connecting = count == null)
    if (!granted) SettingsHint(stringResource(R.string.information_notification_privacy))

    SettingsSection(stringResource(R.string.information_notification_style))
    MatrixChoices(
        options = NotificationPrefs.styles,
        label = {
            stringResource(when (it) {
                NotificationPrefs.ENVELOPE -> R.string.information_notification_envelope
                NotificationPrefs.DOT -> R.string.information_notification_dot
                NotificationPrefs.BELL -> R.string.information_notification_bell
                else -> R.string.information_notification_text
            })
        },
        selected = { style == it },
        frame = frames::getValue,
    ) { Core.prefs.putString(NotificationPrefs.STYLE, it) }
    if (style == NotificationPrefs.BELL) {
        SettingsHint(stringResource(R.string.information_notification_bell_hint))
    }
    SettingsDisclosure(stringResource(R.string.information_notification_count)) {
        SettingsHint(stringResource(R.string.information_notifications_explanation))
        SettingsHint(stringResource(R.string.information_notifications_display))
        if (granted) SettingsHint(stringResource(R.string.information_notification_privacy))
    }
}

@Composable
internal fun WeatherSettings(showDisplayOptions: Boolean = true) {
    val context = LocalContext.current
    val enabled by rememberPref(WeatherPrefs.ENABLED) { it.getBoolean(WeatherPrefs.ENABLED, false) }
    if (!enabled) SettingsHint(stringResource(R.string.information_weather_consent))
    SettingsSwitch(stringResource(R.string.information_weather_enable), enabled) {
        Core.prefs.putBoolean(WeatherPrefs.ENABLED, it)
    }
    if (enabled) {
        WeatherAccess()
        if (showDisplayOptions) WeatherDisplay()
    }
    SettingsLink(stringResource(R.string.information_weather_attribution), icon = Icons.AutoMirrored.Outlined.OpenInNew) {
        openInformationSettings(context, Intent(Intent.ACTION_VIEW, "https://open-meteo.com/".toUri()))
    }
}

@Composable
private fun WeatherAccess() {
    val context = LocalContext.current
    val tick = rememberInformationRefresh()
    val coarse = remember(tick) { locationGranted(context) }
    val background = remember(tick) { backgroundLocationGranted(context) }
    val permissions = { openInformationSettings(context, appPermissionSettingsIntent(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val foregroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        denied = !allowed
        Core.weather.onConfigurationChanged()
    }
    if (!coarse) {
        SettingsLink(
            stringResource(R.string.information_weather_location),
            stringResource(R.string.information_weather_location_prompt),
        ) { foregroundLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
        // Android stops showing the permission prompt after repeated denials.
        if (denied) {
            SettingsLink(stringResource(R.string.information_app_permissions), icon = Icons.AutoMirrored.Outlined.OpenInNew, onClick = permissions)
        }
        return
    }
    SettingsLink(
        stringResource(R.string.information_weather_location),
        stringResource(if (background) R.string.information_weather_always else R.string.information_weather_foreground_only),
        icon = Icons.AutoMirrored.Outlined.OpenInNew,
        onClick = permissions,
    )
    if (!background) SettingsHint(stringResource(R.string.information_weather_background_explanation))
    val snapshot = remember(tick) { Core.ports.weather.snapshot() }
    SettingsLink(
        stringResource(R.string.information_weather_refresh),
        stringResource(weatherStatusText(snapshot.status)),
        icon = Icons.Outlined.Refresh,
    ) { Core.weather.refresh() }
}

@Composable
private fun WeatherDisplay() {
    val fahrenheit by rememberPref(WeatherPrefs.UNIT) { WeatherPrefs.fahrenheit(it) }
    val showPressure by rememberPref(WeatherPrefs.SHOW_PRESSURE) { WeatherPrefs.showPressure(it) }
    val iconStyle by rememberPref(WeatherPrefs.ICON_STYLE) { WeatherPrefs.iconStyle(it) }
    val size = Core.glyphLink.size
    val frames = remember(size) {
        val sample = WeatherSnapshot(WeatherStatus.READY, 24.0, WeatherCondition.PARTLY_CLOUDY)
        listOf(WeatherPrefs.ORIGINAL, WeatherPrefs.NOTHING_INSPIRED).associateWith {
            WeatherRenderer.renderFrame(size, sample, elapsedMs = 0, iconStyle = it)
        }
    }

    SettingsSection(stringResource(R.string.information_weather_units))
    val selectedUnit = if (fahrenheit) 1 else 0
    NoRipple {
        GlyphSegmentedRow(selected = selectedUnit, count = 2, modifier = Modifier.fillMaxWidth(), onCard = true) {
            listOf(R.string.information_weather_celsius, R.string.information_weather_fahrenheit).forEachIndexed { index, label ->
                val selected = selectedUnit == index
                SegmentedButton(
                    selected = selected,
                    onClick = {
                        Core.prefs.putString(WeatherPrefs.UNIT, if (index == 0) WeatherPrefs.CELSIUS else WeatherPrefs.FAHRENHEIT)
                    },
                    shape = glyphSegmentedShape(index, 2),
                    colors = glyphSegmentedColors(selected, onCard = true),
                    icon = glyphSegmentedIcon(selected),
                ) { Text(stringResource(label)) }
            }
        }
    }
    SettingsSwitch(stringResource(R.string.information_weather_show_pressure), showPressure) {
        Core.prefs.putBoolean(WeatherPrefs.SHOW_PRESSURE, it)
    }
    SettingsSection(stringResource(R.string.information_weather_icon_design))
    MatrixChoices(
        options = frames.keys.toList(),
        label = {
            stringResource(if (it == WeatherPrefs.ORIGINAL) R.string.information_weather_icon_original
                else R.string.information_weather_icon_nothing_inspired)
        },
        selected = { iconStyle == it },
        frame = frames::getValue,
    ) { Core.prefs.putString(WeatherPrefs.ICON_STYLE, it) }
}

internal fun appPermissionSettingsIntent(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

internal fun weatherStatusText(status: WeatherStatus): Int = when (status) {
    WeatherStatus.DISABLED -> R.string.information_weather_status_disabled
    WeatherStatus.NO_PERMISSION -> R.string.information_weather_status_no_permission
    WeatherStatus.NO_LOCATION -> R.string.information_weather_status_no_location
    WeatherStatus.LOADING -> R.string.information_weather_status_loading
    WeatherStatus.UNAVAILABLE -> R.string.information_weather_status_unavailable
    WeatherStatus.READY -> R.string.information_weather_status_ready
    WeatherStatus.STALE -> R.string.information_weather_status_stale
}
