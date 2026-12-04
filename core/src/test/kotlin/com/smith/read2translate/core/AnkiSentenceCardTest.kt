package com.smith.read2translate.core

import kotlin.test.Test
import kotlin.test.assertEquals

class AnkiSentenceCardTest {
    @Test
    fun highlightsOnlyTheSelectedOccurrenceAndItsTranslation() {
        val english = "She passed the bank and sat on the river bank."
        val russian = "Она прошла мимо банка и села на берегу реки."
        val start = english.lastIndexOf("bank")
        val match = russian.indexOf("берегу")
        val context = ReadingContext(english, TextRange(start, start + 4))
        val translation = Translation(null, russian, listOf(TextRange(match, match + 6)))

        val card = ankiSentenceCard(context, translation)

        assertEquals("She passed the bank and sat on the river <b>bank</b>.", card.front)
        assertEquals("Она прошла мимо банка и села на <b>берегу</b> реки.", card.back)
    }

    @Test
    fun keepsAnUnmatchedRussianSentenceAndEscapesOcrText() {
        val context = ReadingContext("A < B & [sound:sample.mp3].", TextRange(4, 5))
        val translation = Translation(null, "А меньше Б.\u001f")

        val card = ankiSentenceCard(context, translation)

        assertEquals("A &lt; <b>B</b> &amp; &#91;sound:sample.mp3&#93;.", card.front)
        assertEquals("А меньше Б. ", card.back)
    }

    @Test
    fun mergesOverlapsAndIgnoresInvalidHighlights() {
        val english = ReadingContext("A phrase.", TextRange(2, 8))
        val russian = Translation(
            null,
            "Мы видим мост.",
            listOf(TextRange(9, 13), TextRange(10, 12), TextRange(11, 99)),
        )

        assertEquals("Мы видим <b>мост</b>.", ankiSentenceCard(english, russian).back)
    }
}
