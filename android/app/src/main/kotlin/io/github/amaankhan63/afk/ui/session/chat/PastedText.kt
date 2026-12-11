package io.github.amaankhan63.afk.ui.session.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

/** The lines a folded paste shows. */
private const val FOLDED_LINES = 6

private val PASTE_SHAPE = RoundedCornerShape(10.dp)

/**
 * What a paste becomes in the text Claude Code saves: `<pasted_content id="…">` … the same tag
 * closed. The id is Claude Code's own and means nothing to the user.
 */
private val PASTED = Regex(
    """<pasted_content(?:\s+id="[^"]*")?>\r?\n?([\s\S]*?)\r?\n?""" +
        """</pasted_content(?:\s+id="[^"]*")?>"""
)

/** A piece of a user's message: what they typed, or a block they pasted. */
internal sealed interface MessagePart {
    val text: String

    data class Typed(override val text: String) : MessagePart

    data class Pasted(override val text: String) : MessagePart
}

/**
 * [text] cut into what was typed and what was pasted, in order, the paste tags gone. Blank typed
 * pieces between them are left out.
 */
internal fun messageParts(text: String): List<MessagePart> {
    val parts = mutableListOf<MessagePart>()
    var from = 0
    fun typed(until: Int) {
        val piece = text.substring(from, until).trim('\n', '\r')
        if (piece.isNotBlank()) parts += MessagePart.Typed(piece)
    }
    for (match in PASTED.findAll(text)) {
        typed(match.range.first)
        parts += MessagePart.Pasted(match.groupValues[1])
        from = match.range.last + 1
    }
    typed(text.length)
    return parts
}

/** A user's message: typed text as it is, each paste in a box folded to a few lines. */
@Composable
internal fun MessageText(text: String, modifier: Modifier = Modifier) {
    val parts = messageParts(text)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEachIndexed { i, part ->
            when (part) {
                is MessagePart.Typed -> Text(
                    text = part.text,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium
                )

                is MessagePart.Pasted -> PastedBlock(part.text, key = "$i")
            }
        }
    }
}

/** A paste, under a "Pasted text" label; a tap opens it in full and folds it again. */
@Composable
private fun PastedBlock(text: String, key: String) {
    var open by rememberSaveable(key, text) { mutableStateOf(false) }
    val lines = text.lines().size
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .background(LocalAfkPalette.current.surface, PASTE_SHAPE)
            .clickable(role = Role.Button, onClickLabel = if (open) "Fold" else "Show all") {
                open = !open
            }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        val label = if (lines == 1) "Pasted text" else "Pasted text · $lines lines"
        Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(
            text = text,
            color = colors.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (open) Int.MAX_VALUE else FOLDED_LINES,
            overflow = TextOverflow.Ellipsis
        )
    }
}
