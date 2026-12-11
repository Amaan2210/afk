package io.github.amaankhan63.afk.ui.settings.sections

import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import io.github.amaankhan63.afk.ui.components.Dot
import io.github.amaankhan63.afk.ui.settings.SettingsUiState
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

/**
 * The paired laptop: its name, which a tap changes ([onRename]), and address, whether it stays
 * awake while agents work, Disconnect this phone or Connect it again ([onDisconnect]), and Unpair. The switch waits for the daemon's settings, and for its
 * answer to a change.
 */
@Composable
internal fun LaptopSection(
    state: SettingsUiState,
    onKeepAwake: (Boolean) -> Unit,
    onUnpair: () -> Unit,
    onRename: () -> Unit = {},
    onDisconnect: (Boolean) -> Unit = {},
    backgroundLimited: Boolean = false,
    onAllowBackground: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val palette = LocalAfkPalette.current
    SettingsGroup("Laptop") {
        SettingRow(
            title = state.hostname ?: "Not connected",
            // The name is the laptop's to keep, so it can only be changed while connected.
            modifier = if (state.connected) {
                Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = "Rename the laptop",
                    onClick = onRename
                )
            } else {
                Modifier
            },
            note = state.address?.let {
                if (state.connected) "Connected · $it · tap to rename" else it
            }
        ) {
            Dot(if (state.connected) palette.green else colors.outline)
        }
        RowDivider()
        SwitchRow(
            title = "Keep laptop awake while agents work",
            note = keepAwakeNote(state),
            checked = state.keepAwake == true,
            enabled = state.keepAwake != null && !state.keepAwakeBusy,
            onChange = onKeepAwake
        )
        RowDivider()
        val disconnected = state.settings.disconnected
        SettingRow(
            title = if (disconnected) "Connect this phone" else "Disconnect this phone",
            note = if (disconnected) {
                "Disconnected. Agents keep running on the laptop."
            } else {
                "Agents keep running. Connect again any time."
            },
            modifier = Modifier.clickable(role = Role.Button) { onDisconnect(!disconnected) }
        )
        RowDivider()
        SettingRow(
            title = "Run in the background",
            note = if (backgroundLimited) {
                "Android may pause AFK, so it drops the connection. Tap to allow."
            } else {
                "Allowed. AFK stays connected while you use other apps."
            },
            modifier = if (backgroundLimited) {
                Modifier.clickable(role = Role.Button, onClick = onAllowBackground)
            } else {
                Modifier
            }
        )
        RowDivider()
        // Set apart from Disconnect: this one does stop everything on the laptop.
        SettingRow(
            title = "Unpair",
            note = "Ends every session and stops AFK on the laptop",
            titleColor = colors.error,
            modifier = Modifier.clickable(role = Role.Button, onClick = onUnpair)
        )
    }
}

/**
 * What the keep-awake switch says under its title: while it is on, whether it holds the laptop
 * awake now or waits for an agent to work. Off and on again, it waits: nothing is working.
 */
internal fun keepAwakeNote(state: SettingsUiState): String {
    val release = "Releases ${state.graceMin} min after the last agent goes idle"
    return when {
        state.keepAwake != true || state.keepAwakeActive == null -> release
        state.keepAwakeActive -> "Keeping the laptop awake now. $release"
        else -> "Waiting for an agent to start working. $release"
    }
}
