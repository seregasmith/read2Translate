package com.smith.read2translate.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TranslationHighlightTest {
    private val context = ReadingContext("We crossed the bridge.", TextRange(15, 22))

    @Test
    fun `one whole word highlights its exact location without punctuation`() {
        val translated = Translation(null, "Мы перешли мост.")
        assertEquals(listOf(TextRange(11, 15)), translated.withMatchingTarget(context, "«Мост.»").highlights)
    }

    @Test
    fun `a Russian noun matches another case of the same word`() {
        val translated = Translation(null, "Мы подошли к мосту.")
        assertEquals(listOf(TextRange(13, 18)), translated.withMatchingTarget(context, "Мост").highlights)
        assertEquals(listOf(TextRange(13, 18)), translated.withMatchingTarget(context, "моста").highlights)
    }

    @Test
    fun `an omitted word and a related word with a different meaning stay plain`() {
        val translated = Translation(null, "Мы подошли к мостику.")
        assertEquals(emptyList(), translated.withMatchingTarget(context, "мост").highlights)
        assertEquals(emptyList(), translated.withMatchingTarget(context, null).highlights)
    }

    @Test
    fun `exact and inflected occurrences together are ambiguous`() {
        val translated = Translation(null, "Мы увидели мост и подошли к мосту.")
        assertEquals(emptyList(), translated.withMatchingTarget(context, "мост").highlights)
    }

    @Test
    fun `a phrase matches when both its adjective and noun change case`() {
        val selection = ReadingContext("We walked to the railway bridge.", TextRange(17, 32))
        val translated = Translation(null, "Мы подошли к железнодорожному мосту.")
        val match = translated.withMatchingTarget(selection, "железнодорожный мост").highlights.single()
        assertEquals("железнодорожному мосту", translated.sentence.substring(match.start, match.endExclusive))
    }

    @Test
    fun `uppercase Russian matches a lowercase adjective in another form`() {
        val source = "THE PIZZA TASTED like rotten eggs."
        val start = source.indexOf("rotten")
        val selection = ReadingContext(source, TextRange(start, start + "rotten".length))
        val translated = Translation(null, "ПИЦЦА БЫЛА НА ВКУС КАК ТУХЛЫЕ ЯЙЦА.")

        for (candidate in listOf("тухлые", "тухлый")) {
            val match = translated.withMatchingTarget(selection, candidate).highlights.single()
            assertEquals("ТУХЛЫЕ", translated.sentence.substring(match.start, match.endExclusive))
        }
        assertEquals(emptyList(), translated.withMatchingTarget(selection, "гнилой").highlights)
    }

    @Test
    fun `a unique difference highlights the contextual translation`() {
        val translated = Translation(null, "ПИЦЦА БЫЛА НА ВКУС КАК ТУХЛЫЕ ЯЙЦА.")
        val match = translated.withContextDifference("Пицца была на вкус как яйца.").highlights.single()
        assertEquals("ТУХЛЫЕ", translated.sentence.substring(match.start, match.endExclusive))
    }

    @Test
    fun `a rewritten, repeated, or unchanged comparison leaves the result plain`() {
        val translated = Translation(null, "Пицца была на вкус как тухлые яйца.")
        assertEquals(emptyList(), translated.withContextDifference("У пиццы был яичный привкус.").highlights)
        assertEquals(emptyList(), translated.withContextDifference(translated.sentence).highlights)
        assertEquals(emptyList(), Translation(null, "Она сказала да да мне.").withContextDifference("Она сказала да мне.").highlights)
    }

    @Test
    fun `a part of a hyphenated word stays plain`() {
        val translated = Translation(null, "Это мост-балка.")
        assertEquals(emptyList(), translated.withMatchingTarget(context, "мост").highlights)
    }

    @Test
    fun `repeated words in either sentence do not pick an arbitrary match`() {
        val repeatedTranslation = Translation(null, "Мост и ещё один мост.")
        assertEquals(emptyList(), repeatedTranslation.withMatchingTarget(context, "мост").highlights)
        val repeatedSource = ReadingContext("The bridge faces another bridge.", TextRange(4, 10))
        assertNull(repeatedSource.distinctTargetText())
    }

    @Test
    fun `a sentence returned as a word lookup does not highlight the whole result`() {
        val translated = Translation(null, "Мы перешли мост.")
        assertEquals(emptyList(), translated.withMatchingTarget(context, translated.sentence).highlights)
    }

    @Test
    fun `a selected phrase can highlight its unique exact translation`() {
        val selection = ReadingContext("We crossed the railway bridge.", TextRange(15, 30))
        val translated = Translation(null, "Мы перешли железнодорожный мост.")
        assertEquals(
            listOf(TextRange(11, translated.sentence.lastIndex)),
            translated.withMatchingTarget(selection, "железнодорожный мост").highlights,
        )
    }
}
