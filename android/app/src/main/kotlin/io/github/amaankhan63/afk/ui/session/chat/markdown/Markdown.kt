package io.github.amaankhan63.afk.ui.session.chat.markdown

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle

/**
 * The markdown subset chat messages use. Blocks, line by line: fenced code (three or more
 * backticks and an optional language; an unclosed fence runs to the end, as in CommonMark),
 * `#` headings, `---` rules, pipe tables (a header row, then a delimiter row such as
 * `| --- | :-: |`), `> ` quotes, runs of `- `, `* ` or `+ ` bullets and of `1. ` or `1) `
 * numbered items (nested by their indent), and paragraphs of the other lines, split by blank lines
 * and keeping their line breaks.
 *
 * Spans, within a line and not nested: `` `code` `` (found first: markers in it stay literal, and
 * none outside can close into it), then `**bold**`, `*italic*`, `_italic_` (not inside a word) and
 * `[label](url)`, which shows the label. Anything else, such as an unclosed marker, stays as
 * written.
 *
 * Links: a `[label](url)` whose url is http or https, and such an address written bare in the
 * text, open in the browser when tapped. Other urls, and addresses in code, stay plain text.
 */
object Markdown {
    private val FENCE = Regex("""^\s*(`{3,})([^`]*)$""")
    private val HEADING = Regex("""^\s{0,3}(#{1,6})\s+(.*?)(?:\s+#+)?\s*$""")
    private val BULLET = Regex("""^(\s*)[-*+] (.*)$""")
    private val NUMBERED = Regex("""^(\s*)(\d{1,9}[.)]) (.*)$""")
    private val QUOTE = Regex("""^\s{0,3}> ?(.*)$""")
    private val DELIMITER_CELL = Regex("""^\s*(:?)-+(:?)\s*$""")

    /** The fewest marks a rule has. */
    private const val RULE_MARKS = 3

    /** Spaces of indent per level of a nested list. */
    private const val INDENT = 2

    /** The most columns a table may have; a wider "table" is read as text. */
    private const val MAX_COLUMNS = 32

    // Code spans are found first, so no other marker can reach into one; the other spans, one
    // alternative each, are then found between them, tried in this order at each place. Each
    // content runs possessively up to its closing marker, never backtracking.
    private val CODE_SPAN = Regex("""`([^`\n]++)`""")
    private val SPAN = Regex(
        """\[([^\]\n]++)\]\(([^)\s]*+)\)""" +
            """|\*\*(?!\s)([^*\n]++)(?<!\s)\*\*""" +
            """|\*(?!\s)([^*\n]++)(?<!\s)\*""" +
            """|(?<!\w)_(?!\s)([^_\n]++)(?<!\s)_(?!\w)"""
    )

    /** A bare web address; [webUrl] trims the punctuation that ends a sentence off its end. */
    private val BARE_URL = Regex("""https?://[^\s<>()\[\]{}"'`]++""")
    private const val TRAILING = ".,;:!?*_"

    /** The start of a web address, in any case. */
    private val WEB_URL = Regex("""^https?://""", RegexOption.IGNORE_CASE)

    /** `code` spans without colour; [parse] uses it unless given another. */
    val CODE = SpanStyle(fontFamily = FontFamily.Monospace)

    /** Links underlined, without colour; [parse] uses it unless given another. */
    val LINK = SpanStyle(textDecoration = TextDecoration.Underline)
    private val BOLD = SpanStyle(fontWeight = FontWeight.Bold)
    private val ITALIC = SpanStyle(fontStyle = FontStyle.Italic)

    /** A list item while its run is read: its marker (a number, or null), text and nesting. */
    private class Item(val number: String?, val text: String, val level: Int)

    /**
     * [code] is the style of `code` spans and [link] that of links; the chat passes them with the
     * theme's colours.
     */
    fun parse(text: String, code: SpanStyle = CODE, link: SpanStyle = LINK): List<MdBlock> {
        val style = Styles(code, link)
        val blocks = mutableListOf<MdBlock>()
        val paragraph = mutableListOf<String>()
        val quote = mutableListOf<String>()
        val items = mutableListOf<Item>()

        fun flushItems() {
            if (items.isEmpty()) return
            val numbered = items.first().number != null
            blocks += if (numbered) {
                MdBlock.Numbered(
                    items.map { it.number.orEmpty() },
                    items.map { spans(it.text, style) },
                    items.map { it.level }
                )
            } else {
                MdBlock.Bullets(items.map { spans(it.text, style) }, items.map { it.level })
            }
            items.clear()
        }

        fun flush() {
            if (paragraph.isNotEmpty()) {
                blocks += MdBlock.Paragraph(spans(paragraph.joinToString("\n"), style))
            }
            if (quote.isNotEmpty()) blocks += MdBlock.Quote(spans(quote.joinToString("\n"), style))
            flushItems()
            paragraph.clear()
            quote.clear()
        }

        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = FENCE.find(line)
            val heading = HEADING.find(line)
            val listItem = listItem(line)
            val quoted = QUOTE.find(line)
            val table = if ('|' in line) tableAt(lines, i, style) else null
            when {
                fence != null -> {
                    flush()
                    val close = fence.groupValues[1].length
                    val end = (i + 1 until lines.size)
                        .firstOrNull { closes(lines[it], close) } ?: lines.size
                    val lang = fence.groupValues[2].trim().substringBefore(' ').ifEmpty { null }
                    blocks += MdBlock.Code(lines.subList(i + 1, end).joinToString("\n"), lang)
                    i = end
                }

                line.isBlank() -> flush()

                heading != null -> {
                    flush()
                    blocks += MdBlock.Heading(
                        heading.groupValues[1].length,
                        spans(heading.groupValues[2], style)
                    )
                }

                isRule(line) -> {
                    flush()
                    blocks += MdBlock.Rule
                }

                table != null -> {
                    flush()
                    blocks += table.first
                    i = table.second - 1
                }

                quoted != null -> {
                    if (paragraph.isNotEmpty() || items.isNotEmpty()) flush()
                    quote += quoted.groupValues[1]
                }

                listItem != null -> {
                    if (paragraph.isNotEmpty() || quote.isNotEmpty()) flush()
                    // A run is one kind of list; nested items of the other kind start their own.
                    val kind = items.firstOrNull()?.let { it.number != null }
                    if (kind != null && kind != (listItem.number != null)) flushItems()
                    items += listItem
                }

                else -> {
                    if (items.isNotEmpty() || quote.isNotEmpty()) flush()
                    paragraph += line
                }
            }
            i++
        }
        flush()
        return blocks
    }

    /**
     * Whether [line] is a rule: three or more of one of `-`, `*` and `_`, and nothing else but
     * spaces. Read without a regex: one with a back-reference overflowed the stack on long lines.
     */
    private fun isRule(line: String): Boolean {
        val marks = line.filterNot { it == ' ' || it == '\t' }
        return marks.length >= RULE_MARKS && marks[0] in "-*_" && marks.all { it == marks[0] }
    }

    /** [line] as a bullet or numbered item, or null when it is neither. */
    private fun listItem(line: String): Item? {
        BULLET.find(line)?.let {
            val (indent, rest) = it.destructured
            return Item(null, rest, level(indent))
        }
        val numbered = NUMBERED.find(line) ?: return null
        val (indent, number, rest) = numbered.destructured
        return Item(number, rest, level(indent))
    }

    /** A list item's nesting from its [indent]; a tab counts as one level. */
    private fun level(indent: String): Int = indent.sumOf { if (it == '\t') INDENT else 1 } / INDENT

    /**
     * The table whose header row is line [at] of [lines] and the index of the first line after
     * it, or null when the next line is not a delimiter row with as many cells.
     */
    private fun tableAt(lines: List<String>, at: Int, style: Styles): Pair<MdBlock.Table, Int>? {
        val header = cells(lines[at])
        val delimiter = lines.getOrNull(at + 1)?.let(::cells) ?: return null
        val columns = header.size
        if (columns < 2 || columns > MAX_COLUMNS || delimiter.size != columns) return null
        val align = delimiter.map { cell ->
            val match = DELIMITER_CELL.find(cell) ?: return null
            val (left, right) = match.destructured
            when {
                left.isNotEmpty() && right.isNotEmpty() -> CellAlign.Center
                right.isNotEmpty() -> CellAlign.End
                else -> CellAlign.Start
            }
        }
        val rows = mutableListOf<List<AnnotatedString>>()
        var end = at + 2
        while (end < lines.size && '|' in lines[end] && lines[end].isNotBlank()) {
            val row = cells(lines[end])
            rows += List(header.size) { spans(row.getOrElse(it) { "" }, style) }
            end++
        }
        return MdBlock.Table(header.map { spans(it, style) }, rows, align) to end
    }

    /** A table row's cells: split at each `|` not escaped, its outer pipes dropped, trimmed. */
    private fun cells(line: String): List<String> {
        var row = line.trim()
        if (row.startsWith('|')) row = row.substring(1)
        if (row.endsWith('|') && !row.endsWith("\\|")) row = row.dropLast(1)
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var k = 0
        while (k < row.length) {
            val c = row[k]
            when {
                c == '\\' && row.getOrNull(k + 1) == '|' -> {
                    cell.append('|')
                    k++
                }

                c == '|' -> {
                    cells += cell.toString().trim()
                    cell.clear()
                }

                else -> cell.append(c)
            }
            k++
        }
        cells += cell.toString().trim()
        return cells
    }

    /** Whether [line] closes a fence opened with [length] backticks. */
    private fun closes(line: String, length: Int): Boolean {
        val fence = line.trim()
        return fence.length >= length && fence.all { it == '`' }
    }

    /** The styles of a parse: of `code` spans and of links. */
    private class Styles(val code: SpanStyle, val link: SpanStyle)

    /** [text] with its spans: code spans first, then the others in the text between them. */
    private fun spans(text: String, style: Styles): AnnotatedString = buildAnnotatedString {
        var at = 0
        for (span in CODE_SPAN.findAll(text)) {
            styled(text.substring(at, span.range.first), style)
            withStyle(style.code) { append(span.groupValues[1]) }
            at = span.range.last + 1
        }
        styled(text.substring(at), style)
    }

    private fun AnnotatedString.Builder.styled(text: String, style: Styles) {
        var at = 0
        for (match in SPAN.findAll(text)) {
            linked(text.substring(at, match.range.first), style)
            val (label, url, bold, star, underscore) = match.destructured
            when {
                label.isNotEmpty() -> link(label, url.takeIf(::isWebUrl), style)
                bold.isNotEmpty() -> withStyle(BOLD) { append(bold) }
                else -> withStyle(ITALIC) { append(star.ifEmpty { underscore }) }
            }
            at = match.range.last + 1
        }
        linked(text.substring(at), style)
    }

    /** Plain [text], each web address in it a link. */
    private fun AnnotatedString.Builder.linked(text: String, style: Styles) {
        var at = 0
        for (match in BARE_URL.findAll(text)) {
            val url = match.value.trimEnd { it in TRAILING }
            append(text, at, match.range.first)
            link(url, url, style)
            at = match.range.first + url.length
        }
        append(text, at, text.length)
    }

    /** [label], a link to [url] when there is one, else plain. */
    private fun AnnotatedString.Builder.link(label: String, url: String?, style: Styles) {
        if (url == null) {
            append(label)
        } else {
            withLink(LinkAnnotation.Url(url, TextLinkStyles(style.link))) { append(label) }
        }
    }

    /** Whether [url] is a web address: only those open from the chat. */
    private fun isWebUrl(url: String): Boolean = WEB_URL.containsMatchIn(url)
}
