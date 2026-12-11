package io.github.amaankhan63.afk.ui.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette
import io.github.amaankhan63.afk.ui.util.humanBytes

/**
 * The files picked for the next message, one chip each, in a row that scrolls sideways: a ring
 * while it uploads, its size once on the laptop, and why it failed with a tap to try again. The ✕
 * removes a chip.
 */
@Composable
fun AttachmentChips(
    items: List<Attachment>,
    onRemove: (key: String) -> Unit,
    onRetry: (key: String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { item -> Chip(item, onRemove, onRetry) }
    }
}

@Composable
private fun Chip(item: Attachment, onRemove: (String) -> Unit, onRetry: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val failed = item.state == Attachment.State.Failed
    val small = MaterialTheme.typography.labelSmall
    Surface(
        shape = MaterialTheme.shapes.small,
        color = colors.surfaceContainerHigh,
        modifier = if (item.canRetry) Modifier.clickable { onRetry(item.key) } else Modifier
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (item.state == Attachment.State.Uploading) {
                CircularProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp
                )
            }
            Text(
                item.name,
                modifier = Modifier.widthIn(max = 160.dp),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = chipStatus(item),
                style = small,
                color = if (failed) LocalAfkPalette.current.amber else colors.onSurfaceVariant,
                maxLines = 1
            )
            Icon(
                Icons.Filled.Close,
                contentDescription = "Remove ${item.name}",
                modifier = Modifier
                    .size(32.dp)
                    .clickable { onRemove(item.key) }
                    .padding(8.dp),
                tint = colors.onSurfaceVariant
            )
        }
    }
}

/** What a chip says after the name: how far it got, its size, or why it failed. */
internal fun chipStatus(item: Attachment): String = when (item.state) {
    Attachment.State.Uploading -> "${(item.progress * 100).toInt()}%"

    Attachment.State.Done -> humanBytes(item.size)

    Attachment.State.Failed ->
        (item.error ?: "Failed") + if (item.canRetry) " · Retry" else ""
}
