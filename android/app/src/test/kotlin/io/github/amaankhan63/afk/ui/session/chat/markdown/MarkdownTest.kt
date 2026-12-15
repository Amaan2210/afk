package io.github.amaankhan63.afk.ui.session.chat.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    /**
     * The blocks of [text] as plain strings: `P:` paragraph, `H2:` heading, `C(lang):` code,
     * `B:` bullets, `N:` numbered items, `Q:` quote, `R` rule, `T:` table rows; a list item's
     * nesting shows as `>` before it.
     */
    private fun shape(text: String): List<String> = Markdown.parse(text).map {
        when (it) {
            is MdBlock.Paragraph -> "P:${it.text.text}"

            is MdBlock.Heading -> "H${it.level}:${it.text.text}"

            is MdBlock.Code -> "C(${it.lang}):${it.code}"

            is MdBlock.Bullets -> "B:" + it.items.indices.joinToString("|") { i ->
                ">".repeat(it.levels[i]) + it.items[i].text
            }

            is MdBlock.Numbered -> "N:" + it.items.indices.joinToString("|") { i ->
                ">".repeat(it.levels[i]) + it.numbers[i] + it.items[i].text
            }

            is MdBlock.Quote -> "Q:${it.text.text}"

            MdBlock.Rule -> "R"

            is MdBlock.Table -> "T:" + (listOf(it.header) + it.rows).joinToString("/") { row ->
                row.joinToString(",") { cell -> cell.text }
            }
        }
    }

    /** The one block of [text], a paragraph. */
    private fun paragraph(text: String): AnnotatedString {
        val blocks = Markdown.parse(text)
        assertEquals(1, blocks.size)
        return (blocks[0] as MdBlock.Paragraph).text
    }

    /** Each span as the text it covers and its style. */
    private fun spans(text: AnnotatedString): List<Pair<String, SpanStyle>> =
        text.spanStyles.map { text.text.substring(it.start, it.end) to it.item }

    @Test fun boldItalicCodeSpans() {
        val p = Markdown.parse("a **b** _c_ `d`")[0] as MdBlock.Paragraph
        assertEquals("a b c d", p.text.text)
        assertEquals(3, p.text.spanStyles.size)
    }

    /** The chat gives code its theme colour: every code span, in paragraphs, lists and tables. */
    @Test fun codeSpansTakeTheStyleGiven() {
        val teal = SpanStyle(fontFamily = FontFamily.Monospace, color = Color(0xFF3EDFCB))
        val blocks = Markdown.parse("`a`\n\n- `b`\n\n| h | i |\n| - | - |\n| `c` | d |", teal)
        val p = blocks[0] as MdBlock.Paragraph
        val list = blocks[1] as MdBlock.Bullets
        val table = blocks[2] as MdBlock.Table
        assertEquals(listOf("a" to teal), spans(p.text))
        assertEquals(listOf("b" to teal), spans(list.items[0]))
        assertTrue(table.rows.flatten().any { spans(it) == listOf("c" to teal) })
    }

    @Test fun spansCarryTheirStyles() {
        assertEquals(
            listOf(
                "b" to SpanStyle(fontWeight = FontWeight.Bold),
                "i" to SpanStyle(fontStyle = FontStyle.Italic),
                "u" to SpanStyle(fontStyle = FontStyle.Italic),
                "c" to SpanStyle(fontFamily = FontFamily.Monospace)
            ),
            spans(paragraph("**b** *i* _u_ `c`"))
        )
    }

    @Test fun fencedCodeBecomesBlock() {
        val b = Markdown.parse("x\n```ts\nlet a=1\n```\ny")
        assertTrue(b[1] is MdBlock.Code)
        assertEquals("ts", (b[1] as MdBlock.Code).lang)
        assertEquals(listOf("P:x", "C(ts):let a=1", "P:y"), shape("x\n```ts\nlet a=1\n```\ny"))
    }

    @Test fun fenceKeepsItsLinesVerbatim() {
        assertEquals(
            listOf("C(null):**not bold**\n\n  - not a bullet"),
            shape("```\n**not bold**\n\n  - not a bullet\n```")
        )
    }

    @Test fun fenceWithoutLanguageHasNone() {
        assertNull((Markdown.parse("```\nx\n```")[0] as MdBlock.Code).lang)
    }

    @Test fun windowsLineEndingsAreLineBreaks() {
        assertEquals(
            listOf("C(ts):let a=1", "P:a\nb"),
            shape("```ts\r\nlet a=1\r\n```\r\na\r\nb")
        )
    }

    @Test fun longerFenceHoldsAShorterOne() {
        assertEquals(
            listOf("C(md):```kotlin\nval x = 1\n```"),
            shape("````md\n```kotlin\nval x = 1\n```\n````")
        )
    }

    /** As in CommonMark: an unclosed fence runs to the end of the text. */
    @Test fun unterminatedFenceRunsToTheEnd() {
        assertEquals(listOf("P:x", "C(sh):a\nb"), shape("x\n```sh\na\nb"))
    }

    /** As in CommonMark: a backtick in the info string makes it inline code, not a fence. */
    @Test fun fenceOpenerWithBackticksInItsInfoIsText() {
        assertEquals("``a`` and more", paragraph("```a``` and more").text)
    }

    @Test fun bulletsGrouped() =
        assertEquals(2, (Markdown.parse("- one\n- two")[0] as MdBlock.Bullets).items.size)

    @Test fun asteriskBulletsAndInlineSpansInItems() {
        val bullets = Markdown.parse("* **one**\n* two")[0] as MdBlock.Bullets
        assertEquals(listOf("one", "two"), bullets.items.map { it.text })
        assertEquals(1, bullets.items[0].spanStyles.size)
    }

    @Test fun bulletsAndParagraphsSplitEachOther() {
        assertEquals(listOf("P:intro", "B:a|b", "P:after"), shape("intro\n- a\n- b\nafter"))
    }

    @Test fun italicAtLineStartIsNotABullet() {
        val text = paragraph("*x* text")
        assertEquals("x text", text.text)
        assertEquals(1, text.spanStyles.size)
    }

    @Test fun linkRendersLabelOnly() = assertEquals(
        "see docs",
        (Markdown.parse("see [docs](https://x)")[0] as MdBlock.Paragraph).text.text
    )

    /** The links in [text]: each one's text and url. */
    private fun links(text: AnnotatedString): List<Pair<String, String>> =
        text.getLinkAnnotations(0, text.length).map {
            text.text.substring(it.start, it.end) to (it.item as LinkAnnotation.Url).url
        }

    @Test fun aLinkOpensItsUrl() {
        val item = (Markdown.parse("- [AWS PQ](https://aws.amazon.com/pq)")[0] as MdBlock.Bullets)
        assertEquals(listOf("AWS PQ" to "https://aws.amazon.com/pq"), links(item.items[0]))
    }

    @Test fun aBareAddressIsALinkWithoutTheFullStopAfterIt() {
        val text = paragraph("See https://example.com/a?b=1. Then go.")
        assertEquals("See https://example.com/a?b=1. Then go.", text.text)
        val url = "https://example.com/a?b=1"
        assertEquals(listOf(url to url), links(text))
    }

    @Test fun onlyWebUrlsAndNotCodeBecomeLinks() {
        assertEquals(emptyList<Pair<String, String>>(), links(paragraph("[x](file:///etc/passwd)")))
        assertEquals(emptyList<Pair<String, String>>(), links(paragraph("`https://x.dev`")))
        assertEquals("x", paragraph("[x](javascript:alert)").text)
    }

    @Test fun linesJoinAndBlankLinesSeparate() {
        assertEquals(listOf("P:one\ntwo", "P:three"), shape("one\ntwo\n\n\nthree"))
    }

    @Test fun headingsTakeTheirLevelAndSpans() {
        assertEquals(listOf("H2:How it works", "P:text"), shape("## How it works\ntext"))
        assertEquals(listOf("H1:Title"), shape("# Title #"))
        val heading = Markdown.parse("### **Bold** part")[0] as MdBlock.Heading
        assertEquals(1, heading.text.spanStyles.size)
    }

    @Test fun hashWithoutSpaceIsText() {
        assertEquals(listOf("P:#hashtag and #1"), shape("#hashtag and #1"))
    }

    @Test fun numberedItemsKeepTheirNumbers() {
        assertEquals(
            listOf("P:Steps", "N:1.one|2.two|10)ten"),
            shape("Steps\n1. one\n2. two\n10) ten")
        )
    }

    @Test fun nestedItemsCarryTheirLevel() {
        assertEquals(listOf("B:a|>b|>>c|d"), shape("- a\n  - b\n    - c\n- d"))
        assertEquals(listOf("N:1.a", "B:>b", "N:2.c"), shape("1. a\n   - b\n2. c"))
    }

    @Test fun quotesJoinTheirLines() {
        assertEquals(listOf("Q:one\ntwo", "P:after"), shape("> one\n>two\n\nafter"))
    }

    @Test fun rulesAreNotBullets() {
        assertEquals(listOf("P:a", "R", "R", "R", "P:b"), shape("a\n---\n* * *\n___\nb"))
        assertEquals(listOf("R"), shape("-".repeat(20_000)))
        assertEquals(listOf("P:-*-"), shape("-*-"))
    }

    @Test fun pipeTablesBecomeTables() {
        val text = "| Parts per hit | Within 10 % |\n| --- | ---: |\n" +
            "| One | 24 of 33 |\n| All | 61 |"
        assertEquals(listOf("T:Parts per hit,Within 10 %/One,24 of 33/All,61"), shape(text))
        val table = Markdown.parse(text)[0] as MdBlock.Table
        assertEquals(listOf(CellAlign.Start, CellAlign.End), table.align)
    }

    @Test fun tableRowsAreFittedToTheHeader() {
        val text = "a | b | c\n:-: | - | -\n1 | 2\n1 | 2 | 3 | 4"
        assertEquals(listOf("T:a,b,c/1,2,/1,2,3"), shape(text))
        assertEquals(CellAlign.Center, (Markdown.parse(text)[0] as MdBlock.Table).align[0])
    }

    @Test fun escapedPipesStayInTheCell() {
        assertEquals(listOf("T:a,b/x | y,z"), shape("| a | b |\n|---|---|\n| x \\| y | z |"))
    }

    @Test fun pipesWithoutADelimiterRowAreText() {
        assertEquals(listOf("P:| a | b |\n| c | d |"), shape("| a | b |\n| c | d |"))
    }

    @Test fun tableEndsAtAPipelessLine() {
        assertEquals(listOf("T:a,b/1,2", "P:after"), shape("|a|b|\n|-|-|\n|1|2|\nafter"))
    }

    @Test fun unterminatedMarkersAreLiteral() {
        val text = paragraph("a **b _c `d [e](f")
        assertEquals("a **b _c `d [e](f", text.text)
        assertEquals(0, text.spanStyles.size)
    }

    @Test fun snakeCaseAndSpacedAsterisksAreLiteral() {
        val text = paragraph("allow_always and pending_changed, 2 * 3 * 4, ** x **")
        assertEquals("allow_always and pending_changed, 2 * 3 * 4, ** x **", text.text)
        assertEquals(0, text.spanStyles.size)
    }

    @Test fun markersInsideCodeAreLiteral() {
        val text = paragraph("`**x** _y_ [z](u)`")
        assertEquals(
            listOf("**x** _y_ [z](u)" to SpanStyle(fontFamily = FontFamily.Monospace)),
            spans(text)
        )
    }

    /** A bare marker earlier in the line cannot reach into a code span to close itself. */
    @Test fun codeSpansWinOverEarlierMarkers() {
        val text = paragraph("Multiply 2*x by `a*b`")
        assertEquals("Multiply 2*x by a*b", text.text)
        assertEquals(listOf("a*b" to SpanStyle(fontFamily = FontFamily.Monospace)), spans(text))
    }

    @Test fun blankTextHasNoBlocks() {
        assertEquals(emptyList<MdBlock>(), Markdown.parse(""))
        assertEquals(emptyList<MdBlock>(), Markdown.parse(" \n\r\n\t"))
    }

    @Test fun neverThrows() {
        val inputs = listOf(
            "[", "]", "(", "`", "``", "```", "````", "*", "**", "***", "_", "__", "- ", "-", "* ",
            "[a](", "[a]", "[](x)", "**a", "a**", "_a", "`a", "```\n", "```\n```\n```",
            "****", "*_*_`*`_*", "\r", "\r\n", "\n\n\n", "- \n- ", "* * *", "_ _", "`\n`",
            "**".repeat(5_000), "_a".repeat(5_000), "[".repeat(5_000) + "]".repeat(5_000)
        )
        inputs.forEach { Markdown.parse(it) }
    }
}
