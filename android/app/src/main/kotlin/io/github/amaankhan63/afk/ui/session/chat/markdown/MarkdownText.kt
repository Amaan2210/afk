package io.github.amaankhan63.afk.ui.session.chat.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

private val CODE_SHAPE = RoundedCornerShape(8.dp)

/** How far each level of a nested list is set in. */
private val LIST_INDENT = 16.dp

/** The widest a table cell gets before its text wraps. */
private val CELL_MAX_WIDTH = 220.dp

/** [blocks] one under the other, in the chat's body text. */
@Composable
fun MarkdownText(blocks: List<MdBlock>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MdBlock.Paragraph -> Text(
                    block.text,
                    style = MaterialTheme.typography.bodyMedium
                )

                is MdBlock.Heading -> Heading(block, first = index == 0)

                is MdBlock.Code -> CodeBlock(block)

                is MdBlock.Bullets -> block.items.forEachIndexed { i, item ->
                    ListItem("•", item, block.levels.getOrElse(i) { 0 })
                }

                is MdBlock.Numbered -> block.items.forEachIndexed { i, item ->
                    ListItem(block.numbers[i], item, block.levels.getOrElse(i) { 0 })
                }

                is MdBlock.Quote -> Quote(block.text)

                MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))

                is MdBlock.Table -> TableBlock(block)
            }
        }
    }
}

/** A heading: larger and bold for levels 1 and 2, bold body text below; set apart above. */
@Composable
private fun Heading(block: MdBlock.Heading, first: Boolean) {
    val typography = MaterialTheme.typography
    val style = when (block.level) {
        1 -> typography.titleLarge
        2 -> typography.titleMedium
        else -> typography.titleSmall
    }
    Text(
        text = block.text,
        modifier = Modifier
            .padding(top = if (first) 0.dp else 6.dp)
            .semantics { heading() },
        style = style,
        fontWeight = FontWeight.Bold
    )
}

/** One list item: its [marker] (a bullet or the number as written), set in by its [level]. */
@Composable
private fun ListItem(marker: String, text: AnnotatedString, level: Int) {
    Row(
        modifier = Modifier.padding(start = LIST_INDENT * level),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(marker, style = MaterialTheme.typography.bodyMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A quote: a bar down its left, its text in the quieter colour. */
@Composable
private fun Quote(text: AnnotatedString) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(colors.outlineVariant, RoundedCornerShape(2.dp))
        )
        Text(
            text = text,
            modifier = Modifier.padding(start = 10.dp),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** A code block: its language above its lines, which scroll sideways rather than wrap. */
@Composable
private fun CodeBlock(code: MdBlock.Code) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = CODE_SHAPE, color = colors.surfaceContainerHighest) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            code.lang?.let {
                Text(
                    it,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Text(
                text = code.code,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                softWrap = false
            )
        }
    }
}

/**
 * A table in a bordered box, its header row shaded and every cell outlined. A column is as wide
 * as its widest cell, up to [CELL_MAX_WIDTH], past which the cell wraps; each row is as tall as its
 * tallest cell. A table wider than the screen scrolls sideways.
 */
@Composable
private fun TableBlock(table: MdBlock.Table) {
    val colors = MaterialTheme.colorScheme
    val rows = listOf(table.header) + table.rows
    val columns = table.header.size
    Box(
        Modifier
            .clip(CODE_SHAPE)
            .border(1.dp, colors.outlineVariant, CODE_SHAPE)
            .horizontalScroll(rememberScrollState())
    ) {
        Layout(
            content = {
                rows.forEachIndexed { r, row ->
                    row.forEachIndexed { c, cell ->
                        val align = table.align.getOrElse(c) { CellAlign.Start }
                        TableCell(cell, align, header = r == 0)
                    }
                }
            }
        ) { cells, _ ->
            val maxCell = CELL_MAX_WIDTH.roundToPx()
            val widths = IntArray(columns) { c ->
                rows.indices.maxOf { r -> cells[r * columns + c].maxIntrinsicWidth(0) }
                    .coerceAtMost(maxCell)
            }
            val heights = IntArray(rows.size) { r ->
                (0 until columns).maxOf { c ->
                    cells[r * columns + c].minIntrinsicHeight(widths[c])
                }
            }
            val placeables = cells.mapIndexed { k, cell ->
                cell.measure(Constraints.fixed(widths[k % columns], heights[k / columns]))
            }
            layout(widths.sum(), heights.sum()) {
                var y = 0
                for (r in rows.indices) {
                    var x = 0
                    for (c in 0 until columns) {
                        placeables[r * columns + c].place(x, y)
                        x += widths[c]
                    }
                    y += heights[r]
                }
            }
        }
    }
}

/** One cell, outlined, its text placed by [align]; a [header] cell is bold on a shade. */
@Composable
private fun TableCell(text: AnnotatedString, align: CellAlign, header: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = text,
        modifier = Modifier
            .then(if (header) Modifier.background(colors.surfaceContainerHighest) else Modifier)
            .border(0.5.dp, colors.outlineVariant)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (header) FontWeight.Bold else null,
        textAlign = when (align) {
            CellAlign.Start -> TextAlign.Start
            CellAlign.Center -> TextAlign.Center
            CellAlign.End -> TextAlign.End
        }
    )
}
