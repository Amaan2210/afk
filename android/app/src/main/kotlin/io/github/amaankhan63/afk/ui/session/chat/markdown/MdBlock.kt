package io.github.amaankhan63.afk.ui.session.chat.markdown

import androidx.compose.ui.text.AnnotatedString

/** One block of a chat message's markdown, as [Markdown.parse] reads it. */
sealed interface MdBlock {
    /** Lines of text, joined with their line breaks. */
    data class Paragraph(val text: AnnotatedString) : MdBlock

    /** A `#` to `######` line; [level] counts its `#`s. */
    data class Heading(val level: Int, val text: AnnotatedString) : MdBlock

    /** A fenced block's lines as written; [lang] is the fence's language, if it names one. */
    data class Code(val code: String, val lang: String?) : MdBlock

    /**
     * Consecutive `- `, `* ` or `+ ` lines, one item each; [levels] holds each item's nesting,
     * 0 for an item that is not indented, one more per two spaces of indent.
     */
    data class Bullets(
        val items: List<AnnotatedString>,
        val levels: List<Int> = items.map { 0 }
    ) : MdBlock

    /** Consecutive `1. ` or `1) ` lines: each item's number as written, its text and nesting. */
    data class Numbered(
        val numbers: List<String>,
        val items: List<AnnotatedString>,
        val levels: List<Int> = items.map { 0 }
    ) : MdBlock

    /** Consecutive `> ` lines, joined with their line breaks. */
    data class Quote(val text: AnnotatedString) : MdBlock

    /** A `---`, `***` or `___` line. */
    data object Rule : MdBlock

    /**
     * A pipe table: its [header] cells, then each row's cells, as many as the header has (short
     * rows filled with empty cells, extra cells dropped); [align] per column.
     */
    data class Table(
        val header: List<AnnotatedString>,
        val rows: List<List<AnnotatedString>>,
        val align: List<CellAlign>
    ) : MdBlock
}

/** How a table column's cells sit, from its delimiter cell: `:--`, `:-:` or `--:`. */
enum class CellAlign { Start, Center, End }
