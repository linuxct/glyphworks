package space.linuxct.glyphworks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.ui.theme.GlyphSwitch
import space.linuxct.glyphworks.ui.theme.glyphCorner

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(
        Modifier.padding(top = 8.dp, bottom = 10.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f),
    )
}

@Composable
internal fun SettingsSection(label: String) {
    SettingsDivider()
    Text(
        label, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp),
    )
}

@Composable
internal fun SettingsHint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

@Composable
private fun SettingsRow(
    title: String,
    summary: String?,
    modifier: Modifier,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@Composable
internal fun SettingsLink(
    title: String,
    summary: String? = null,
    icon: ImageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
    preview: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    SettingsRow(title, summary, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        preview?.invoke()
        Icon(icon, contentDescription = null)
    }
}

@Composable
internal fun SettingsDisclosure(
    title: String,
    summary: String? = null,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    Column(Modifier.bringIntoViewRequester(requester)) {
        SettingsRow(
            title, if (expanded) null else summary,
            Modifier.clickable(role = Role.Button) { expanded = !expanded }.semantics {
                if (expanded) {
                    collapse {
                        expanded = false
                        true
                    }
                } else {
                    expand {
                        expanded = true
                        true
                    }
                }
            },
        ) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
        }
        if (expanded) {
            content()
            LaunchedEffect(requester) { requester.bringIntoView() }
        }
    }
}

@Composable
internal fun SettingsSwitch(
    title: String,
    checked: Boolean,
    summary: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsRow(title, summary, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)) {
        GlyphSwitch(checked = checked, onCheckedChange = null)
    }
}

/** Non-scrolling grid inside the dialog's scroll area. Labels can wrap and grow with system text. */
@Composable
internal fun <T> MatrixChoices(
    options: List<T>,
    label: @Composable (T) -> String,
    selected: (T) -> Boolean,
    frame: (T) -> IntArray,
    multiple: Boolean = false,
    onChoose: (T) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = when {
            options.size == 3 && maxWidth >= 262.dp * scale -> 3
            multiple && maxWidth >= 304.dp * scale -> 3
            maxWidth >= 174.dp * scale -> 2
            else -> 1
        }
        Column(
            if (multiple) Modifier else Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (row in options.chunked(columns)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (id in row) {
                        MatrixChoice(
                            label(id), frame(id), selected(id), multiple,
                            Modifier.weight(1f).fillMaxHeight(),
                        ) { onChoose(id) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun MatrixChoice(
    label: String,
    frame: IntArray,
    checked: Boolean,
    multiple: Boolean,
    modifier: Modifier,
    onChoose: () -> Unit,
) {
    val action = if (multiple) {
        Modifier.toggleable(checked, role = Role.Checkbox) { onChoose() }
    } else {
        Modifier.selectable(checked, role = Role.RadioButton, onClick = onChoose)
    }
    val colors = MaterialTheme.colorScheme
    val shape = glyphCorner(14.dp, 20.dp)
    val size = Core.glyphLink.size
    val tint = if (checked) colors.primary.copy(alpha = 0.12f) else colors.onSurface.copy(alpha = 0.055f)
    val outline = if (checked) Modifier.border(1.5.dp, colors.primary, shape) else Modifier
    Box(
        modifier.clip(shape).background(tint).then(outline).then(action),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ToyThumbnail(frame, size, Modifier.size(if (multiple) 48.dp else 60.dp))
            Text(
                label, style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center, color = colors.onSurface,
            )
        }
        if (checked) {
            Icon(
                Icons.Outlined.Check, contentDescription = null,
                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)
                    .size(16.dp).background(colors.primary, CircleShape).padding(2.dp),
                tint = colors.onPrimary,
            )
        }
    }
}
