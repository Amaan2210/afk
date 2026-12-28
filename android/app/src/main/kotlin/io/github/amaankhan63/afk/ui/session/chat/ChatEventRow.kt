package io.github.amaankhan63.afk.ui.session.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.ChatEvent
import io.github.amaankhan63.afk.data.protocol.ChatKind
import io.github.amaankhan63.afk.ui.session.chat.markdown.Markdown
import io.github.amaankhan63.afk.ui.session.chat.markdown.MarkdownText
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

/** The widest a user's message gets, as a share of the row. */
private const val BUBBLE_WIDTH = 0.85f

/** A user's message: rounded but for the corner under its sender, at the bottom right. */
private val BUBBLE_SHAPE = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)

/** The `turn` phase that draws a divider; a turn's end draws nothing. */
internal const val TURN_START = "start"

/** The room over a message, so a turn's messages stand apart from the tools between them. */
private val MESSAGE_GAP = 6.dp

/** The room around the line that starts a turn. */
private val TURN_GAP = 10.dp

/**
 * One event of a thread, drawn by its kind: the user's words in a bubble on the right, the agent's
 * as plain text across the row, and tools as quiet one-line rows between them. A tool's card is
 * [toolExpanded] and toggles through [onToggleTool]; the other callbacks are [ChatTab]'s. An event
 * without the part its kind needs shows its text, as an assistant's message would.
 */
@Composable
fun ChatEventRow(
    event: ChatEvent,
    toolExpanded: Boolean,
    onToggleTool: () -> Unit,
    onOpenThread: (String) -> Unit,
    onAnswer: (pendingId: String, choices: List<Int>?, text: String?, decision: String?) -> Boolean,
    onFocusComposer: (() -> Unit)?,
    modifier: Modifier = Modifier,
    steps: StepsCard? = null
) {
    val tool = event.tool
    val subagent = event.subagent
    val pending = event.pending
    val kind = event.kind
    val from = event.from
    when {
        kind == ChatKind.user && from != null ->
            OtherSessionMessage(event, from, modifier.padding(vertical = MESSAGE_GAP))

        kind == ChatKind.user -> Column(
            modifier.padding(top = MESSAGE_GAP),
            verticalArrangement = Arrangement.spacedBy(MESSAGE_GAP)
        ) {
            UserBubble(event.text.orEmpty(), Modifier)
            event.output?.let { CommandOutput(it, key = event.id) }
        }

        kind == ChatKind.tool && tool != null ->
            ToolCard(tool, toolExpanded, onToggleTool, modifier)

        kind == ChatKind.subagent && subagent != null ->
            SubagentCard(subagent, onClick = { onOpenThread(subagent.threadId) }, modifier)

        (kind == ChatKind.question || kind == ChatKind.permission) && pending != null ->
            PendingCard(pending, onAnswer, onFocusComposer, modifier, steps)

        kind == ChatKind.turn -> if (event.turn?.phase == TURN_START) {
            val line = MaterialTheme.colorScheme.outline
            HorizontalDivider(modifier.padding(vertical = TURN_GAP), color = line)
        }

        else -> AssistantText(event, modifier.padding(vertical = MESSAGE_GAP))
    }
}

@Composable
private fun UserBubble(text: String, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        // At most the share of the row, and as narrow as its text within it.
        Box(Modifier.fillMaxWidth(BUBBLE_WIDTH).wrapContentWidth(Alignment.End)) {
            // A long press selects the message's text, to copy it.
            SelectionContainer {
                MessageText(
                    text = text,
                    modifier = Modifier
                        .background(LocalAfkPalette.current.accentSoft, BUBBLE_SHAPE)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }
    }
}

/** A card across the row, rounded all round: not the user's bubble, not the agent's text. */
private val OTHER_SESSION_SHAPE = RoundedCornerShape(12.dp)

/**
 * A message another Claude session sent: a card across the row, headed "From" and that
 * session's name, so it does not read as the user's own.
 */
@Composable
private fun OtherSessionMessage(event: ChatEvent, from: String, modifier: Modifier) {
    val palette = LocalAfkPalette.current
    Column(
        modifier
            .fillMaxWidth()
            .background(palette.surface, OTHER_SESSION_SHAPE)
            .border(1.dp, palette.border, OTHER_SESSION_SHAPE)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "From $from",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium
        )
        AssistantText(event, Modifier)
    }
}

/** How strongly inline code's colour tints the background behind it. */
private const val CODE_TINT_ALPHA = 0.12f

/**
 * The event's text as markdown, parsed once per text; a long press selects it, to copy it, and a
 * tap on a link opens it.
 */
@Composable
private fun AssistantText(event: ChatEvent, modifier: Modifier) {
    val teal = LocalAfkPalette.current.code
    val code = remember(teal) {
        Markdown.CODE.copy(color = teal, background = teal.copy(alpha = CODE_TINT_ALPHA))
    }
    val linkColor = MaterialTheme.colorScheme.primary
    val link = remember(linkColor) { Markdown.LINK.copy(color = linkColor) }
    val blocks = remember(event.id, event.text, code, link) {
        Markdown.parse(event.text.orEmpty(), code, link)
    }
    SelectionContainer(modifier.fillMaxWidth()) {
        MarkdownText(blocks, Modifier.fillMaxWidth())
    }
}
