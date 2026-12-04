package com.mohamedrejeb.richeditor.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.mohamedrejeb.richeditor.paragraph.RichParagraph
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * [RichTextState.addSpanStyles] must render the same document as calling
 * [RichTextState.addSpanStyle] for every pair in order: same text and, for every
 * character, the same drawn style and the same span model style (full span style plus
 * rich span style such as a link), the same annotated string spans, paragraph styles and
 * HTML. The list marker takes its style from the shape of the span tree, and the tree
 * simplification is not idempotent, so the batch has to simplify exactly where the
 * per-range path rebuilds: between ranges, and once at the end.
 */
class AddSpanStylesBatchTest {

    private val html = "<p>Plain start <b>bold part</b> and <i>italic <u>nested</u> tail</i> end.</p>" +
        "<p>Visit <a href=\"https://example.com\">example link</a> or https://raw.example now</p>" +
        "<ul><li>first item with text</li><li>second <b>bold</b> item</li></ul>" +
        "<p>Last paragraph to close it off</p>"

    private val link = SpanStyle(color = Color.Blue, textDecoration = TextDecoration.Underline)
    private val bold = SpanStyle(fontWeight = FontWeight.Bold)
    private val red = SpanStyle(color = Color.Red)
    private val strike = SpanStyle(textDecoration = TextDecoration.LineThrough)

    private fun assertSameAsSequential(pairs: List<Pair<SpanStyle, TextRange>>) {
        val sequential = RichTextState(historyLimit = 0).setHtml(html)
        pairs.forEach { (style, range) -> sequential.addSpanStyle(style, range) }

        val batch = RichTextState(historyLimit = 0).setHtml(html)
        batch.addSpanStyles(pairs)

        assertEquals(sequential.annotatedString.text, batch.annotatedString.text)
        assertEquals(sequential.annotatedString.spanStyles, batch.annotatedString.spanStyles)
        assertEquals(drawnStyles(sequential), drawnStyles(batch))
        assertEquals(modelStyles(sequential), modelStyles(batch))
        assertEquals(sequential.annotatedString.paragraphStyles, batch.annotatedString.paragraphStyles)
        assertEquals(sequential.toHtml(), batch.toHtml())
    }

    /** Per character, the style Compose draws: all covering span styles merged in order. */
    private fun drawnStyles(state: RichTextState): List<SpanStyle> {
        val string = state.annotatedString
        return List(string.text.length) { i ->
            string.spanStyles
                .filter { i >= it.start && i < it.end }
                .fold(SpanStyle()) { acc, range -> acc.merge(range.item) }
        }
    }

    /**
     * Per character of span text, the model style: full span style and the effective rich
     * span style (a link set on a parent covers its children, wherever the tree puts it).
     */
    private fun modelStyles(state: RichTextState): List<Pair<SpanStyle, RichSpanStyle>> {
        val result = mutableListOf<Pair<SpanStyle, RichSpanStyle>>()
        fun walk(span: RichSpan, inherited: RichSpanStyle) {
            val effective = if (span.richSpanStyle is RichSpanStyle.Default) inherited else span.richSpanStyle
            repeat(span.text.length) { result.add(span.fullSpanStyle to effective) }
            span.children.forEach { walk(it, effective) }
        }
        state.richParagraphList.forEach { paragraph: RichParagraph ->
            paragraph.children.forEach { walk(it, RichSpanStyle.Default) }
        }
        return result
    }

    private fun randomPairs(seed: Int, count: Int, length: Int): List<Pair<SpanStyle, TextRange>> {
        val random = Random(seed)
        val styles = listOf(link, bold, red, strike)
        return List(count) {
            val start = random.nextInt(length)
            val end = (start + random.nextInt(1, 15)).coerceAtMost(length)
            styles[random.nextInt(styles.size)] to TextRange(start, end)
        }
    }

    @Test
    fun overlappingAndAdjacentRangesMatchSequentialLoop() {
        val text = RichTextState().setHtml(html).toText()
        val pairs = listOf(
            link to TextRange(0, 5),
            link to TextRange(5, 11), // adjacent to the previous one
            red to TextRange(3, 20), // overlaps both and enters bold text
            bold to TextRange(18, 40), // crosses bold and italic spans
            link to TextRange(25, 26),
            link to TextRange(26, 27), // adjacent single chars
            strike to TextRange(30, 45), // decoration over underlined text
            red to TextRange(text.indexOf("example link"), text.indexOf("example link") + 12),
            link to TextRange(text.indexOf("https://raw"), text.indexOf("https://raw") + 23),
            link to TextRange(text.indexOf("Last"), text.length),
        )
        assertSameAsSequential(pairs)
    }

    @Test
    fun manyRandomRangesMatchSequentialLoop() {
        val length = RichTextState().setHtml(html).toText().length
        repeat(20) { seed -> assertSameAsSequential(randomPairs(seed, count = 100, length = length)) }
    }

    @Test
    fun collapsedRangesAreSkipped() {
        val pairs = listOf(link to TextRange(0, 5), red to TextRange(7, 7), link to TextRange(10, 12))
        val withCollapsed = RichTextState().setHtml(html).apply { addSpanStyles(pairs) }
        val without = RichTextState().setHtml(html)
            .apply { addSpanStyles(pairs.filterNot { it.second.collapsed }) }
        assertEquals(without.toHtml(), withCollapsed.toHtml())
    }

    @Test
    fun batchIsOneUndoStep() {
        val state = RichTextState().setHtml(html)
        val before = state.toHtml()
        state.addSpanStyles(listOf(link to TextRange(0, 5), red to TextRange(10, 20)))
        assertNotEquals(before, state.toHtml())
        state.history.undo()
        assertEquals(before, state.toHtml())
    }
}
