package com.smith.read2translate.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ReadingContextTest {
    @Test
    fun `a word is selected only when at least half its box is covered`() {
        val page = block(line("Orange", "apple."))
        assertEquals(TextSelection.NoText, resolveSelection(listOf(page), PixelRect(0, 0, 9, 10)))
        val result = assertIs<TextSelection.Found>(resolveSelection(listOf(page), PixelRect(0, 0, 10, 10)))
        assertEquals("Orange", result.context.targetText)
    }

    @Test
    fun `the highlighted offset follows the selected occurrence`() {
        val page = block(line("The", "fox", "saw", "a", "fox."))
        val result = assertIs<TextSelection.Found>(resolveSelection(listOf(page), PixelRect(100, 0, 120, 10)))
        assertEquals("The fox saw a fox.", result.context.sentence)
        assertEquals(TextRange(14, 18), result.context.target)
    }

    @Test
    fun `context keeps only the sentence that contains the selection`() {
        val page = block(line("Go.", "Dr.", "Smith", "arrived.", "Wait."))
        val result = assertIs<TextSelection.Found>(resolveSelection(listOf(page), PixelRect(50, 0, 70, 10)))
        assertEquals("Dr. Smith arrived.", result.context.sentence)
        assertEquals("Smith", result.context.targetText)
    }

    @Test
    fun `a phrase can continue onto the next line`() {
        val page = block(line("The", "red"), line("fox", "ran.", y = 12))
        val result = assertIs<TextSelection.Found>(resolveSelection(listOf(page), PixelRect(0, 0, 45, 22)))
        assertEquals("The red fox ran.", result.context.targetText)
    }

    @Test
    fun `line wraps preserve hard hyphens and remove explicit soft hyphens`() {
        val page = block(line("A", "well-"), line("known", "infor\u00AD", y = 12), line("mation", "source.", y = 24))
        val result = assertIs<TextSelection.Found>(resolveSelection(listOf(page), PixelRect(0, 0, 45, 34)))
        assertEquals("A well-known information source.", result.context.sentence)
    }

    @Test
    fun `a gap between selected words is ambiguous`() {
        val page = block(line("Top", "right"), line("Bottom", "right.", y = 12))
        assertEquals(TextSelection.Ambiguous, resolveSelection(listOf(page), PixelRect(0, 0, 20, 22)))
    }

    @Test
    fun `a selection that crosses blocks or sentences is ambiguous`() {
        val first = block(line("First."))
        val second = block(line("Second.", y = 12))
        assertEquals(TextSelection.Ambiguous, resolveSelection(listOf(first, second), PixelRect(0, 0, 20, 22)))

        val adjacent = block(line("First.", "Second."))
        assertEquals(TextSelection.Ambiguous, resolveSelection(listOf(adjacent), PixelRect(0, 0, 45, 10)))
    }

    @Test
    fun `punctuation or missing coordinates alone do not produce a target`() {
        val page = block(RecognizedLine(listOf(RecognizedWord("Text", null), RecognizedWord(".", PixelRect(0, 0, 20, 10)))))
        assertEquals(TextSelection.NoText, resolveSelection(listOf(page), PixelRect(0, 0, 20, 10)))
    }

    private fun block(vararg lines: RecognizedLine) = RecognizedBlock(lines.toList())

    private fun line(vararg words: String, y: Int = 0) = RecognizedLine(
        words.mapIndexed { index, word ->
            val x = index * 25
            RecognizedWord(word, PixelRect(x, y, x + 20, y + 10))
        },
    )
}
