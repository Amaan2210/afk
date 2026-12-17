package io.github.amaankhan63.afk.ui.settings.sections

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import io.github.amaankhan63.afk.data.settings.NotificationPrefs

/**
 * One switch for all session notifications, then one per kind, greyed while all are off;
 * [onChange] applies a change to the saved ones.
 * [onSound] opens Android's own settings for the app, where each kind's sound is chosen.
 */
@Composable
internal fun NotificationsSection(
    prefs: NotificationPrefs,
    onChange: ((NotificationPrefs) -> NotificationPrefs) -> Unit,
    onSound: () -> Unit = {}
) {
    SettingsGroup("Notifications") {
        SwitchRow(
            title = "Notifications",
            checked = prefs.enabled,
            onChange = { on -> onChange { it.copy(enabled = on) } }
        )
        RowDivider()
        SwitchRow(
            title = "Needs your input",
            checked = prefs.needsInput,
            onChange = { on -> onChange { it.copy(needsInput = on) } },
            enabled = prefs.enabled
        )
        RowDivider()
        SwitchRow(
            title = "Finished",
            checked = prefs.finished,
            onChange = { on -> onChange { it.copy(finished = on) } },
            enabled = prefs.enabled
        )
        RowDivider()
        SwitchRow(
            title = "Sub-agent finished",
            checked = prefs.subagents,
            onChange = { on -> onChange { it.copy(subagents = on) } },
            enabled = prefs.enabled
        )
        RowDivider()
        SettingRow(
            title = "Sound and vibration",
            modifier = Modifier.clickable(role = Role.Button, onClick = onSound),
            note = "Choose a sound for each kind in Android's settings"
        )
    }
}
