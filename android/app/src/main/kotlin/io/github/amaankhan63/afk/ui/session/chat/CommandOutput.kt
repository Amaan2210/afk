package io.github.amaankhan63.afk.ui.session.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** The lines a slash command's output shows until it is opened. */
internal const val OUTPUT_FOLDED_LINES = 6

private val OUTPUT_SHAPE = RoundedCornerShape(10.dp)

/**
 * The line under the output: how much is folded away, how to fold it again, or null when it is
 * short enough to show whole. Folded:
 * `… 6 of 40 lines shown · tap for all`.
 */
internal fun foldedHint(lines: Int, open: Boolean): String? = when {
    open && lines > OUTPUT_FOLDED_LINES -> "Tap to fold"
    open || lines <= OUTPUT_FOLDED_LINES -> null
    else -> "… $OUTPUT_FOLDED_LINES of $lines lines shown · tap for all"
}

/**
 * What a slash command printed, in a grey box across the row under the command, in small
 * fixed-width text. Longer than [OUTPUT_FOLDED_LINES] lines, it folds; a tap opens and folds it.
 */
@Composable
internal fun CommandOutput(text: String, key: String, modifier: Modifier = Modifier) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val lines = remember(text) { text.lines() }
    val hint = foldedHint(lines.size, open)
    val colors = MaterialTheme.colorScheme
    val tappable = lines.size > OUTPUT_FOLDED_LINES
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.surfaceContainerLow, OUTPUT_SHAPE)
            .then(
                if (tappable) {
                    Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = if (open) "Fold" else "Show all"
                    ) { open = !open }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = if (open) text else lines.take(OUTPUT_FOLDED_LINES).joinToString("\n"),
            color = colors.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall
        )
        hint?.let {
            Text(it, color = colors.primary, style = MaterialTheme.typography.labelSmall)
        }
    }
}
