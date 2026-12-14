package io.github.amaankhan63.afk.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.BackgroundKind
import io.github.amaankhan63.afk.data.protocol.BackgroundTask
import io.github.amaankhan63.afk.ui.sessions.backgroundLabel
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette
import io.github.amaankhan63.afk.ui.util.relativeTime
import java.time.Instant

/**
 * A line over the Chat box while Claude runs shells or agents in the background: how many, the
 * one's description when there is one, and how long the oldest has run. Tapping it calls
 * [onClick]. Nothing shows while nothing runs.
 */
@Composable
fun BackgroundPill(
    tasks: List<BackgroundTask>,
    now: Instant,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = backgroundLabel(tasks) ?: return
    val colors = MaterialTheme.colorScheme
    val since = ranFor(tasks.first(), now)
    Surface(
        onClick = onClick,
        modifier = modifier.padding(horizontal = 14.dp, vertical = 4.dp).heightIn(min = 40.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                color = LocalAfkPalette.current.amber,
                strokeWidth = 1.5.dp
            )
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(label) }
                    withStyle(SpanStyle(color = colors.onSurfaceVariant)) {
                        tasks.singleOrNull()?.label?.takeIf { it.isNotBlank() }?.let {
                            append(" · $it")
                        }
                        if (since != null) append(" · $since")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * What runs in the background, each with its kind and how long it has run. An agent opens its
 * thread through [onOpenThread]; Show in Terminal calls [onShowTerminal].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundSheet(
    tasks: List<BackgroundTask>,
    now: Instant,
    onOpenThread: (threadId: String) -> Unit,
    onShowTerminal: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("Running in the background", style = MaterialTheme.typography.titleMedium)
            Text(
                "Claude reports on each one when it ends.",
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        tasks.forEach { task ->
            val agent = task.kind == BackgroundKind.agent
            ListItem(
                leadingContent = { KindTag(task.kind) },
                headlineContent = {
                    Text(
                        task.label.ifBlank { if (agent) "Agent" else "Shell" },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                supportingContent = if (agent) {
                    { Text("Opens its thread") }
                } else {
                    null
                },
                trailingContent = ranFor(task, now)?.let { { Text(it) } },
                modifier = if (agent) {
                    Modifier.clickable(role = Role.Button) {
                        onDismiss()
                        onOpenThread(agentThread(task.id))
                    }
                } else {
                    Modifier
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Close") }
            Button(
                onClick = {
                    onDismiss()
                    onShowTerminal()
                },
                modifier = Modifier.weight(1f)
            ) { Text("Show in Terminal") }
        }
    }
}

@Composable
private fun KindTag(kind: BackgroundKind) {
    val palette = LocalAfkPalette.current
    val agent = kind == BackgroundKind.agent
    val color = if (agent) palette.amber else MaterialTheme.colorScheme.primary
    Surface(
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f))
    ) {
        Text(
            if (agent) "Agent" else "Shell",
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Default
        )
    }
}

/** A sub-agent's thread is named after its transcript, `agent-<agentId>`. */
internal fun agentThread(agentId: String) = "agent-$agentId"

/** How long [task] has run, as "4m"; null under a minute. */
private fun ranFor(task: BackgroundTask, now: Instant): String? =
    relativeTime(task.startedAt, now).takeIf { it.isNotEmpty() && it != "now" }
