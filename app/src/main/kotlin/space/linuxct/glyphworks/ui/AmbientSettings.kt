package space.linuxct.glyphworks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.RingerStatus
import space.linuxct.glyphworks.core.WeatherPrefs
import space.linuxct.glyphworks.core.ambient.AmbientAiApp
import space.linuxct.glyphworks.core.ambient.AmbientBackgrounds
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.core.weather.WeatherStatus
import space.linuxct.glyphworks.notifications.NotificationAccess
import space.linuxct.glyphworks.screens.PhoneStatusRenderer
import space.linuxct.glyphworks.screens.ambient.AmbientAiAppIcons
import space.linuxct.glyphworks.screens.ambient.PHONE_STATUS_OVERLAY_ORDER
import space.linuxct.glyphworks.screens.ambient.overlayPreferenceKey
import space.linuxct.glyphworks.ui.theme.GlyphDropdownMenu

private val backgroundLabels = mapOf(
    AmbientBackgrounds.TEXT_CLOCK to R.string.ambient_cycle_digital_clock,
    AmbientBackgrounds.ANALOG_CLOCK to R.string.ambient_cycle_analog_clock,
    AmbientBackgrounds.CONNECTION to R.string.ambient_cycle_connection,
    AmbientBackgrounds.BATTERY_TEXT to R.string.ambient_cycle_battery_text,
    AmbientBackgrounds.SPEED to R.string.ambient_cycle_speed,
    AmbientBackgrounds.TILT_BALL to R.string.ambient_cycle_tilt_ball,
    AmbientBackgrounds.PIXEL_CLOCK to R.string.ambient_cycle_pixel_clock,
    AmbientBackgrounds.BATTERY_GAUGE to R.string.ambient_cycle_battery_gauge,
    AmbientBackgrounds.SOLAR_PATH to R.string.ambient_cycle_solar_path,
    AmbientBackgrounds.MOON_PHASE to R.string.ambient_cycle_moon_phase,
    AmbientBackgrounds.NOTIFICATIONS to R.string.screen_notifications,
    AmbientBackgrounds.WEATHER to R.string.screen_weather,
)

@Composable
private fun ambientFlag(key: String, default: Boolean) = rememberPref(key) { it.getBoolean(key, default) }

@Composable
internal fun AmbientSettings(open: (String) -> Unit) {
    val selected by rememberPref(PrefKeys.AMBIENT_BACKGROUNDS) { AmbientBackgrounds.readSelection(it) }
    val automatic by ambientFlag(PrefKeys.AMBIENT_AUTO_CYCLE, PrefKeys.AMBIENT_AUTO_CYCLE_DEF)
    val night by ambientFlag(PrefKeys.AMBIENT_NIGHT_VISIBLE, PrefKeys.AMBIENT_NIGHT_VISIBLE_DEF)
    val shake by ambientFlag(PrefKeys.AMBIENT_SHAKE_ACTIVATE, PrefKeys.AMBIENT_SHAKE_ACTIVATE_DEF)
    val music by ambientFlag(PrefKeys.AMBIENT_USE_MUSIC, PrefKeys.AMBIENT_USE_MUSIC_DEF)
    val charging by ambientFlag(PrefKeys.AMBIENT_USE_CHARGING, PrefKeys.AMBIENT_USE_CHARGING_DEF)
    val ai by ambientFlag(PrefKeys.AMBIENT_SHOW_AI_APP, PrefKeys.AMBIENT_SHOW_AI_APP_DEF)
    val indicators = PHONE_STATUS_OVERLAY_ORDER.mapNotNull { kind ->
        val key = kind.overlayPreferenceKey()
        val mode by rememberPref(key) { it.getInt(key, 0) }
        if (mode > 0) stringResource(SCREEN_DISPLAY_NAMES.getValue(kind.id)) else null
    }

    SettingsLink(
        stringResource(R.string.ambient_cycle_backgrounds),
        when (selected.size) {
            0 -> stringResource(R.string.ambient_blank)
            1 -> stringResource(backgroundLabels.getValue(selected.first()))
            else -> stringResource(R.string.ambient_selected, selected.size)
        },
        preview = { SelectedBackgrounds(selected) },
    ) { open("ambient_displays") }
    if (selected.size > 1) {
        SettingsSwitch(stringResource(R.string.ambient_cycle_automatic), automatic) {
            Core.prefs.putBoolean(PrefKeys.AMBIENT_AUTO_CYCLE, it)
        }
    }
    if (selected.isNotEmpty()) {
        SettingsLink(
            stringResource(R.string.ambient_visibility),
            stringResource(when {
                shake && !night -> R.string.ambient_daytime_shake
                shake -> R.string.ambient_shake_only
                !night -> R.string.ambient_daytime
                else -> R.string.ambient_all_day
            }),
        ) { open("ambient_visibility") }
    }

    SettingsSection(stringResource(R.string.ambient_indicators))
    SettingsSwitch(stringResource(R.string.pref_ambient_music), music) {
        Core.prefs.putBoolean(PrefKeys.AMBIENT_USE_MUSIC, it)
    }
    SettingsSwitch(stringResource(R.string.pref_ambient_charging), charging) {
        Core.prefs.putBoolean(PrefKeys.AMBIENT_USE_CHARGING, it)
    }
    SettingsLink(
        stringResource(R.string.ambient_phone_status_title),
        if (indicators.isEmpty()) stringResource(R.string.ambient_phone_status_off) else indicators.joinToString(", "),
    ) { open("ambient_status") }
    SettingsLink(
        stringResource(R.string.pref_ambient_ai_app),
        stringResource(if (ai) R.string.ambient_on else R.string.ambient_phone_status_off),
    ) { open("ambient_ai") }

    SettingsDivider()
    SharedToySettings(selected, charging, open)
}

@Composable
private fun SelectedBackgrounds(selected: List<String>) {
    if (selected.isEmpty() || LocalDensity.current.fontScale > 1.15f) return
    val size = Core.glyphLink.size
    val frames = remember(size, selected) {
        val visible = if (selected.size > 3) selected.take(2) else selected
        ToyPreview(size, Core.prefs).use { preview -> visible.map(preview::ambientThumbnail) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        frames.forEach { ToyThumbnail(it, size, Modifier.size(32.dp)) }
        if (selected.size > frames.size) {
            Text(stringResource(R.string.ambient_additional, selected.size - frames.size), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SharedToySettings(selected: List<String>, charging: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val notifications = AmbientBackgrounds.NOTIFICATIONS in selected
    val weather = AmbientBackgrounds.WEATHER in selected
    val tick = if (notifications || weather) rememberInformationRefresh() else 0
    val weatherEnabled by ambientFlag(WeatherPrefs.ENABLED, false)
    val needsAccess = notifications && !remember(tick) { NotificationAccess.isGranted(context) }
    val needsWeather = weather && (!weatherEnabled || !remember(tick) { locationGranted(context) })
    val links = buildList {
        if (notifications) add("notifications")
        if (weather) add("weather")
        if (AmbientBackgrounds.PIXEL_CLOCK in selected) add("clock")
        if (charging || AmbientBackgrounds.BATTERY_GAUGE in selected) add("battery")
        add("visualizer")
    }
    val labels = links.associateWith { stringResource(SCREEN_DISPLAY_NAMES.getValue(it)) }
    val summary = when {
        needsAccess && needsWeather -> stringResource(R.string.ambient_setup_both)
        needsAccess -> stringResource(R.string.ambient_setup_notifications)
        needsWeather -> stringResource(R.string.information_weather_setup_action)
        else -> labels.values.joinToString(", ")
    }
    SettingsDisclosure(stringResource(R.string.pref_ambient_shared_settings), summary) {
        for ((id, label) in labels) {
            val status = when {
                id == "notifications" && needsAccess -> stringResource(R.string.ambient_notification_access)
                id == "weather" && !weatherEnabled -> stringResource(R.string.information_weather_setup_action)
                id == "weather" -> {
                    val snapshot = remember(tick) { Core.ports.weather.snapshot() }
                    if (snapshot.status == WeatherStatus.READY) null else stringResource(weatherStatusText(snapshot.status))
                }
                else -> null
            }
            SettingsLink(label, status) { open(id) }
        }
    }
}

@Composable
internal fun AmbientDisplayPicker() {
    val selected by rememberPref(PrefKeys.AMBIENT_BACKGROUNDS) { AmbientBackgrounds.readSelection(it) }
    val size = Core.glyphLink.size
    val frames = remember(size) {
        ToyPreview(size, Core.prefs).use { preview ->
            AmbientBackgrounds.orderedIds.associateWith(preview::ambientThumbnail)
        }
    }
    SettingsHint(stringResource(R.string.ambient_cycle_explanation))
    MatrixChoices(
        options = AmbientBackgrounds.orderedIds,
        label = { stringResource(backgroundLabels.getValue(it)) },
        selected = { it in selected },
        frame = frames::getValue,
        multiple = true,
    ) { id ->
        val next = if (id in selected) selected - id else selected + id
        Core.prefs.putString(PrefKeys.AMBIENT_BACKGROUNDS, AmbientBackgrounds.encode(next))
    }
    SettingsHint(stringResource(when (selected.size) {
        0 -> R.string.ambient_blank
        1 -> R.string.ambient_cycle_pick_more
        else -> R.string.ambient_cycle_automatic_hint
    }))
}

@Composable
internal fun AmbientVisibilitySettings() {
    val night by ambientFlag(PrefKeys.AMBIENT_NIGHT_VISIBLE, PrefKeys.AMBIENT_NIGHT_VISIBLE_DEF)
    val shake by ambientFlag(PrefKeys.AMBIENT_SHAKE_ACTIVATE, PrefKeys.AMBIENT_SHAKE_ACTIVATE_DEF)
    SettingsSwitch(stringResource(R.string.pref_ambient_night), night, stringResource(R.string.ambient_night_hours)) {
        Core.prefs.putBoolean(PrefKeys.AMBIENT_NIGHT_VISIBLE, it)
    }
    SettingsSwitch(stringResource(R.string.pref_ambient_shake), shake, stringResource(R.string.ambient_shake_hint)) {
        Core.prefs.putBoolean(PrefKeys.AMBIENT_SHAKE_ACTIVATE, it)
    }
}

@Composable
internal fun AiAppIconPreviews() {
    val size = Core.glyphLink.size
    FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (app in AmbientAiApp.entries) {
            val label = when (app) {
                AmbientAiApp.CHATGPT -> R.string.ai_app_chatgpt
                AmbientAiApp.CLAUDE -> R.string.ai_app_claude
                AmbientAiApp.GEMINI -> R.string.ai_app_gemini
            }
            val frame = remember(size, app) { AmbientAiAppIcons.thumbnail(size, app) }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToyThumbnail(frame, size, Modifier.size(60.dp).testTag("ai-icon-${app.name}"))
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

// Show the lit glyph even when the indicator is off or its live state is unavailable.
private val indicatorSample = PhoneStatusSnapshot(
    flashlight = true, hotspot = true, airplane = true, ringer = RingerStatus.SOUND,
)

@Composable
internal fun PhoneStatusOverlaySettings() {
    val size = Core.glyphLink.size
    SettingsHint(stringResource(R.string.ambient_phone_status_intro))
    val choices = listOf(
        stringResource(R.string.ambient_phone_status_off),
        stringResource(R.string.ambient_phone_status_changes),
        stringResource(R.string.ambient_phone_status_while_on),
        stringResource(R.string.ambient_phone_status_both),
    )
    for (kind in PHONE_STATUS_OVERLAY_ORDER) {
        val key = kind.overlayPreferenceKey()
        val modes = if (kind == PhoneStatusKind.RINGER) choices.take(2) else choices
        val selection by rememberPref(key) { it.getInt(key, 0) }
        var expanded by remember { mutableStateOf(false) }
        Box {
            SettingsLink(
                title = stringResource(SCREEN_DISPLAY_NAMES.getValue(kind.id)),
                summary = modes.getOrElse(selection) { modes.first() },
                icon = Icons.Outlined.ExpandMore,
                preview = {
                    val frame = remember(size, kind) {
                        PhoneStatusRenderer.render(size, kind, indicatorSample, nowMs = 0)
                    }
                    ToyThumbnail(frame, size, Modifier.size(44.dp).testTag("status-icon-${kind.id}"))
                },
            ) { expanded = true }
            GlyphDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                modes.forEachIndexed { index, label ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            Core.prefs.putInt(key, index)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}
