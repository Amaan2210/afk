package io.github.amaankhan63.afk.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.sessions.GROUP_NAME_MAX
import io.github.amaankhan63.afk.data.sessions.SessionGroup
import io.github.amaankhan63.afk.ui.components.RenameDialog
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

/**
 * A group's heading in the list: a tap folds it shut or opens it. It names the group (or "No
 * group"), counts its sessions and those that need the owner; a group's ⋯ menu renames, moves and
 * deletes it.
 */
@Composable
internal fun GroupHeading(
    section: SessionSection,
    onToggleFold: () -> Unit,
    onRename: () -> Unit,
    onMove: (by: Int) -> Unit,
    onDelete: () -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    modifier: Modifier = Modifier
) {
    val group = section.group
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(
                enabled = group != null,
                role = Role.Button,
                onClickLabel = if (section.folded) "Open" else "Fold"
            ) { onToggleFold() }
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val open = group == null || !section.folded
        val closed = Icons.AutoMirrored.Filled.KeyboardArrowRight
        Icon(
            if (open) Icons.Default.KeyboardArrowDown else closed,
            contentDescription = null,
            tint = colors.onSurfaceVariant
        )
        Spacer(Modifier.width(6.dp))
        // Name and counts take the free width, so the menu sits at the right edge.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = (group?.name ?: "No group").uppercase(),
                modifier = Modifier.weight(1f, fill = false),
                color = if (group == null) colors.onSurfaceVariant else colors.onSurface,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "${section.sessions.size}",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium
            )
            if (section.needsYou > 0) {
                Text(
                    " · ${section.needsYou} needs you",
                    color = LocalAfkPalette.current.amber,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        if (group != null) {
            GroupMenu(group.name, onRename, onMove, onDelete, canMoveUp, canMoveDown)
        }
    }
}

@Composable
private fun GroupMenu(
    name: String,
    onRename: () -> Unit,
    onMove: (by: Int) -> Unit,
    onDelete: () -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "$name options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun item(label: String, enabled: Boolean, run: () -> Unit) {
                DropdownMenuItem(
                    text = { Text(label) },
                    enabled = enabled,
                    onClick = {
                        open = false
                        run()
                    }
                )
            }
            item("Rename", enabled = true, run = onRename)
            item("Move up", enabled = canMoveUp) { onMove(-1) }
            item("Move down", enabled = canMoveDown) { onMove(1) }
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    open = false
                    onDelete()
                }
            )
        }
    }
}

/**
 * Where session [sessionName] goes: one of [groups], no group, or a new group (whose name
 * [onNewGroup] asks for). [current] is the id of the group it is in, null for none.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveToGroupSheet(
    sessionName: String,
    groups: List<SessionGroup>,
    current: String?,
    onPick: (groupId: String?) -> Unit,
    onNewGroup: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Move to a group",
            modifier = Modifier.padding(horizontal = 24.dp),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            sessionName,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
        groups.forEach { g -> GroupChoice(g.name, current == g.id) { onPick(g.id) } }
        GroupChoice("No group", current == null) { onPick(null) }
        HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        ListItem(
            headlineContent = { Text("New group…", color = MaterialTheme.colorScheme.primary) },
            leadingContent = {
                Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
            },
            modifier = Modifier.clickable(role = Role.Button, onClick = onNewGroup),
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}

@Composable
private fun GroupChoice(name: String, chosen: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name) },
        leadingContent = { RadioButton(selected = chosen, onClick = null) },
        modifier = Modifier.clickable(role = Role.RadioButton, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}

/** Asks for a group's name: a new group's when [current] is empty, else a new one for it. */
@Composable
internal fun GroupNameDialog(current: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val renaming = current.isNotEmpty()
    RenameDialog(
        current = current,
        onDismiss = onDismiss,
        onRename = onDone,
        title = if (renaming) "Rename group" else "New group",
        confirm = if (renaming) "Rename" else "Make",
        maxLength = GROUP_NAME_MAX
    )
}
