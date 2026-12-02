package com.smith.read2translate

import com.smith.read2translate.core.ReadingContext
import com.smith.read2translate.core.TextRange
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class OpusTranslationProviderTest {
    @Test
    fun `one inference highlights the selected occurrence using UTF-16 offsets`() = runBlocking {
        val english = "She passed the bank and sat on the river bank."
        val second = english.lastIndexOf("bank")
        val context = ReadingContext(english, TextRange(second, second + 4))
        val russian = "«Она прошла мимо банка и села на берегу реки.»"
        val start = russian.indexOf("берегу")
        val end = start + "берегу".length
        var calls = 0

        val provider = OpusTranslationProvider(File("test-model")) { _, sentence, source ->
            calls++
            assertEquals(english, sentence)
            assertEquals(context.target, source)
            AlignedSentence(russian, intArrayOf(russian.utf8Offset(start), russian.utf8Offset(end)))
        }

        val prepared = provider.prepare(context)
        assertEquals(1, calls)
        assertEquals(russian, prepared.translation.sentence)
        assertEquals(listOf(TextRange(start, end)), prepared.translation.highlights)
        assertNull(prepared.findHighlights)
    }

    @Test
    fun `unclear or partial word alignments leave the sentence without a highlight`() {
        val russian = "Пицца как гнилые яйца."
        val start = russian.indexOf("гнилые")
        assertEquals(emptyList(), AlignedSentence(russian, IntArray(0)).wholeWordHighlights())
        assertEquals(
            emptyList(),
            AlignedSentence(russian, intArrayOf(russian.utf8Offset(start), russian.utf8Offset(start + 3)))
                .wholeWordHighlights(),
        )
    }

    @Test
    fun `adjacent aligned words use a single phrase highlight`() {
        val russian = "Они прошли под железнодорожным мостом."
        val start = russian.indexOf("железнодорожным")
        val second = russian.indexOf("мостом")
        val end = russian.indexOf('.')
        val pieces = intArrayOf(
            russian.utf8Offset(start), russian.utf8Offset(second - 1),
            russian.utf8Offset(second), russian.utf8Offset(end),
        )
        assertEquals(listOf(TextRange(start, end)), AlignedSentence(russian, pieces).wholeWordHighlights())
    }
}
