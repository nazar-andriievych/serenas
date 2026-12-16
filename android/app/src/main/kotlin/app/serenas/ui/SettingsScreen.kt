package app.serenas.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.serenas.R

/**
 * D76: the overflow menu opens settings. Where the data comes from (each row opens the system
 * permission screen, D80), the weekly notification, how the number is counted, what is stored
 * and a report for the developer (D82, replaces the hidden diagnostics).
 */
@Composable
fun SettingsScreen(ui: UiState, actions: Actions) {
    LazyColumn(
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { TopBar(stringResource(R.string.settings_title), onBack = actions::back) }
        item { SourcesCard(ui, actions) }
        item { NotificationsCard(ui, actions) }
        item { TextCard(R.string.settings_how_title, R.array.settings_how) }
        item { TextCard(R.string.settings_privacy_title, R.array.settings_privacy) }
        item { HelpCard(actions) }
        item { VersionFooter() }
    }
}

/**
 * Each row opens the system screen where the access was given, so the person can see and change
 * exactly what the app may read (D80). A missing access is shown in terracotta with "Grant";
 * a given one in plain grey, since it needs no attention (green is kept for lived time, D67).
 */
@Composable
private fun SourcesCard(ui: UiState, actions: Actions) {
    RowsCard(stringResource(R.string.settings_sources)) {
        SettingRow(
            title = stringResource(R.string.settings_usage),
            subtitle = stringResource(if (ui.usageAccess) R.string.settings_usage_ok else R.string.setup_usage_why),
            warning = !ui.usageAccess,
            onClick = actions::openUsageAccess,
        ) { Status(if (ui.usageAccess) R.string.settings_on else R.string.grant, warning = !ui.usageAccess) }
        Divider()

        val hasSleep = (ui.snapshot?.health?.sleep?.size ?: 0) > 0
        val healthSubtitle = when {
            ui.healthInstallable -> R.string.settings_health_install
            !ui.healthAvailable -> R.string.settings_health_unavailable
            ui.healthMissing -> R.string.settings_health_missing
            hasSleep -> R.string.settings_health_ok
            else -> R.string.settings_health_no_sleep
        }
        SettingRow(
            title = stringResource(R.string.settings_health),
            subtitle = stringResource(healthSubtitle),
            warning = ui.healthAvailable && ui.healthMissing,
            onClick = when {
                ui.healthInstallable -> actions::installHealth
                !ui.healthAvailable -> null
                ui.healthMissing -> actions::requestHealth
                else -> actions::openHealthPermissions
            },
        ) {
            when {
                ui.healthInstallable -> Status(R.string.install)
                !ui.healthAvailable -> Unit
                ui.healthMissing -> Status(R.string.grant, warning = true)
                else -> Status(R.string.settings_on)
            }
        }
    }
}

/** D82: the person sends the developer a text report themselves; nothing leaves the phone otherwise. */
@Composable
private fun HelpCard(actions: Actions) {
    RowsCard(null) {
        SettingRow(stringResource(R.string.report_title), stringResource(R.string.report_subtitle), warning = false, onClick = actions::reportProblem) {}
    }
}

@Composable
private fun NotificationsCard(ui: UiState, actions: Actions) {
    RowsCard(stringResource(R.string.settings_notifications)) {
        val blocked = ui.weeklyEnabled && !ui.notificationsAllowed
        SettingRow(
            title = stringResource(R.string.weekly_channel),
            subtitle = stringResource(if (blocked) R.string.settings_weekly_blocked else R.string.settings_weekly_when),
            warning = blocked,
            onClick = if (blocked) actions::openNotificationSettings else ({ actions.setWeekly(!ui.weeklyEnabled) }),
            chevron = false,
        ) { AppSwitch(checked = ui.weeklyEnabled, onCheckedChange = actions::setWeekly) }
    }
}

/** A card of short paragraphs: how the number is counted, what is stored. */
@Composable
private fun TextCard(title: Int, paragraphs: Int) {
    SectionCard(stringResource(title)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (p in stringArrayResource(paragraphs)) {
                Text(p, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** App name and version, with the sundial motto the name comes from (Latin only, D83). */
@Composable
private fun VersionFooter() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            stringResource(R.string.settings_version, stringResource(R.string.app_name), version),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.motto),
            style = MaterialTheme.typography.bodySmall,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A card of tappable rows. Rows span the full card width, so the touch feedback reaches its edges;
 * their text keeps the cards' content edge.
 */
@Composable
private fun RowsCard(label: String?, rows: @Composable () -> Unit) {
    SectionCard(null, contentPadding = 0.dp) {
        if (label != null) {
            // The row below has 10 dp of its own padding on top, so the gap to the label matches other cards.
            Text(label, Modifier.padding(start = CardPadding, end = CardPadding, top = CardPadding), style = CardLabel)
        }
        rows()
        if (label != null) Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    warning: Boolean,
    onClick: (() -> Unit)? = null,
    /** Only for rows that open another screen; a row that flips a switch has none. */
    chevron: Boolean = onClick != null,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = CardPadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle, style = MaterialTheme.typography.bodyMedium,
                color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        trailing()
        if (chevron) {
            Icon(
                painterResource(R.drawable.ic_chevron_right), contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp).size(20.dp),
            )
        }
    }
}

/** Off: a warm track with a grey thumb, in the palette rather than Material's lavender. */
@Composable
private fun AppSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.primary,
            checkedThumbColor = c.onPrimary,
            checkedBorderColor = c.primary,
            uncheckedTrackColor = c.surfaceContainerHighest,
            uncheckedThumbColor = c.onSurfaceVariant,
            uncheckedBorderColor = c.onSurfaceVariant.copy(alpha = 0.6f),
        ),
    )
}

@Composable
private fun Status(text: Int, warning: Boolean = false) {
    Text(
        stringResource(text), style = MaterialTheme.typography.bodyMedium,
        color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(horizontal = CardPadding), color = MaterialTheme.colorScheme.outlineVariant)
}
