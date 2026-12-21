package io.github.amaankhan63.afk.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.Session
import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.protocol.SessionState
import io.github.amaankhan63.afk.data.sessions.SessionGroup
import io.github.amaankhan63.afk.ui.components.KillDialog
import io.github.amaankhan63.afk.ui.components.RenameDialog
import kotlinx.coroutines.launch

private enum class Step { Menu, Rename, Kill, Group, NewGroup }

/**
 * What a long press on [session] offers: a sheet with Move to a group ([groups], the one it is in
 * [groupId]; [onGroup] puts it in one or none, [onNewGroup] in a new one named so) and Rename;
 * while the session has not ended, Mute or Unmute notifications ([muted], [onMute]), Notify only
 * when all done for a Claude session ([allDone], [onAllDone]), Hide from phone or Show on phone
 * ([hidden], [onHide]) and Kill; Resume, for an agent session that can be picked up again, and
 * Delete once it has. Renaming and killing go through a dialog first; Delete calls [onKill] at
 * once: a kill of an ended session takes it off the list.
 */
@Composable
internal fun SessionActionsSheet(
    session: Session,
    onDismiss: () -> Unit,
    onRename: (name: String) -> Unit,
    onKill: () -> Unit,
    onResume: () -> Unit,
    muted: Boolean = false,
    onMute: (Boolean) -> Unit = {},
    hidden: Boolean = false,
    onHide: (Boolean) -> Unit = {},
    allDone: Boolean = false,
    onAllDone: (Boolean) -> Unit = {},
    groups: List<SessionGroup> = emptyList(),
    groupId: String? = null,
    onGroup: (groupId: String?) -> Unit = {},
    onNewGroup: (name: String) -> Unit = {}
) {
    var step by rememberSaveable(session.id) { mutableStateOf(Step.Menu) }
    when (step) {
        Step.Menu -> ActionsMenu(
            session = session,
            onDismiss = onDismiss,
            onRename = { step = Step.Rename },
            onGroup = { step = Step.Group },
            onKill = { step = Step.Kill },
            onResume = {
                onResume()
                onDismiss()
            },
            muted = muted,
            onMute = {
                onMute(!muted)
                onDismiss()
            },
            hidden = hidden,
            onHide = {
                onHide(!hidden)
                onDismiss()
            },
            allDone = allDone,
            onAllDone = {
                onAllDone(!allDone)
                onDismiss()
            },
            onDelete = {
                onKill()
                onDismiss()
            }
        )

        Step.Rename -> RenameDialog(
            current = session.name,
            onDismiss = onDismiss,
            onRename = {
                onRename(it)
                onDismiss()
            }
        )

        Step.Group -> MoveToGroupSheet(
            sessionName = session.name,
            groups = groups,
            current = groupId,
            onPick = {
                onGroup(it)
                onDismiss()
            },
            onNewGroup = { step = Step.NewGroup },
            onDismiss = onDismiss
        )

        Step.NewGroup -> GroupNameDialog(
            current = "",
            onDismiss = onDismiss,
            onDone = {
                onNewGroup(it)
                onDismiss()
            }
        )

        Step.Kill -> KillDialog(
            name = session.name,
            onDismiss = onDismiss,
            onKill = {
                onKill()
                onDismiss()
            }
        )
    }
}

/** What the action that turns a session's notifications off, or back on, is called. */
internal fun muteLabel(muted: Boolean) = if (muted) "Unmute notifications" else "Mute notifications"

/** The switch that keeps a session's notices for when nothing is left to do. */
internal const val ALL_DONE_LABEL = "Notify only when all done"

/** What that switch says under its name. */
internal const val ALL_DONE_NOTE = "Not when a shell or agent ends. Questions still notify."

/** Whether a session offers [ALL_DONE_LABEL]: only an agent's background work is known. */
internal fun Session.offersAllDone() =
    (kind == SessionKind.claude || kind == SessionKind.codex) && state != SessionState.ended

/** What the action that hides a session from the phone's list, or shows it again, is called. */
internal fun hideLabel(hidden: Boolean) = if (hidden) "Show on phone" else "Hide from phone"

/** What the hide action says under its name: the laptop is not touched. */
internal const val HIDE_NOTE = "Keeps running on the laptop"

/** The daemon resumes an ended session from its agent's own session id. */
internal fun Session.canResume() = state == SessionState.ended && agentSessionId != null

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionsMenu(
    session: Session,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onGroup: () -> Unit,
    onKill: () -> Unit,
    onResume: () -> Unit,
    muted: Boolean,
    onMute: () -> Unit,
    hidden: Boolean,
    onHide: () -> Unit,
    allDone: Boolean,
    onAllDone: () -> Unit,
    onDelete: () -> Unit
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // The sheet slides away before the action's dialog shows or the action runs.
    val afterHiding = { action: () -> Unit ->
        scope.launch { sheet.hide() }.invokeOnCompletion { action() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Text(
            text = session.name,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium
        )
        Action("Move to a group…") { afterHiding(onGroup) }
        Action("Rename") { afterHiding(onRename) }
        if (session.state != SessionState.ended) {
            Action(muteLabel(muted)) { afterHiding(onMute) }
            if (session.offersAllDone()) {
                Action(ALL_DONE_LABEL, note = ALL_DONE_NOTE, checked = allDone) {
                    afterHiding(onAllDone)
                }
            }
            Action(hideLabel(hidden), note = HIDE_NOTE.takeUnless { hidden }) {
                afterHiding(onHide)
            }
            Action("Kill", color = MaterialTheme.colorScheme.error) { afterHiding(onKill) }
        }
        if (session.canResume()) Action("Resume") { afterHiding(onResume) }
        if (session.state == SessionState.ended) {
            Action("Delete", color = MaterialTheme.colorScheme.error) { afterHiding(onDelete) }
        }
    }
}

@Composable
private fun Action(
    label: String,
    color: Color = Color.Unspecified,
    note: String? = null,
    checked: Boolean? = null,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(label, color = color) },
        supportingContent = note?.let { { Text(it) } },
        trailingContent = checked?.let { { Checkbox(checked = it, onCheckedChange = null) } },
        modifier = if (checked == null) {
            Modifier.clickable(role = Role.Button, onClick = onClick)
        } else {
            Modifier.toggleable(value = checked, role = Role.Checkbox) { onClick() }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}
