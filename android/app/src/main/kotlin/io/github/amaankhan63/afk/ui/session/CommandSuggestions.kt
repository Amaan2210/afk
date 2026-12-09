package io.github.amaankhan63.afk.ui.session

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.SlashCommand

/** The most suggestions listed at once. */
private const val MAX_SUGGESTIONS = 8

/**
 * The commands to suggest for the composer's [text]: none unless it is a slash and a name being
 * typed (no space yet). Names starting with what is typed come first, then names holding it
 * (`/commit` finds `commit-commands:commit`). A name typed out in full, with no other match,
 * needs no list.
 */
internal fun commandSuggestions(commands: List<SlashCommand>, text: String): List<SlashCommand> {
    if (!text.startsWith("/")) return emptyList()
    val typed = text.drop(1)
    if (typed.any(Char::isWhitespace)) return emptyList()
    val query = typed.lowercase()
    val starting = commands.filter { it.name.lowercase().startsWith(query) }
    val holding = commands.filter { it !in starting && query in it.name.lowercase() }
    val found = starting + holding
    if (found.size == 1 && found.single().name == typed) return emptyList()
    return found.take(MAX_SUGGESTIONS)
}

/** [suggestions] above the composer; a tap on one calls [onPick] with its name. */
@Composable
fun CommandSuggestions(
    suggestions: List<SlashCommand>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .border(1.dp, colors.outline, shape),
        shape = shape,
        color = colors.surfaceContainerHigh
    ) {
        LazyColumn(Modifier.heightIn(max = 240.dp)) {
            items(suggestions, key = { it.name }) { command ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(command.name) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "/${command.name}",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    command.description?.let {
                        Text(
                            text = it,
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
