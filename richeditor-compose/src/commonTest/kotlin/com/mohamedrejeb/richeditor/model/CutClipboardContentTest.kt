package com.mohamedrejeb.richeditor.model

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.mohamedrejeb.richeditor.annotation.ExperimentalRichTextApi
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * What a clipboard write carries after a cut and after a copy.
 *
 * The text field deletes the selection through onValueChange before it hands the cut text to
 * the clipboard, so the platform clipboard managers run after the model has dropped the content
 * that was cut. Replaying both steps here covers the shared rule for every platform.
 */
@OptIn(ExperimentalRichTextApi::class)
class CutClipboardContentTest {

    @Test
    fun `cut in the middle of the text puts the cut content on the clipboard`() {
        val state = stateOf("<p>one <b>two</b> three four five</p>")
        val range = state.rangeOf("two")
        val expectedHtml = state.toHtml(range)
        state.select(range)

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals("one  three four five", state.annotatedString.text)
        assertEquals("two", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `cut at the end of the text puts the cut content on the clipboard`() {
        val state = stateOf("<p>one two three four <i>five</i></p>")
        val range = state.rangeOf("five")
        val expectedHtml = state.toHtml(range)
        state.select(range)

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals("one two three four ", state.annotatedString.text)
        assertEquals("five", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `cut across two paragraphs puts both paragraphs on the clipboard`() {
        val state = stateOf("<p>Hello</p><p>World</p><p>Again</p>")
        val range = TextRange(state.rangeOf("llo").min, state.rangeOf("Wor").max)
        val expectedHtml = state.toHtml(range)
        state.select(range)

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals("llo\nWor", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `cut inside a list item puts the cut content on the clipboard`() {
        val state = stateOf("<ul><li>alpha</li><li>bravo charlie</li><li>delta</li></ul>")
        val range = state.rangeOf("bravo")
        val expectedText = state.toText(range)
        val expectedHtml = state.toHtml(range)
        assertTrue("bravo" in expectedText, "<$expectedText>")
        assertFalse("charlie" in expectedText, "<$expectedText>")
        state.select(range)

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals(expectedText, written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `cut across ordered list items puts every item on the clipboard`() {
        val state = stateOf("<ol><li>first</li><li>second</li><li>third</li></ol>")
        val range = TextRange(state.rangeOf("rst").min, state.rangeOf("sec").max)
        val expectedText = state.toText(range)
        val expectedHtml = state.toHtml(range)
        assertTrue("rst" in expectedText && "sec" in expectedText, "<$expectedText>")
        state.select(range)

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals(expectedText, written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `cut of a reversed selection puts the cut content on the clipboard`() {
        val state = stateOf("<p>one <b>two</b> three four five</p>")
        val range = state.rangeOf("two")
        val expectedHtml = state.toHtml(range)
        state.select(TextRange(range.max, range.min))

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals("one  three four five", state.annotatedString.text)
        assertEquals("two", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `deleting a selection does not leak into the next copy`() {
        val state = stateOf("<p>one two three <b>four</b> five</p>")
        state.select(state.rangeOf("two "))
        // Backspace over the selection: the same edit as a cut, with no clipboard write after it.
        state.deleteSelection()
        assertEquals("one three four five", state.annotatedString.text)

        val range = state.rangeOf("four")
        val expectedHtml = state.toHtml(range)
        state.select(range)
        state.collapseSelection()
        val written = state.clipboardWrite()

        assertEquals("four", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `deleting a selection does not leak into a copy that keeps the selection`() {
        val state = stateOf("<p>one two three <b>four</b> five</p>")
        state.select(state.rangeOf("two "))
        state.deleteSelection()

        // Selected programmatically, so no text field change clears what the deletion left.
        val range = state.rangeOf("four")
        val expectedHtml = state.toHtml(range)
        state.selection = range
        val written = state.clipboardWrite()

        assertEquals("four", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `cut of the whole document puts every paragraph on the clipboard`() {
        val state = stateOf("<p><b>Hello</b></p><p>World</p>")
        val range = TextRange(0, state.textFieldValue.text.length)
        val expectedHtml = state.toHtml(range)
        state.select(range)

        state.deleteSelection()
        val written = state.clipboardWrite()

        assertEquals("", state.annotatedString.text)
        assertEquals("Hello\nWorld", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `the cut content is handed out once`() {
        val state = stateOf("<p>one <b>two</b> three four five</p>")
        state.select(state.rangeOf("two"))
        state.deleteSelection()

        assertEquals("two", state.clipboardWrite()?.text)

        // A second write has no cut to carry and falls back to the copy selection, like any
        // write that does not follow a cut.
        assertNull(state.pendingCutContent)
        assertNotEquals("two", state.clipboardWrite()?.text)
    }

    @Test
    fun `replacing a selection with a shorter text is not a cut`() {
        val state = stateOf("<p>one two three four five</p>")
        val range = state.rangeOf("two")
        state.select(range)

        val value = state.textFieldValue
        state.onTextFieldValueChange(
            TextFieldValue(
                text = value.text.replaceRange(range.min, range.max, "X"),
                selection = TextRange(range.min + 1),
            )
        )

        assertEquals("one X three four five", state.annotatedString.text)
        assertNull(state.pendingCutContent)
    }

    @Test
    fun `a deletion that leaves a selection behind is not a cut`() {
        val state = stateOf("<p>one two three four five</p>")
        val range = state.rangeOf("two")
        state.select(range)

        val value = state.textFieldValue
        state.onTextFieldValueChange(
            TextFieldValue(
                text = value.text.removeRange(range.min, range.max),
                selection = TextRange(0, 3),
            )
        )

        assertEquals("one  three four five", state.annotatedString.text)
        assertNull(state.pendingCutContent)
    }

    @Test
    fun `deleting another range of the same length after the selection is not a cut`() {
        val state = stateOf("<p>one two three four five</p>")
        state.select(state.rangeOf("two"))
        val other = state.rangeOf("thr")

        state.onTextFieldValueChange(
            TextFieldValue(
                text = state.textFieldValue.text.removeRange(other.min, other.max),
                selection = TextRange(other.min),
            )
        )

        assertEquals("one two ee four five", state.annotatedString.text)
        assertNull(state.pendingCutContent)
    }

    @Test
    fun `deleting another range of the same length before the selection is not a cut`() {
        val state = stateOf("<p>one two three four five</p>")
        state.select(state.rangeOf("two"))
        val other = state.rangeOf("one")

        state.onTextFieldValueChange(
            TextFieldValue(
                text = state.textFieldValue.text.removeRange(other.min, other.max),
                selection = TextRange(other.min),
            )
        )

        assertEquals(" two three four five", state.annotatedString.text)
        assertNull(state.pendingCutContent)
    }

    @Test
    fun `a snapshot that cannot be extracted does not take the edit down`() {
        val state = stateOf("<p>one two three four five</p>")
        val range = state.rangeOf("two")
        state.select(range)
        // The span no longer covers the range its position claims, so trimming it to the
        // selection fails.
        state.richParagraphList.first().children.first().text = "one"
        assertFails { state.toText(range) }

        state.deleteSelection()

        assertNull(state.pendingCutContent)
    }

    @Test
    fun `cut of random ranges carries the content that was selected`() {
        val html = "<p>Intro <b>bold</b> and <i>italic</i> text</p><p></p>" +
            "<ul><li>alpha</li><li></li><li>bravo <u>charlie</u></li></ul><p></p>" +
            "<ol><li>first</li><li>second</li><li>third</li></ol><p>Outro</p>"

        for (seed in 0 until 300) {
            val random = Random(seed)
            val state = stateOf(html)

            for (step in 0 until 6) {
                val length = state.textFieldValue.text.length
                if (length == 0) break
                val start = random.nextInt(length)
                val end = start + 1 + random.nextInt(length - start)
                val picked = if (random.nextBoolean()) TextRange(start, end) else TextRange(end, start)
                state.onTextFieldValueChange(state.textFieldValue.copy(selection = picked))
                val range = state.selection
                if (range.collapsed) continue
                val where = "seed=$seed step=$step range=$range text=<${state.textFieldValue.text}>"
                val expectedText = state.toText(range)
                val expectedHtml = state.toHtml(range)

                val written = runCatching {
                    state.deleteSelection()
                    state.clipboardWrite()
                }.getOrElse { fail("$where: ${it.stackTraceToString()}") }

                assertEquals(expectedText, written?.text, where)
                assertEquals(expectedHtml, written?.html, where)
                assertEquals(state.textFieldValue.text, state.annotatedString.text, where)
            }
        }
    }

    @Test
    fun `copy puts the selection on the clipboard and keeps the text`() {
        val state = stateOf("<p>one <b>two</b> three four five</p>")
        val range = state.rangeOf("two")
        val expectedHtml = state.toHtml(range)
        state.select(range)

        state.collapseSelection()
        val written = state.clipboardWrite()

        assertEquals("one two three four five", state.annotatedString.text)
        assertEquals("two", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    @Test
    fun `copy that keeps the selection puts it on the clipboard`() {
        val state = stateOf("<p>Hello</p><p>World</p><p>Again</p>")
        val range = TextRange(state.rangeOf("llo").min, state.rangeOf("Wor").max)
        val expectedHtml = state.toHtml(range)
        state.select(range)

        val written = state.clipboardWrite()

        assertEquals(range, state.selection)
        assertEquals("llo\nWor", written?.text)
        assertEquals(expectedHtml, written?.html)
    }

    private fun stateOf(html: String): RichTextState =
        RichTextState().apply { setHtml(html) }

    private fun RichTextState.rangeOf(fragment: String): TextRange {
        val start = textFieldValue.text.indexOf(fragment)
        assertTrue(start >= 0, "<$fragment> is not in <${textFieldValue.text}>")
        return TextRange(start, start + fragment.length)
    }

    /** The selection reaches the state the way the text field reports it. */
    private fun RichTextState.select(range: TextRange) {
        onTextFieldValueChange(textFieldValue.copy(selection = range))
        assertEquals(range, selection)
    }

    /** The text field's cut: the selection is deleted and the caret lands at its start. */
    private fun RichTextState.deleteSelection() {
        val value = textFieldValue
        onTextFieldValueChange(
            TextFieldValue(
                text = value.text.removeRange(value.selection.min, value.selection.max),
                selection = TextRange(value.selection.min),
            )
        )
    }

    /** The text field's copy: the text stays and the selection collapses to its end. */
    private fun RichTextState.collapseSelection() {
        onTextFieldValueChange(textFieldValue.copy(selection = TextRange(selection.max)))
    }

    private class ClipboardWrite(val text: String, val html: String)

    /** What the platform clipboard managers put on the clipboard in setClipEntry. */
    private fun RichTextState.clipboardWrite(): ClipboardWrite? {
        val content = takeClipboardContent() ?: return null
        return ClipboardWrite(text = content.toText(), html = content.toHtml())
    }
}
