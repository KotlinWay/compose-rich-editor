package com.mohamedrejeb.richeditor.model

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.mohamedrejeb.richeditor.annotation.ExperimentalRichTextApi
import com.mohamedrejeb.richeditor.paragraph.type.OrderedList
import com.mohamedrejeb.richeditor.paragraph.type.UnorderedList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * An ordered item that follows bullets keeps its number while the keyboard edits it.
 *
 * Reported on Android with Gboard:
 * ```
 * 1. Первый пункт
 * 2. Второй пункт
 * • Подпункт
 * • Подпункт
 * 3. Третий пункт
 * ```
 * Accepting a suggestion, an autocorrection or a single backspace in the third item turned
 * "3." into "1.". With the bullets on the same level as the numbers, the numbering pass that
 * runs on every removal treats the item as the start of a new run and shows its `startFrom`,
 * while the toolbar toggle and the typed "3. " marker only set the visible number.
 * Nested bullets (level 2) never broke the run and stay as guards.
 */
@OptIn(ExperimentalRichTextApi::class)
class OrderedListAfterBulletsImeTest {

    // ---- Helpers: Android IME updates through onTextFieldValueChange ----

    private fun RichTextState.typeText(text: String) {
        val current = textFieldValue.text
        val cursor = selection.min
        onTextFieldValueChange(
            TextFieldValue(
                text = current.substring(0, cursor) + text + current.substring(cursor),
                selection = TextRange(cursor + text.length),
            )
        )
    }

    private fun RichTextState.pressBackspace() {
        val current = textFieldValue.text
        val cursor = selection.min
        onTextFieldValueChange(
            TextFieldValue(
                text = current.substring(0, cursor - 1) + current.substring(cursor),
                selection = TextRange(cursor - 1),
            )
        )
    }

    /** Types [word] as one composing region, the way Gboard reports an unfinished word. */
    private fun RichTextState.composeWord(word: String) {
        val current = textFieldValue.text
        val cursor = selection.min
        onTextFieldValueChange(
            TextFieldValue(
                text = current.substring(0, cursor) + word + current.substring(cursor),
                selection = TextRange(cursor + word.length),
                composition = TextRange(cursor, cursor + word.length),
            )
        )
    }

    /** Commits [replacement] over the composing [word] that ends at the cursor. */
    private fun RichTextState.commitOverComposedWord(word: String, replacement: String) {
        val current = textFieldValue.text
        val cursor = selection.min
        val wordStart = cursor - word.length
        assertEquals(word, current.substring(wordStart, cursor), "Composing word is not before the cursor")
        onTextFieldValueChange(
            TextFieldValue(
                text = current.substring(0, wordStart) + replacement + current.substring(cursor),
                selection = TextRange(wordStart + replacement.length),
                composition = null,
            )
        )
    }

    private fun RichTextState.assertInvariants(context: String) {
        assertEquals(annotatedString.text, textFieldValue.text, "Text mismatch ($context)")
    }

    // ---- Builders: the toolbar and typing paths of the app ----

    /**
     * Builds the reported list the way the app toolbar does it. With [nested] the bullets
     * are indented to level 2, otherwise they stay on the numbers' level. With
     * [typedMarker] the third item is started by typing "3. " after leaving the bullets,
     * otherwise by the ordered list toggle on a new bullet.
     */
    private fun buildReportedList(nested: Boolean, typedMarker: Boolean): RichTextState {
        val state = RichTextState()
        state.toggleOrderedList()
        state.typeText("Первый пункт")
        state.typeText("\n")
        state.typeText("Второй пункт")
        state.typeText("\n")
        if (nested) state.increaseListLevel()
        state.toggleUnorderedList()
        state.typeText("Подпункт")
        state.typeText("\n")
        state.typeText("Подпункт")
        state.typeText("\n")
        if (typedMarker) {
            // Enter on the empty bullet leaves the list, then the marker is typed.
            state.typeText("\n")
            state.typeText("3. ")
        } else {
            if (nested) state.decreaseListLevel()
            state.toggleOrderedList()
        }
        state.typeText("Третий ")
        state.assertInvariants("built")
        return state
    }

    private fun RichTextState.assertThirdItem(expectedText: String, context: String) {
        assertInvariants(context)
        assertEquals(5, richParagraphList.size, "Paragraph count changed ($context): ${toText()}")

        val first = richParagraphList[0].type
        val second = richParagraphList[1].type
        assertIs<OrderedList>(first, context)
        assertIs<OrderedList>(second, context)
        assertEquals(1, first.number, "First item number ($context)")
        assertEquals(2, second.number, "Second item number ($context)")
        assertIs<UnorderedList>(richParagraphList[2].type, context)
        assertIs<UnorderedList>(richParagraphList[3].type, context)

        val third = richParagraphList[4].type
        assertIs<OrderedList>(third, "Third item lost its list ($context)")
        assertEquals(1, third.level, "Third item level ($context)")
        assertEquals(3, third.number, "Third item renumbered ($context): ${toText()}")

        val text = toText()
        assertTrue(text.contains("Первый пункт"), "First item text lost ($context): $text")
        assertTrue(text.contains("Второй пункт"), "Second item text lost ($context): $text")
        assertEquals(2, Regex("Подпункт").findAll(text).count(), "Bullet text lost ($context): $text")
        assertTrue(text.contains(expectedText), "Third item text lost ($context): $text")
        assertTrue(textFieldValue.text.contains("3. $expectedText"), "Visible marker ($context): ${textFieldValue.text}")
    }

    // ---- Same-level bullets: the reported layout ----

    @Test
    fun sameLevelBullets_backspaceInThirdItemKeepsNumber() {
        val state = buildReportedList(nested = false, typedMarker = false)
        state.typeText("пункт")

        state.pressBackspace()

        state.assertThirdItem("Третий пунк", "after backspace")
    }

    @Test
    fun sameLevelBullets_autocorrectInThirdItemKeepsNumber() {
        val state = buildReportedList(nested = false, typedMarker = false)
        state.composeWord("пукнт")

        // Space after the typo: Gboard commits its correction in place of the composing word.
        state.commitOverComposedWord(word = "пукнт", replacement = "пункт ")

        state.assertThirdItem("Третий пункт ", "after autocorrect")
    }

    @Test
    fun sameLevelBullets_suggestionInThirdItemKeepsNumber() {
        val state = buildReportedList(nested = false, typedMarker = false)
        state.composeWord("пнк")

        // A suggestion from the strip replaces the whole composing word.
        state.commitOverComposedWord(word = "пнк", replacement = "пункт")

        state.assertThirdItem("Третий пункт", "after suggestion")
    }

    @Test
    fun sameLevelBullets_typedMarker_backspaceKeepsNumber() {
        val state = buildReportedList(nested = false, typedMarker = true)
        state.typeText("пункт")

        state.pressBackspace()

        state.assertThirdItem("Третий пунк", "typed marker, after backspace")
    }

    @Test
    fun sameLevelBullets_nextItemContinuesAfterThird() {
        val state = buildReportedList(nested = false, typedMarker = false)
        state.typeText("пункт")
        state.typeText("\n")
        state.typeText("Четвёртый")

        state.pressBackspace()

        val fourth = state.richParagraphList.last().type
        assertIs<OrderedList>(fourth)
        assertEquals(4, fourth.number, "Fourth item: ${state.toText()}")
        assertEquals(3, (state.richParagraphList[4].type as OrderedList).number, state.toText())
    }

    @Test
    fun sameLevelBullets_htmlRoundTripKeepsNumber() {
        val state = buildReportedList(nested = false, typedMarker = false)
        state.typeText("пункт")
        val html = state.toHtml()
        assertTrue(html.contains("<ol start=\"3\">"), "Saved HTML loses the number: $html")

        val reloaded = RichTextState()
        reloaded.setHtml(html)
        reloaded.assertThirdItem("Третий пункт", "after HTML reload: $html")

        reloaded.selection = TextRange(reloaded.textFieldValue.text.length)
        reloaded.pressBackspace()
        reloaded.assertThirdItem("Третий пунк", "backspace after HTML reload")
    }

    @Test
    fun sameLevelBullets_markdownRoundTripKeepsNumber() {
        val state = buildReportedList(nested = false, typedMarker = false)
        state.typeText("пункт")
        val markdown = state.toMarkdown()

        val reloaded = RichTextState()
        reloaded.setMarkdown(markdown)

        reloaded.assertThirdItem("Третий пункт", "after Markdown reload: $markdown")
    }

    @Test
    fun typedMarkerAtDocumentStart_backspaceKeepsNumber() {
        val state = RichTextState()
        state.typeText("5. ")
        state.typeText("Пятый")

        state.pressBackspace()

        val item = state.richParagraphList.single().type
        assertIs<OrderedList>(item)
        assertEquals(5, item.number, state.textFieldValue.text)
        assertTrue(state.toHtml().contains("<ol start=\"5\">"), state.toHtml())
    }

    // ---- Nested bullets: guards ----

    @Test
    fun nestedBullets_backspaceInThirdItemKeepsNumber() {
        val state = buildReportedList(nested = true, typedMarker = false)
        state.typeText("пункт")

        state.pressBackspace()

        assertEquals(2, (state.richParagraphList[2].type as UnorderedList).level)
        state.assertThirdItem("Третий пунк", "nested, after backspace")
    }

    @Test
    fun nestedBullets_autocorrectInThirdItemKeepsNumber() {
        val state = buildReportedList(nested = true, typedMarker = true)
        state.composeWord("пукнт")

        state.commitOverComposedWord(word = "пукнт", replacement = "пункт ")

        state.assertThirdItem("Третий пункт ", "nested, after autocorrect")
    }
}
