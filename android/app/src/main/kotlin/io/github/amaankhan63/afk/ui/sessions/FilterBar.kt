package io.github.amaankhan63.afk.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.SessionKind
import io.github.amaankhan63.afk.data.sessions.NO_GROUP
import io.github.amaankhan63.afk.data.sessions.SessionFilter
import io.github.amaankhan63.afk.data.sessions.SessionGroup
import io.github.amaankhan63.afk.data.sessions.StateFilter
import io.github.amaankhan63.afk.ui.components.agentColor
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

private val AGENTS = listOf(SessionKind.claude, SessionKind.codex, SessionKind.shell)

/**
 * The list's filters, as three drop-downs in one row: Group, Status and Type. Each names its
 * choice once one is made. Status has a dot while some session needs the owner ([counts]).
 * [onNewGroup] asks for a new group's name.
 */
@Composable
fun FilterBar(
    filter: SessionFilter,
    counts: Map<StateFilter, Int>,
    groups: List<SessionGroup>,
    groupCounts: Map<String, Int>,
    onFilter: (SessionFilter) -> Unit,
    onNewGroup: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        GroupFilter(filter, groups, groupCounts, onFilter, onNewGroup)
        StatusFilter(filter, counts, onFilter)
        TypeFilter(filter, onFilter)
    }
}

@Composable
private fun GroupFilter(
    filter: SessionFilter,
    groups: List<SessionGroup>,
    counts: Map<String, Int>,
    onFilter: (SessionFilter) -> Unit,
    onNewGroup: () -> Unit
) {
    val chosen = filter.group
    val label = when (chosen) {
        null -> "Group"
        NO_GROUP -> "No group"
        else -> groups.find { it.id == chosen }?.name ?: "Group"
    }
    DropFilter(label, selected = chosen != null) { close ->
        fun pick(group: String?) {
            onFilter(filter.copy(group = group))
            close()
        }
        Choice("All groups", counts.values.sum(), chosen == null) { pick(null) }
        groups.forEach { g -> Choice(g.name, counts[g.id] ?: 0, chosen == g.id) { pick(g.id) } }
        Choice("No group", counts[NO_GROUP] ?: 0, chosen == NO_GROUP) { pick(NO_GROUP) }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("New group…", color = MaterialTheme.colorScheme.primary) },
            leadingIcon = {
                Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
            },
            onClick = {
                close()
                onNewGroup()
            }
        )
    }
}

@Composable
private fun StatusFilter(
    filter: SessionFilter,
    counts: Map<StateFilter, Int>,
    onFilter: (SessionFilter) -> Unit
) {
    val waiting = (counts[StateFilter.NeedsYou] ?: 0) > 0
    val label = if (filter.state == StateFilter.All) "Status" else stateName(filter.state)
    DropFilter(label, selected = filter.state != StateFilter.All, dot = waiting) { close ->
        StateFilter.entries
            // Hidden only while a session is hidden, or while it is the choice.
            .filter { it != StateFilter.Hidden || (counts[it] ?: 0) > 0 || filter.state == it }
            .forEach { state ->
                val amber = state == StateFilter.NeedsYou && waiting
                Choice(
                    name = stateName(state),
                    count = counts[state] ?: 0,
                    chosen = filter.state == state,
                    color = if (amber) LocalAfkPalette.current.amber else Color.Unspecified
                ) {
                    onFilter(filter.copy(state = state))
                    close()
                }
            }
    }
}

/** Any number of kinds; none ticked lists every kind. The menu stays open while ticking. */
@Composable
private fun TypeFilter(filter: SessionFilter, onFilter: (SessionFilter) -> Unit) {
    val label = when (filter.agents.size) {
        0 -> "Type"
        1 -> kindName(filter.agents.single())
        else -> "${filter.agents.size} types"
    }
    DropFilter(label, selected = filter.agents.isNotEmpty()) {
        AGENTS.forEach { kind ->
            val ticked = kind in filter.agents
            val toggle = {
                val agents = if (ticked) filter.agents - kind else filter.agents + kind
                onFilter(filter.copy(agents = agents))
            }
            DropdownMenuItem(
                text = { Text(kindName(kind), color = LocalAfkPalette.current.agentColor(kind)) },
                leadingIcon = { Checkbox(checked = ticked, onCheckedChange = { toggle() }) },
                onClick = toggle
            )
        }
    }
}

/** A filter's button and its menu; [items] get a call that closes the menu. */
@Composable
private fun DropFilter(
    label: String,
    selected: Boolean,
    dot: Boolean = false,
    items: @Composable (close: () -> Unit) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected || open,
            onClick = { open = true },
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (dot) {
                        Box(
                            Modifier.size(7.dp)
                                .background(LocalAfkPalette.current.amber, CircleShape)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(label, maxLines = 1)
                }
            },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items { open = false }
        }
    }
}

/** One choice of a menu that picks one: a tick when [chosen], and its [count] at the end. */
@Composable
private fun Choice(
    name: String,
    count: Int,
    chosen: Boolean,
    color: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(name, color = color) },
        leadingIcon = {
            if (chosen) {
                Icon(Icons.Default.Check, "Chosen", tint = MaterialTheme.colorScheme.primary)
            } else {
                Spacer(Modifier.size(24.dp))
            }
        },
        trailingIcon = { Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = onClick
    )
}

internal fun stateName(state: StateFilter): String = when (state) {
    StateFilter.All -> "All"
    StateFilter.NeedsYou -> "Needs you"
    StateFilter.Working -> "Working"
    StateFilter.Done -> "Done"
    StateFilter.Hidden -> "Hidden"
}

private fun kindName(kind: SessionKind): String = when (kind) {
    SessionKind.claude -> "Claude"
    SessionKind.codex -> "Codex"
    SessionKind.shell -> "Shell"
}
